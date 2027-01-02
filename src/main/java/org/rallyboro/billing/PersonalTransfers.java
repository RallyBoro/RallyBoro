package org.rallyboro.billing;

import static org.rallyboro.staffing.DomainException.require;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.persistence.BillingJournal;
import org.rallyboro.persistence.CreditLedgerEntity;
import org.rallyboro.persistence.EventEntity;
import org.rallyboro.persistence.EventTemplateEntity;
import org.rallyboro.persistence.EventTemplateRepository;
import org.rallyboro.persistence.MembershipId;
import org.rallyboro.persistence.OrganizationEntity;
import org.rallyboro.persistence.PassLedgerEntity;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.WorkspaceTransferEntity;
import org.rallyboro.persistence.WorkspaceTransferEntity.Kind;
import org.rallyboro.persistence.WorkspaceTransferRepository;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.security.SecurityConfig;
import org.rallyboro.staffing.DomainException;
import org.rallyboro.staffing.Templates;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class PersonalTransfers {
  public record Selection(Kind kind, UUID destinationId, UUID eventId, UUID templateId, int credits) {}

  public enum Coverage {
    INACTIVE,
    FREE,
    CREDIT,
    PASS,
    UNCOVERED
  }

  public record Occurrence(UUID id, String title, String date, String endsAt, Coverage coverage, int revision) {}

  public record Review(
      String version,
      String destination,
      List<Occurrence> events,
      String templateName,
      int personalCredits,
      int destinationCredits,
      String personalExpiry,
      String destinationExpiry,
      String resultingExpiry) {}

  private record Plan(
      OrganizationEntity source,
      OrganizationEntity destination,
      List<EventEntity> events,
      EventTemplateEntity template,
      Instant now,
      Instant expiry,
      Review review) {}

  private final PersistenceRepositories data;
  private final WorkspaceTransferRepository transfers;
  private final EventTemplateRepository templates;
  private final Templates templatePolicy;
  private final Access access;
  private final BillingService billing;
  private final BillingJournal journal;

  public PersonalTransfers(
      PersistenceRepositories data,
      WorkspaceTransferRepository transfers,
      EventTemplateRepository templates,
      Templates templatePolicy,
      Access access,
      BillingService billing,
      BillingJournal journal) {
    this.data = data;
    this.transfers = transfers;
    this.templates = templates;
    this.templatePolicy = templatePolicy;
    this.access = access;
    this.billing = billing;
    this.journal = journal;
  }

  private static DomainException unavailable() {
    return new DomainException(DomainErrorCode.NOT_FOUND, "This transfer is unavailable.");
  }

  public Review preview(Actor actor, Selection input) {
    return plan(actor, input, false).review();
  }

  private Plan plan(Actor actor, Selection input, boolean lock) {
    Access.requireSession(actor);
    access.write(actor);
    require(access.personalHosting(actor), DomainErrorCode.FEATURE_DISABLED, "Personal hosting is disabled.");
    var kind = input.kind();
    require(
        (kind == Kind.EVENT) == (input.eventId() != null)
            && (kind == Kind.TEMPLATE) == (input.templateId() != null)
            && (kind == Kind.CREDITS ? input.credits() > 0 : input.credits() == 0),
        DomainErrorCode.INVALID_INPUT,
        "Choose one transfer.");
    require(
        kind != Kind.TEMPLATE || templatePolicy.enabled(), DomainErrorCode.FEATURE_DISABLED, "Templates are disabled.");
    require(
        billing.enabled() || (kind != Kind.PASS && kind != Kind.CREDITS),
        DomainErrorCode.FEATURE_DISABLED,
        "Billing is disabled.");
    var source = data.organizations().findByPersonalOwnerId(actor.id()).orElseThrow(PersonalTransfers::unavailable);
    var target = input.destinationId();
    if (!access.personalOwner(actor, source.getId())
        || !access.member(actor, target)
        || !access.organizer(actor, target)) {
      Access.denied();
    }
    if (lock) {
      for (var id : List.of(source.getId(), target).stream().sorted().toList()) {
        data.organizations().lockById(id).orElseThrow(PersonalTransfers::unavailable);
      }
      var member =
          data.memberships().lockById(new MembershipId(actor.id(), target)).orElseThrow(PersonalTransfers::unavailable);
      if (!member.isCanManage() && !member.isCanOrganize()) {
        Access.denied();
      }
      access.lockActivePersonalOwner(actor, source);
    }
    var destination =
        data.organizations()
            .findById(target)
            .filter(o -> o.getPersonalOwnerId() == null)
            .orElseThrow(PersonalTransfers::unavailable);
    require(
        input.credits() <= source.getEventCredits()
            && input.credits() <= Integer.MAX_VALUE - destination.getEventCredits(),
        DomainErrorCode.INVALID_INPUT,
        "Choose a quantity within your available balance.");
    EventTemplateEntity template = null;
    if (kind == Kind.TEMPLATE) {
      template =
          (lock ? templates.lockById(input.templateId()) : templates.findById(input.templateId()))
              .filter(t -> t.getOrganizationId().equals(source.getId()))
              .orElseThrow(PersonalTransfers::unavailable);
    }
    var events = scope(source.getId(), input, lock);
    var now = BillingService.now();
    var expiry = destination.getPassExpiresAt();
    if (kind == Kind.PASS) {
      var end = source.getPassExpiresAt();
      require(
          end != null && end.isAfter(now), DomainErrorCode.INVALID_INPUT, "Your personal pass is no longer active.");
      expiry = (expiry != null && expiry.isAfter(now) ? expiry : now).plus(Duration.between(now, end));
      require(
          !expiry.isAfter(BillingPolicy.MAX_EXPIRATION),
          DomainErrorCode.INVALID_INPUT,
          "Pass expiration exceeds the supported range.");
      var required =
          events.stream().filter(e -> needsPass(e, now)).map(EventEntity::getSeriesId).collect(Collectors.toSet());
      events = events.stream().filter(e -> required.contains(e.getSeriesId())).toList();
    }
    var coverageEnd = expiry;
    var dates =
        events.stream()
            .map(e ->
                new Occurrence(
                    e.getId(),
                    e.getTitle(),
                    e.getEventDate().toString(),
                    e.getEndsAt().toString(),
                    coverage(e, now, coverageEnd),
                    e.getRevision()))
            .toList();
    // The projected extension of an active destination pass ticks down between review and confirmation.
    // Bind the actual expirations and per-date eligibility, never a rounded duration or client projection.
    var version =
        SecurityConfig.digest(
            source.getId()
                + ":"
                + input
                + ":"
                + destination.getName()
                + ":"
                + dates
                + ":"
                + source.getEventCredits()
                + ":"
                + destination.getEventCredits()
                + ":"
                + source.getPassExpiresAt()
                + ":"
                + destination.getPassExpiresAt()
                + ":"
                + (template == null ? null : template.getRevision())
                + ":"
                + billing.enabled());
    boolean balances = kind == Kind.CREDITS || kind == Kind.PASS;
    var review =
        new Review(
            version,
            destination.getName(),
            dates,
            template == null ? null : template.getName(),
            balances ? source.getEventCredits() : 0,
            balances ? destination.getEventCredits() : 0,
            balances ? timestamp(source.getPassExpiresAt()) : null,
            billing.enabled() ? timestamp(destination.getPassExpiresAt()) : null,
            billing.enabled() ? timestamp(expiry) : null);
    return new Plan(source, destination, events, template, now, expiry, review);
  }

  private static String timestamp(Instant instant) {
    return instant == null ? null : instant.toString();
  }

  private List<EventEntity> scope(UUID source, Selection input, boolean lock) {
    List<EventEntity> rows;
    if (input.kind() == Kind.EVENT) {
      var selected =
          data.events()
              .findById(input.eventId())
              .filter(e -> source.equals(e.getOrganizationId()))
              .orElseThrow(PersonalTransfers::unavailable);
      rows = data.events().findBySeriesIdOrderByEventDate(selected.getSeriesId());
    } else if (input.kind() == Kind.PASS) {
      rows = data.events().findByOrganizationId(source);
    } else {
      return List.of();
    }
    return rows.stream()
        .sorted(Comparator.comparing(EventEntity::getId))
        .map(e -> lock ? data.events().lockById(e.getId()).orElseThrow(PersonalTransfers::unavailable) : e)
        .peek(e -> {
          if (!source.equals(e.getOrganizationId())) {
            throw unavailable();
          }
        })
        .sorted(Comparator.comparing(EventEntity::getEventDate))
        .toList();
  }

  private static boolean needsPass(EventEntity event, Instant now) {
    return event.isPublished() && !event.isCancelled() && event.getEndsAt().isAfter(now) && !event.isCreditRedeemed();
  }

  private Coverage coverage(EventEntity event, Instant now, Instant expiry) {
    if (!billing.enabled()) {
      return Coverage.FREE;
    }
    if (event.isCreditRedeemed()) {
      return Coverage.CREDIT;
    }
    if (!needsPass(event, now)) {
      return Coverage.INACTIVE;
    }
    return expiry != null && !event.getEndsAt().isAfter(expiry) ? Coverage.PASS : Coverage.UNCOVERED;
  }

  @Transactional
  public UUID confirm(Actor actor, Selection input, String version, UUID requestId) {
    var plan = plan(actor, input, true);
    require(
        !transfers.existsById(requestId) && plan.review().version().equals(version),
        DomainErrorCode.CONFLICT,
        "Transfer details changed or this request already completed. Review again.");
    require(
        plan.review().events().stream().noneMatch(e -> e.coverage() == Coverage.UNCOVERED),
        DomainErrorCode.COVERAGE_REQUIRED,
        "The destination pass must cover every active date without a redeemed credit.");
    var source = plan.source();
    var destination = plan.destination();
    EventTemplateEntity copy = null;
    if (plan.template() != null) {
      copy = new EventTemplateEntity(destination.getId());
      copy.revise(plan.template().getName(), plan.template().getDescription(), plan.template().getSnapshot());
      templates.persist(copy);
    }
    transfers.persist(
        new WorkspaceTransferEntity(
            requestId,
            source.getId(),
            destination.getId(),
            actor.id(),
            plan.now(),
            input.kind(),
            plan.events().stream().map(EventEntity::getId).toArray(UUID[]::new),
            input.templateId(),
            copy == null ? null : copy.getId()));
    if (input.kind() == Kind.CREDITS) {
      adjustCredits(plan, source, -input.credits(), requestId);
      adjustCredits(plan, destination, input.credits(), requestId);
    } else if (input.kind() == Kind.PASS) {
      adjustPass(plan, source, null, requestId);
      adjustPass(plan, destination, plan.expiry(), requestId);
    }
    for (var series : plan.events().stream().map(EventEntity::getSeriesId).distinct().toList()) {
      data.series().findById(series).orElseThrow(PersonalTransfers::unavailable).setOrganizationId(destination.getId());
    }
    for (var event : plan.events()) {
      for (var invitation : data.eventInvitations().findByEventIdAndRevokedFalse(event.getId())) {
        invitation.transfer(actor.id().equals(invitation.getCreatedBy()));
      }
      data.managers().deleteByIdEventId(event.getId());
      event.setOrganizationId(destination.getId());
      event.setRevision(event.getRevision() + 1);
    }
    return requestId;
  }

  private void adjustCredits(Plan plan, OrganizationEntity workspace, int delta, UUID transfer) {
    workspace.setEventCredits(Math.addExact(workspace.getEventCredits(), delta));
    journal.append(
        CreditLedgerEntity.transfer(
            workspace.getId(), plan.source().getPersonalOwnerId(), plan.now(), delta, transfer));
  }

  private void adjustPass(Plan plan, OrganizationEntity workspace, Instant expiry, UUID transfer) {
    journal.append(
        PassLedgerEntity.transfer(
            workspace.getId(),
            plan.source().getPersonalOwnerId(),
            plan.now(),
            workspace.getPassExpiresAt(),
            expiry,
            transfer));
    workspace.setPassExpiresAt(expiry);
  }
}
