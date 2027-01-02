package org.rallyboro.staffing;

import static org.rallyboro.staffing.DomainException.require;

import jakarta.persistence.EntityManager;
import java.security.Principal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.rallyboro.billing.BillingService;
import org.rallyboro.domain.AccessAuditAction;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.domain.PurchaseStatus;
import org.rallyboro.domain.RegistrationStatus;
import org.rallyboro.persistence.AccessAuditEntity;
import org.rallyboro.persistence.CancellationNoticeRepository;
import org.rallyboro.persistence.CommitmentEntity;
import org.rallyboro.persistence.EventEntity;
import org.rallyboro.persistence.GuestConversionRepository;
import org.rallyboro.persistence.MembershipEntity;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.PromotionEmailRepository;
import org.rallyboro.persistence.PurchaseRepository;
import org.rallyboro.persistence.RegistrationEntity;
import org.rallyboro.persistence.RsvpEntity;
import org.rallyboro.persistence.ShiftRequest;
import org.rallyboro.persistence.ShiftRequestRepository;
import org.rallyboro.persistence.SupplyEntity;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.security.SecurityConfig;
import org.rallyboro.security.SystemAdministrators;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;

@Controller
public class AccountDeletion {
  public record DeletionMembership(UUID id, String name, boolean soleOwner) {}

  public record PersonalBilling(int credits, String passExpiresAt, int pendingPurchases, int creditsFromCancellation) {}

  public record Preview(
      String version,
      boolean administrator,
      List<DeletionMembership> organizations,
      int personalEvents,
      PersonalBilling personalBilling,
      int shifts,
      int requests,
      int supplies,
      int rsvps) {}

  private record Plan(
      Preview preview,
      Set<UUID> organizations,
      Set<UUID> events,
      List<MembershipEntity> memberships,
      List<RegistrationEntity> bookings,
      List<ShiftRequest> requests,
      List<CommitmentEntity> supplies,
      List<RsvpEntity> rsvps,
      Instant now) {}

  private final Cancellations cancellations;
  private final Access access;
  private final SystemAdministrators administrators;
  private final PersistenceRepositories data;
  private final ShiftRequestRepository requests;
  private final ShiftQueue queue;
  private final GuestConversionRepository conversions;
  private final CancellationNoticeRepository notices;
  private final PromotionEmailRepository promotions;
  private final PurchaseRepository purchases;
  private final EntityManager entities;

  public AccountDeletion(
      Access access,
      SystemAdministrators administrators,
      PersistenceRepositories data,
      ShiftRequestRepository requests,
      ShiftQueue queue,
      GuestConversionRepository conversions,
      CancellationNoticeRepository notices,
      PromotionEmailRepository promotions,
      Cancellations cancellations,
      PurchaseRepository purchases,
      EntityManager entities) {
    this.purchases = purchases;
    this.cancellations = cancellations;
    this.access = access;
    this.administrators = administrators;
    this.data = data;
    this.requests = requests;
    this.queue = queue;
    this.conversions = conversions;
    this.notices = notices;
    this.promotions = promotions;
    this.entities = entities;
  }

  private Actor account(Principal principal) {
    var actor = access.actor(principal);
    Access.requireSession(actor);
    return actor;
  }

  @QueryMapping
  @Transactional(readOnly = true)
  public Preview accountDeletionPreview(Principal principal) {
    return plan(account(principal)).preview();
  }

  private static boolean held(RegistrationEntity booking, Instant now) {
    return booking.getStatus() == RegistrationStatus.CONFIRMED && booking.getBookedEnd().isAfter(now);
  }

