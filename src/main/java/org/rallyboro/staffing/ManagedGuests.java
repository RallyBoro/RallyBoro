package org.rallyboro.staffing;

import static org.rallyboro.staffing.DomainException.require;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.rallyboro.domain.AccessAuditAction;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.persistence.AccessAuditEntity;
import org.rallyboro.persistence.EventAttendeeId;
import org.rallyboro.persistence.EventEntity;
import org.rallyboro.persistence.GuestAccessEntity;
import org.rallyboro.persistence.MutationReceiptEntity;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.ReceiptId;
import org.rallyboro.persistence.RsvpEntity;
import org.rallyboro.persistence.StaffingSpecifications;
import org.rallyboro.persistence.UserEntity_;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.security.Accounts;
import org.rallyboro.security.SecurityConfig;
import org.rallyboro.security.TokenFormat;
import org.rallyboro.staffing.Models.AnswerInput;
import org.rallyboro.staffing.Models.AssignmentCandidate;
import org.rallyboro.staffing.Supplies.SupplySelection;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ManagedGuests {
  public record Assignment(
      UUID eventId,
      UUID requestId,
      String name,
      UUID guestId,
      UUID shiftId,
      List<AnswerInput> answers,
      SupplySelection supply,
      Integer quantity) {}

  public record Claim(String name, String eventTitle, String reference, boolean series) {}

  static final String CLAIM_PREFIX = "claim:";
  private static final Duration LIFETIME = Duration.ofDays(7);
  private final Rsvps rsvps;
  private final PersistenceRepositories data;
  private final Access access;
  private final Guests guests;
  private final ManagedGuestPolicy policy;
  private final StaffingService staffing;
  private final Supplies supplies;

  public ManagedGuests(
      Rsvps rsvps,
      PersistenceRepositories data,
      Access access,
      Guests guests,
      ManagedGuestPolicy policy,
      StaffingService staffing,
      Supplies supplies) {
    this.rsvps = rsvps;
    this.data = data;
    this.access = access;
    this.guests = guests;
    this.policy = policy;
    this.staffing = staffing;
    this.supplies = supplies;
  }

  private EventEntity authorized(Actor actor, UUID id) {
    policy.requireEnabled();
    var event = data.events().findById(id).orElseThrow(StaffingService::unavailable);
    access.requireEvent(actor, id, event.getOrganizationId());
    return event;
  }

  private EventEntity lock(Actor actor, UUID id) {
    access.write(actor);
    var initial = authorized(actor, id);
    data.organizations().lockById(initial.getOrganizationId()).orElseThrow(StaffingService::unavailable);
    var event = data.events().lockById(id).orElseThrow(StaffingService::unavailable);
    access.requireEvent(actor, id, event.getOrganizationId());
    return event;
  }

  public List<AssignmentCandidate> matches(Actor actor, UUID eventId, String name, boolean managedOnly) {
    var event = authorized(actor, eventId);
    var filter = StaffingSpecifications.eventCandidates(eventId, event.getOrganizationId());
    if (managedOnly) {
      filter = filter.and(StaffingSpecifications.managedGuests());
    }
    if (name != null && !name.isBlank()) {
      var displayName = StaffingService.text(name, 80, true);
      filter =
          filter.and((user, query, builder) ->
              builder.equal(
                  builder.lower(user.get(UserEntity_.displayName)), builder.lower(builder.literal(displayName))));
    }
    return staffing.candidates(
        actor, event, data.users().findAll(filter, PageRequest.of(0, 100, Sort.by("displayName", "id"))).getContent());
  }

  private GuestAccessEntity existing(UUID eventId, UUID userId) {
    require(
        data.attendees().existsById(new EventAttendeeId(eventId, userId)),
        DomainErrorCode.FORBIDDEN,
        "Guest no longer has access.");
    return data.guests()
        .lockById(userId)
        .filter(g -> g.isManaged() && !data.guests().pastRetention(userId))
        .orElseThrow(Guests::unavailable);
  }

  @Transactional
  public UUID assign(Actor actor, Assignment input) {
    var event = lock(actor, input.eventId());
    boolean shift = input.shiftId() != null;
    require(
        (input.name() != null) != (input.guestId() != null)
            && shift != (input.supply() != null)
            && (shift
                ? input.quantity() == null
                : input.quantity() != null && (input.answers() == null || input.answers().isEmpty())),
        DomainErrorCode.INVALID_INPUT,
        "Choose one guest and one assignment.");
    String name = input.name() == null ? null : StaffingService.text(input.name(), 80, true);
    var receiptId = new ReceiptId(actor.id(), input.requestId());
    String fingerprint =
        SecurityConfig.digest(
            "managed:"
                + input.eventId()
                + ":"
                + input.guestId()
                + ":"
                + input.shiftId()
                + ":"
                + input.supply()
                + ":"
                + input.quantity()
                + ":"
                + Questions.fingerprint(input.answers())
                + ":"
                + name);
    var previous = data.receipts().findById(receiptId);
    if (previous.isPresent()) {
      require(
          previous.get().getFingerprint().equals(fingerprint),
          DomainErrorCode.CONFLICT,
          "This request ID was already used.");
      return previous.get().getResultId();
    }
    var target =
        shift
            ? data.shifts().findById(input.shiftId()).orElseThrow(StaffingService::unavailable).getJob().getEventId()
            : data.supplies().findById(input.supply().id()).orElseThrow(StaffingService::unavailable).getEventId();
    require(event.getId().equals(target), DomainErrorCode.INVALID_INPUT, "Select an assignment in this event.");
    GuestAccessEntity guest;
    if (name != null) {
      require(shift || input.quantity() > 0, DomainErrorCode.INVALID_INPUT, "Enter a positive quantity.");
      boolean series = access.organizer(actor, event.getOrganizationId());
      guest = guests.createIdentity(event, name, SecurityConfig.digest(Accounts.secret()), series);
      guest.manage(series);
      data.users().flush();
      audit(event, actor.id(), AccessAuditAction.MANAGED_GUEST_CREATED, guest.getUserId());
    } else {
      guest = existing(event.getId(), input.guestId());
    }
    var id = guest.getUserId();
    if (shift) {
      staffing.signup(actor, input.shiftId(), id, UUID.randomUUID(), true, input.answers());
    } else {
      supplies.commit(new Actor(id, event.getOrganizationId(), false, true), List.of(input.supply()), input.quantity());
    }
    var receipt = new MutationReceiptEntity(receiptId, event.getId());
    receipt.setFingerprint(fingerprint);
    receipt.setResultId(id);
    data.receipts().persist(receipt);
    return id;
  }

  @Transactional
  public UUID addRsvp(
      Actor actor, UUID eventId, int revision, String name, RsvpEntity.Answer answer, int guestsCount, UUID requestId) {
    var event = lock(actor, eventId);
    String displayName = StaffingService.text(name, 80, true);
    var receiptId = new ReceiptId(actor.id(), requestId);
    var fingerprint =
        SecurityConfig.digest(
            "rsvp:" + eventId + ":" + revision + ":" + answer + ":" + guestsCount + ":" + displayName);
    var previous = data.receipts().findById(receiptId);
    if (previous.isPresent()) {
      require(
          previous.get().getFingerprint().equals(fingerprint),
          DomainErrorCode.CONFLICT,
          "This request ID was already used.");
      return previous.get().getResultId();
    }
    boolean series = access.organizer(actor, event.getOrganizationId());
    var guest = guests.createIdentity(event, displayName, SecurityConfig.digest(Accounts.secret()), series);
    guest.manage(series);
    data.users().flush();
    var id = guest.getUserId();
    audit(event, actor.id(), AccessAuditAction.MANAGED_GUEST_CREATED, id);
    rsvps.respond(
        actor, new Rsvps.Input(List.of(new Rsvps.Selection(eventId, revision, null)), answer, guestsCount, id));
    var receipt = new MutationReceiptEntity(receiptId, eventId);
    receipt.setFingerprint(fingerprint);
    receipt.setResultId(id);
    data.receipts().persist(receipt);
    return id;
  }

  private void audit(EventEntity event, UUID actor, AccessAuditAction action, UUID target) {
    data.audit().persist(new AccessAuditEntity(event.getOrganizationId(), actor, action, target));
  }

  @Transactional
  public String issue(Actor actor, UUID eventId, UUID userId, boolean revoke) {
    var event = lock(actor, eventId);
    var guest = existing(eventId, userId);
    require(
        policy.canIssue(actor, guest, eventId, event.getOrganizationId()),
        DomainErrorCode.FORBIDDEN,
        "Only an authorized manager can share this guest.");
    if (revoke) {
      guest.revokeClaim();
      audit(event, actor.id(), AccessAuditAction.GUEST_CLAIM_REVOKED, userId);
      return null;
    }
    var token = Accounts.secret();
    guest.issueClaim(SecurityConfig.digest(token), actor.id(), eventId, Instant.now().plus(LIFETIME));
    audit(event, actor.id(), AccessAuditAction.GUEST_CLAIM_ISSUED, userId);
    return token;
  }

  private GuestAccessEntity resolve(String token, boolean lock) {
    policy.requireEnabled();
    if (!TokenFormat.isValid(token)) {
      throw Guests.unavailable();
    }
    var hash = SecurityConfig.digest(token);
    var guest = data.guests().findByClaimHash(hash).orElseThrow(Guests::unavailable);
    UUID eventId = guest.getClaimEvent();
    var event = data.events().findById(eventId).orElseThrow(Guests::unavailable);
    if (lock) {
      data.organizations().lockById(event.getOrganizationId()).orElseThrow(Guests::unavailable);
      event = data.events().lockById(eventId).orElseThrow(Guests::unavailable);
      guest = data.guests().lockById(guest.getUserId()).orElseThrow(Guests::unavailable);
    }
    if (!guest.canClaim(hash)
        || data.guests().pastRetention(guest.getUserId())
        || !eventId.equals(guest.getClaimEvent())
        || !event.isPublished()
        || !data.attendees().existsById(new EventAttendeeId(eventId, guest.getUserId()))
        || !policy.canIssue(
            new Actor(guest.getClaimIssuer(), null, false, true), guest, eventId, event.getOrganizationId())) {
      throw Guests.unavailable();
    }
    return guest;
  }

  public Claim preview(String token) {
    var guest = resolve(token, false);
    var event = data.events().findById(guest.getClaimEvent()).orElseThrow(Guests::unavailable);
    return new Claim(
        data.users().findById(guest.getUserId()).orElseThrow().getDisplayName(),
        event.getTitle(),
        Access.reference(event.getId(), guest.getUserId()),
        guest.isManagedSeries());
  }

  public boolean requestCode(String purpose, String email, String address) {
    guests.throttle(Guests.Operation.CODE, address);
    resolve(purpose.substring(CLAIM_PREFIX.length()), false);
    guests.provider().sendGuestCode(email, purpose);
    return true;
  }

  @Transactional
  public boolean claim(String token, String key, String email, String code, String address) {
    guests.throttle(Guests.Operation.START, address);
    var guest = resolve(token, true);
    var event = data.events().findById(guest.getClaimEvent()).orElseThrow(Guests::unavailable);
    if (token.equals(key)) {
      throw Guests.unavailable();
    }
    guests.finishClaim(guest, key, email, code, CLAIM_PREFIX + token);
    audit(event, guest.getUserId(), AccessAuditAction.GUEST_CLAIMED, event.getId());
    return true;
  }
}
