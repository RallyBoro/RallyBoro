package org.rallyboro.staffing;

import static org.rallyboro.staffing.DomainException.require;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.rallyboro.domain.AccessAuditAction;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.domain.RegistrationStatus;
import org.rallyboro.persistence.AccessAuditEntity;
import org.rallyboro.persistence.CredentialEntity;
import org.rallyboro.persistence.EventEntity;
import org.rallyboro.persistence.MemberInvitationMail;
import org.rallyboro.persistence.MemberInvitationMailRepository;
import org.rallyboro.persistence.MembershipEntity;
import org.rallyboro.persistence.MembershipId;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.security.AccountMail;
import org.rallyboro.security.SecurityConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MemberInvitations {
  private static final Duration WINDOW = Duration.ofHours(24);
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEE, MMM d, uuuu HH:mm VV", Locale.US);
  private static final String SUBJECT = "RallyBoro volunteer invitation";
  private final Access access;
  private final PersistenceRepositories data;
  private final MemberInvitationMailRepository outbox;
  private final Optional<AccountMail> mail;
  private final boolean enabled;
  private final int limit;
  private final String origin;

  MemberInvitations(
      Access access,
      PersistenceRepositories data,
      MemberInvitationMailRepository outbox,
      Optional<AccountMail> mail,
      @Value("${rallyboro.member-invitations-enabled}") boolean enabled,
      @Value("${rallyboro.member-invitations-per-day}") int limit,
      @Value("${rallyboro.email.origin:}") String origin) {
    this.access = access;
    this.data = data;
    this.outbox = outbox;
    this.mail = mail;
    this.enabled = enabled && mail.isPresent();
    if (limit < 1) {
      throw new IllegalArgumentException("Member invitation limit must be positive.");
    }
    this.limit = limit;
    this.origin = origin;
  }

  public enum InvitationScope {
    THIS,
    FOLLOWING,
    ALL
  }

  public record Preferences(boolean verified, List<UUID> subscribed) {}

  public record Recipient(UUID id, String name, String reference) {}

  public record Preview(List<Recipient> recipients, String subject, String body, String revision) {}

  private record Candidate(MembershipEntity member, List<UUID> dates) {
    UUID id() {
      return member.getId().getUserId();
    }

    Recipient recipient() {
      return new Recipient(
          id(), member.getUser().getDisplayName(), Access.reference(member.getId().getOrganizationId(), id()));
    }
  }

  private record Plan(EventEntity source, List<Candidate> candidates, String body, String revision) {}

  public boolean enabled() {
    return enabled;
  }

  private void check(Actor actor) {
    Access.requireSession(actor);
    require(enabled, DomainErrorCode.FEATURE_DISABLED, "Member invitation email is unavailable.");
  }

  @Transactional(readOnly = true)
  public Preferences preferences(Actor actor) {
    check(actor);
    boolean verified = data.credentials().findById(actor.id()).map(c -> c.getVerifiedEmail() != null).orElse(false);
    return new Preferences(
        verified,
        data.memberships().findByIdUserId(actor.id()).stream()
            .filter(m -> m.getInvitationConsent() != null)
            .map(m -> m.getId().getOrganizationId())
            .toList());
  }

  @Transactional
  public boolean subscribe(Actor actor, UUID org, boolean subscribed) {
    check(actor);
    data.users().lockActive(actor.id());
    var member =
        data.memberships().lockById(new MembershipId(actor.id(), org)).orElseThrow(StaffingService::unavailable);
    if (!subscribed) {
      member.setInvitationConsent(null);
    } else if (member.getInvitationConsent() == null) {
      require(
          data.credentials().findById(actor.id()).map(c -> c.getVerifiedEmail() != null).orElse(false),
          DomainErrorCode.INVALID_INPUT,
          "Verify your recovery email first.");
      member.setInvitationConsent(UUID.randomUUID());
    }
    return true;
  }

  @Transactional
  public boolean unsubscribe(UUID consent, String token) {
    var provider = mail.orElseThrow(StaffingService::unavailable);
    require(
        provider.unsubscribeToken(consent).equals(token), DomainErrorCode.INVALID_INPUT, "Invalid unsubscribe link.");
    data.memberships()
        .findByInvitationConsent(consent)
        .flatMap(m -> data.memberships().lockById(m.getId()))
        .filter(m -> consent.equals(m.getInvitationConsent()))
        .ifPresent(m -> m.setInvitationConsent(null));
    return true;
  }

  @Transactional(readOnly = true)
  public Preview preview(Actor actor, UUID event, InvitationScope scope) {
    var plan = plan(actor, event, scope, false);
    return new Preview(
        plan.candidates().stream().map(Candidate::recipient).toList(), SUBJECT, plan.body(), plan.revision());
  }

  @Transactional
  public int queue(
      Actor actor, UUID event, InvitationScope scope, boolean allEligible, List<UUID> members, String revision) {
    var plan = plan(actor, event, scope, true);
    require(
        plan.revision().equals(revision), DomainErrorCode.CONFLICT, "Invitation details changed. Refresh the preview.");
    Set<UUID> selected = new HashSet<>(members);
    var recipients =
        allEligible ? plan.candidates() : plan.candidates().stream().filter(c -> selected.contains(c.id())).toList();
    require(
        !recipients.isEmpty() && (allEligible ? selected.isEmpty() : selected.size() == recipients.size()),
        DomainErrorCode.INVALID_INPUT,
        "Choose eligible members.");
    var now = Instant.now();
    for (var candidate : recipients) {
      outbox.persist(
          new MemberInvitationMail(
              actor.id(), candidate.member(), plan.source().getSeriesId(), candidate.dates(), now));
    }
    var target = scope == InvitationScope.THIS ? event : plan.source().getSeriesId();
    var audit =
        new AccessAuditEntity(
            plan.source().getOrganizationId(), actor.id(), AccessAuditAction.MEMBER_INVITATIONS_QUEUED, target);
    audit.setRecipientCount(recipients.size());
    data.audit().persist(audit);
    return recipients.size();
  }

  private static boolean upcoming(EventEntity event, Instant now) {
    return event.isPublished() && !event.isCancelled() && event.getStartsAt().isAfter(now);
  }

  private Plan plan(Actor actor, UUID event, InvitationScope scope, boolean writing) {
    check(actor);
    var source = data.events().findById(event).orElseThrow(StaffingService::unavailable);
    UUID org = source.getOrganizationId();
    access.requireOrganizer(actor, org);
    if (!access.member(actor, org)) {
      Access.denied();
    }
    if (writing) {
      // Serialize reservations for the same organization, including overlapping series selections.
      data.organizations().lockById(org).orElseThrow(StaffingService::unavailable);
      var sender =
          data.memberships().lockById(new MembershipId(actor.id(), org)).orElseThrow(StaffingService::unavailable);
      require(sender.isCanManage() || sender.isCanOrganize(), DomainErrorCode.FORBIDDEN, "Organizer access required.");
    }
    Instant now = Instant.now();
    require(upcoming(source, now), DomainErrorCode.CLOSED, "Choose an upcoming published event.");
    var dates =
        data.events().findBySeriesIdOrderByEventDate(source.getSeriesId()).stream()
            .filter(e -> org.equals(e.getOrganizationId()) && upcoming(e, now))
            .filter(e ->
                switch (scope) {
                  case THIS -> e.getId().equals(event);
                  case FOLLOWING -> !e.getStartsAt().isBefore(source.getStartsAt());
                  case ALL -> true;
                })
            .toList();
    var excluded = commitments(ids(dates), null);
    for (var previous : outbox.findBySeriesIdAndFailedFalse(source.getSeriesId())) {
      excluded.computeIfAbsent(previous.getUserId(), ignored -> new HashSet<>()).addAll(previous.getEventIds());
    }
    var counts =
        outbox.findByOrganizationIdAndReservedAtAfterAndFailedFalse(org, now.minus(WINDOW)).stream()
            .collect(Collectors.groupingBy(MemberInvitationMail::getUserId, Collectors.counting()));
    var optedIn =
        data.memberships().findByIdOrganizationIdAndInvitationConsentIsNotNullOrderByUserDisplayNameAscIdUserIdAsc(org);
    var verified =
        data.credentials().findAllById(optedIn.stream().map(m -> m.getId().getUserId()).toList()).stream()
            .filter(c -> c.getVerifiedEmail() != null)
            .map(CredentialEntity::getId)
            .collect(Collectors.toSet());
    List<Candidate> candidates = new ArrayList<>();
    var fingerprint = new StringBuilder().append(event).append(scope);
    var dateIds = ids(dates);
    for (var member : optedIn) {
      UUID user = member.getId().getUserId();
      if (!verified.contains(user) || counts.getOrDefault(user, 0L) >= limit) {
        continue;
      }
      var skipped = excluded.getOrDefault(user, Set.of());
      var eligible = dateIds.stream().filter(id -> !skipped.contains(id)).toList();
      if (!eligible.isEmpty()) {
        candidates.add(new Candidate(member, eligible));
        fingerprint.append(user).append(member.getInvitationConsent()).append(eligible);
      }
    }
    String text = body(source.getOrganization().getName(), dates);
    return new Plan(source, candidates, text, SecurityConfig.digest(fingerprint.append(text).toString()));
  }

  private static List<UUID> ids(List<EventEntity> events) {
    return events.stream().map(EventEntity::getId).toList();
  }

  private Map<UUID, Set<UUID>> commitments(List<UUID> events, UUID user) {
    Map<UUID, Set<UUID>> result = new HashMap<>();
    var shifts =
        user == null
            ? data.registrations().findByShiftJobEventIdInAndStatusNot(events, RegistrationStatus.CANCELLED)
            : data.registrations()
                .findByParticipantUserIdAndShiftJobEventIdInAndStatusNot(user, events, RegistrationStatus.CANCELLED);
    for (var shift : shifts) {
      result
          .computeIfAbsent(shift.getParticipant().getUserId(), ignored -> new HashSet<>())
          .add(shift.getShift().getJob().getEventId());
    }
    Map<UUID, UUID> supplies = new HashMap<>();
    data.supplies().findByEventIdIn(events).forEach(s -> supplies.put(s.getId(), s.getEventId()));
    if (!supplies.isEmpty()) {
      var requests = List.copyOf(supplies.keySet());
      var items =
          user == null
              ? data.commitments().findByRequestIdInAndCancelledFalse(requests)
              : data.commitments().findByUserIdAndRequestIdInAndCancelledFalse(user, requests);
      for (var item : items) {
        result.computeIfAbsent(item.getUserId(), ignored -> new HashSet<>()).add(supplies.get(item.getRequestId()));
      }
    }
    return result;
  }

  private String body(String organization, List<EventEntity> dates) {
    var text =
        new StringBuilder(organization).append(" invites you to volunteer. Sign in to view details and sign up.\n");
    for (var date : dates) {
      text.append("\n")
          .append(date.getTitle())
          .append(" — ")
          .append(DATE.format(date.getStartsAt().atZone(ZoneId.of(date.getTimezone()))))
          .append("\n")
          .append(origin)
          .append("/events/")
          .append(date.getId())
          .append("\n");
    }
    return text.append("\nYou opted in to event invitations from ").append(organization).append(".").toString();
  }

  SimpleMailMessage compose(MemberInvitationMail row) {
    if (!enabled) {
      row.fail();
      return null;
    }
    UUID org = row.getOrganizationId();
    UUID user = row.getUserId();
    var member = data.memberships().findById(new MembershipId(user, org));
    var credential = data.credentials().findById(user);
    if (!access.organizer(new Actor(row.getSenderId(), null, false, true), org)
        || member.isEmpty()
        || !row.getConsent().equals(member.get().getInvitationConsent())
        || credential.isEmpty()
        || credential.get().getVerifiedEmail() == null) {
      row.fail();
      return null;
    }
    var now = Instant.now();
    var excluded = commitments(row.getEventIds(), user).getOrDefault(user, Set.of());
    var dates =
        data.events().findAllById(row.getEventIds()).stream()
            .filter(e ->
                org.equals(e.getOrganizationId())
                    && row.getSeriesId().equals(e.getSeriesId())
                    && upcoming(e, now)
                    && !excluded.contains(e.getId()))
            .sorted(Comparator.comparing(EventEntity::getStartsAt))
            .toList();
    if (dates.isEmpty()
        || outbox.countByOrganizationIdAndUserIdAndReservedAtAfterAndFailedFalseAndIdNot(
                org, user, now.minus(WINDOW), row.getId())
            >= limit) {
      row.fail();
      return null;
    }
    row.reserve(ids(dates), now);
    var provider = mail.orElseThrow();
    var message = new SimpleMailMessage();
    try {
      message.setTo(provider.email(credential.get()));
    } catch (IllegalStateException invalidAddress) {
      row.fail();
      return null;
    }
    message.setSubject(SUBJECT);
    message.setText(
        body(dates.getFirst().getOrganization().getName(), dates)
            + "\nUnsubscribe from this organization’s event invitations:\n"
            + origin
            + "/account#unsubscribe="
            + row.getConsent()
            + "."
            + provider.unsubscribeToken(row.getConsent()));
    return message;
  }
}