  private Plan plan(Actor actor) {
    var now = Instant.now();
    var id = actor.id();
    var organizations = new TreeSet<UUID>();
    var events = new TreeSet<UUID>();
    var changes = new TreeSet<String>();
    int personalEvents = 0;
    int restored = 0;
    PersonalBilling personalBilling = null;
    var workspace = data.organizations().findByPersonalOwnerId(id);
    if (workspace.isPresent()) {
      var workspaceId = workspace.get().getId();
      organizations.add(workspaceId);
      changes.add("personal:" + workspaceId);
      for (var event : data.events().findByOrganizationId(workspaceId)) {
        events.add(event.getId());
        if (Cancellations.eligible(event, now)) {
          personalEvents++;
          if (BillingService.restorable(event, now)) {
            restored++;
          }
          changes.add("cancel:" + event.getId() + ":" + event.getRevision());
        }
      }
      int credits = workspace.get().getEventCredits();
      var expiry = workspace.get().getPassExpiresAt();
      int pending = purchases.countByOrganizationIdAndStatus(workspaceId, PurchaseStatus.PENDING);
      String activePass = expiry != null && expiry.isAfter(now) ? expiry.toString() : null;
      if (credits > 0 || activePass != null || pending > 0 || restored > 0) {
        personalBilling = new PersonalBilling(credits, activePass, pending, restored);
        changes.add("billing:" + personalBilling);
      }
    }
    var memberships = data.memberships().findByIdUserId(id);
    var groups = new ArrayList<DeletionMembership>();
    for (var member : memberships) {
      var org = member.getId().getOrganizationId();
      organizations.add(org);
      boolean sole = member.isOwner() && data.memberships().countByIdOrganizationIdAndOwnerTrue(org) == 1;
      groups.add(new DeletionMembership(org, member.getOrganization().getName(), sole));
      changes.add(org + ":" + member.isOwner() + ":" + sole + ":" + member.isCanManage());
    }
    groups.sort(Comparator.comparing(DeletionMembership::name));
    for (var grant : data.attendees().findByIdUserId(id)) {
      organizations.add(grant.getEvent().getOrganizationId());
      changes.add("attendee:" + grant.getId().getEventId());
    }

    var bookings = data.registrations().findByParticipantUserId(id);
    int shifts = 0;
    for (var booking : bookings) {
      if (held(booking, now)) {
        shifts++;
        events.add(booking.getShift().getJob().getEventId());
        changes.add(booking.getId() + ":" + booking.getBookedEnd() + ":" + booking.getResponseId());
      }
    }
    var entries = requests.findByUserId(id);
    int pending = 0;
    for (var entry : entries) {
      if (entry.getStatus().active()) {
        pending++;
        events.add(entry.getShift().getJob().getEventId());
        changes.add(entry.getId() + ":" + entry.getStatus());
      }
    }
    var commitments = data.commitments().findByUserIdAndCancelledFalse(id);
    var items =
        data.supplies().findAllById(commitments.stream().map(CommitmentEntity::getRequestId).toList()).stream()
            .collect(Collectors.toMap(SupplyEntity::getId, SupplyEntity::getEventId));
    var dates =
        data.events().findAllById(items.values()).stream()
            .collect(Collectors.toMap(EventEntity::getId, Function.identity()));
    var supplies = new ArrayList<CommitmentEntity>();
    for (var commitment : commitments) {
      var event = dates.get(items.get(commitment.getRequestId()));
      if (event.getEndsAt().isAfter(now)) {
        events.add(event.getId());
        supplies.add(commitment);
        changes.add(commitment.getId() + ":" + commitment.getQuantity() + ":" + commitment.getResponseId());
      }
    }
    var attendance =
        data.rsvps().findByUserId(id).stream()
            .filter(r -> r.getEvent().getEndsAt().isAfter(now) && !r.getEvent().isCancelled())
            .toList();
    for (var row : attendance) {
      events.add(row.getEventId());
      changes.add("rsvp" + row.getVersion());
    }
    var version = SecurityConfig.digest(id + ":" + changes);
    var preview =
        new Preview(
            version,
            administrators.allows(actor),
            groups,
            personalEvents,
            personalBilling,
            shifts,
            pending,
            supplies.size(),
            attendance.size());
    return new Plan(preview, organizations, events, memberships, bookings, entries, supplies, attendance, now);
  }

  private void authorize(Actor actor, String browserHash, String version, Preview preview) {
    require(
        !preview.administrator(),
        DomainErrorCode.FORBIDDEN,
        "Remove this account from the system administrator configuration first.");
    require(
        preview.organizations().stream().noneMatch(DeletionMembership::soleOwner),
        DomainErrorCode.CONFLICT,
        "Transfer ownership or add another owner first.");
    require(
        data.browserSignIns().recentlySignedIn(browserHash, actor.id()),
        DomainErrorCode.UNAUTHENTICATED,
        "Sign out and sign back in, then delete your account within ten minutes.");
    require(
        preview.version().equals(version),
        DomainErrorCode.CONFLICT,
        "Your commitments, billing or access changed. Review account deletion again.");
  }

  @MutationMapping
  @Transactional
  public boolean deleteAccount(
      Principal principal,
      @ContextValue("browserHash") String browserHash,
      @Argument String version,
      @Argument String confirmation,
      @Argument boolean acknowledgeBilling) {
    var actor = account(principal);
    require("DELETE".equals(confirmation), DomainErrorCode.INVALID_INPUT, "Type DELETE to confirm.");
    var id = actor.id();
    var initial = plan(actor);
    authorize(actor, browserHash, version, initial.preview());
    require(
        initial.preview().personalBilling() == null || acknowledgeBilling,
        DomainErrorCode.INVALID_INPUT,
        "Confirm the loss of personal credits, pass time and pending purchases before deleting your account.");
    initial
        .organizations()
        .forEach(org -> data.organizations().lockById(org).orElseThrow(StaffingService::unavailable));
    initial.events().forEach(event -> data.events().lockById(event).orElseThrow(StaffingService::unavailable));
    data.credentials().lockById(id);
    data.users().lockActive(id);
    var participant = data.participants().findByUserId(id).orElseThrow();
    data.participants().lockById(participant.getId()).orElseThrow();
    // Discard the unlocked preview snapshot. Database locks remain held until commit.
    entities.clear();
    var current = plan(actor);
    authorize(actor, browserHash, version, current.preview());
    require(
        initial.events().equals(current.events()) && initial.organizations().equals(current.organizations()),
        DomainErrorCode.CONFLICT,
        "Review account deletion again.");

    cancellations.retirePersonalEvents(actor);
    withdraw(current);
    removeAccess(id, current.memberships());
    retireIdentity(id);
    return true;
  }

  private void withdraw(Plan plan) {
    // Withdraw first so this account cannot be promoted while its places are being released.
    for (var entry : plan.requests()) {
      if (entry.getStatus().active()) {
        entry.withdraw();
      }
      entry.clearAnswers();
      entry.setRecipient(null);
    }
    promotions.deleteAllByIdInBatch(plan.requests().stream().map(ShiftRequest::getId).toList());
    data.commitments().deleteAll(plan.supplies());
    data.rsvps().deleteAll(plan.rsvps());
    var released = new ArrayList<RegistrationEntity>();
    for (var booking : plan.bookings()) {
      booking.clearAnswers();
      if (held(booking, plan.now())) {
        booking.setStatus(RegistrationStatus.CANCELLED);
        booking.setUpdatedAt(plan.now());
        released.add(booking);
      }
    }
    entities.flush();
    released.forEach(booking -> queue.fill(booking.getShift()));
  }

  private void removeAccess(UUID id, List<MembershipEntity> memberships) {
    data.invitations()
        .findByCreatedByAndAcceptedByIsNull(id)
        .forEach(invitation -> {
          invitation.setRevoked(true);
          invitation.setTokenHash(null);
        });
    data.eventInvitations().findByCreatedByAndAcceptedByIsNull(id).stream()
        .filter(link -> link.getTransferredSeriesAccess() == null)
        .forEach(invitation -> {
          invitation.setRevoked(true);
          invitation.setTokenHash(null);
        });
    data.guests().findByClaimIssuer(id).forEach(guest -> guest.revokeClaim());
    data.managers().deleteByIdUserId(id);
    data.attendees().deleteAll(data.attendees().findByIdUserId(id));
    for (var membership : memberships) {
      var org = membership.getId().getOrganizationId();
      if (membership.isOwner()) {
        data.audit().persist(new AccessAuditEntity(org, id, AccessAuditAction.OWNER_REMOVED, id));
      }
      data.audit().persist(new AccessAuditEntity(org, id, AccessAuditAction.MEMBER_REMOVED, id));
      data.memberships().delete(membership);
    }
  }

  private void retireIdentity(UUID id) {
    data.participants().findByUserId(id).orElseThrow().getEventConsent().clear();
    notices.deleteByUserId(id);
    for (var conversion : conversions.findByAccountId(id)) {
      conversion.redactName();
      data.users().findById(conversion.getGuestId()).orElseThrow().setDisplayName("Former guest");
      notices.deleteByUserId(conversion.getGuestId());
    }
    // Browser sign-in deletion cascades to its push devices and pending deliveries.
    data.browserSignIns().deleteByUserId(id);
    data.browserSignIns().flush();
    data.tokens().deleteAll(data.tokens().findByUserId(id));
    data.credentials().deleteById(id);
    data.identities().deleteAll(data.identities().findByUserId(id));
    data.users().findById(id).orElseThrow().retire();
  }
}
