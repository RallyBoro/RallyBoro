package org.rallyboro.staffing;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.rallyboro.domain.AccessAuditAction;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.domain.EventVisibility;
import org.rallyboro.persistence.AccessAuditEntity;
import org.rallyboro.persistence.EventAttendeeEntity;
import org.rallyboro.persistence.EventAttendeeId;
import org.rallyboro.persistence.EventEntity;
import org.rallyboro.persistence.EventInvitationEntity;
import org.rallyboro.persistence.EventLinkClaimEntity;
import org.rallyboro.persistence.OffsetPage;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.security.Accounts;
import org.rallyboro.security.SecurityConfig;
import org.rallyboro.staffing.Models.AssignmentCandidate;
import org.rallyboro.staffing.Models.EventData;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class EventInvitations {
  private final PersistenceRepositories data;
  private final Access access;
  private final StaffingService staffing;

  public EventInvitations(PersistenceRepositories data, Access access, StaffingService staffing) {
    this.data = data;
    this.access = access;
    this.staffing = staffing;
  }

  public record Invitation(
      UUID id,
      UUID eventId,
      String title,
      String description,
      String location,
      String eventDate,
      String timezone,
      String organizationName,
      boolean signupOpen,
      boolean allowGuests,
      boolean reusable,
      String expiresAt,
      String status) {}

  public record InvitationGrant(String token, Invitation invitation) {}

  private static DomainException unavailable() {
    return new DomainException(DomainErrorCode.NOT_FOUND, "This event invitation is unavailable.");
  }

  private static void require(boolean valid) {
    if (!valid) {
      throw unavailable();
    }
  }

  private static OffsetPage page(int first, int offset, Sort sort) {
    if (first < 1 || first > 100 || offset < 0 || offset > 10000) {
      throw new DomainException(DomainErrorCode.INVALID_INPUT, "Use a page size of 1–100 and offset of 0–10000.");
    }
    return new OffsetPage(first, offset, sort);
  }

  private EventEntity event(UUID id) {
    return data.events().findById(id).orElseThrow(EventInvitations::unavailable);
  }

  private EventEntity lockEvent(UUID id) {
    UUID org = event(id).getOrganizationId();
    data.organizations().lockById(org).orElseThrow(EventInvitations::unavailable);
    return data.events().lockById(id).orElseThrow(EventInvitations::unavailable);
  }

  private void manager(Actor actor, EventEntity event) {
    Access.requireSession(actor);
    access.write(actor);
    access.requireEvent(actor, event.getId(), event.getOrganizationId());
  }

  private boolean issuer(EventInvitationEntity invitation, EventEntity event) {
    return access.manageEvent(
        new Actor(invitation.getCreatedBy(), null, false, true), event.getId(), event.getOrganizationId());
  }

  private Invitation view(EventInvitationEntity invitation, EventEntity event) {
    String status =
        invitation.getAcceptedBy() != null
            ? "ACCEPTED"
            : invitation.isRevoked()
                ? "REVOKED"
                : invitation.getExpiresAt() != null && !invitation.getExpiresAt().isAfter(Instant.now())
                    ? "EXPIRED"
                    : !issuer(invitation, event) ? "ISSUER_REMOVED" : "AVAILABLE";
    return new Invitation(
        invitation.getId(),
        event.getId(),
        event.getTitle(),
        event.getDescription(),
        event.getLocation(),
        event.getEventDate().toString(),
        event.getTimezone(),
        event.getOrganization().getName(),
        event.isSignupOpen(),
        invitation.isAllowGuests(),
        invitation.isReusable(),
        Objects.toString(invitation.getExpiresAt(), null),
        status);
  }

  private EventInvitationEntity tokenRow(String token) {
    require(token != null && token.matches("[A-Za-z0-9_-]{43}"));
    return data.eventInvitations()
        .findByTokenHash(SecurityConfig.digest(token))
        .orElseThrow(EventInvitations::unavailable);
  }

  private Invitation usable(Actor actor, EventInvitationEntity invitation, EventEntity event) {
    require(event.getVisibility() != EventVisibility.HIDDEN);
    var result = view(invitation, event);
    if (invitation.isReusable() && claimed(invitation, actor.id())) {
      require(access.participate(actor, event.getId(), event.getOrganizationId()));
    }
    boolean own =
        actor.id().equals(invitation.getAcceptedBy())
            && access.participate(actor, event.getId(), event.getOrganizationId());
    require(result.status().equals("AVAILABLE") || (result.status().equals("ACCEPTED") && own));
    return result;
  }

  private void audit(Actor actor, EventEntity event, AccessAuditAction action, UUID target) {
    data.audit().persist(new AccessAuditEntity(event.getOrganizationId(), actor.id(), action, target));
  }

  @Transactional
  public InvitationGrant create(Actor actor, UUID eventId) {
    return create(actor, eventId, false);
  }

  @Transactional
  public InvitationGrant create(Actor actor, UUID eventId, boolean allowGuests) {
    return issue(actor, eventId, allowGuests, false, 7, null);
  }

  public Invitation shareLink(Actor actor, UUID eventId) {
    var event = event(eventId);
    manager(actor, event);
    return data.eventInvitations()
        .findByEventIdAndReusableTrueAndRevokedFalse(eventId)
        .map(i -> view(i, event))
        .orElse(null);
  }

  @Transactional
  public InvitationGrant share(Actor actor, UUID eventId, boolean allowGuests, Integer days, UUID replaceId) {
    if (days != null && (days < 1 || days > 365)) {
      throw new DomainException(DomainErrorCode.INVALID_INPUT, "Choose a lifetime of 1–365 days or no expiry.");
    }
    return issue(actor, eventId, allowGuests, true, days, replaceId);
  }

  private InvitationGrant issue(
      Actor actor, UUID eventId, boolean allowGuests, boolean reusable, Integer days, UUID replaceId) {
    var event = lockEvent(eventId);
    manager(actor, event);
    if (event.getVisibility() == EventVisibility.HIDDEN) {
      throw new DomainException(DomainErrorCode.INVALID_INPUT, "Make the event visible before inviting volunteers.");
    }
    if (reusable) {
      var current = data.eventInvitations().findByEventIdAndReusableTrueAndRevokedFalse(eventId);
      if (!Objects.equals(current.map(EventInvitationEntity::getId).orElse(null), replaceId)) {
        throw new DomainException(DomainErrorCode.CONFLICT, "The group link changed. Review it before replacing it.");
      }
      current.ifPresent(old -> {
        old.setRevoked(true);
        data.eventInvitations().flush();
        audit(actor, event, AccessAuditAction.EVENT_LINK_REVOKED, old.getId());
      });
    } else if (data.eventInvitations()
            .countByEventIdAndReusableFalseAndRevokedFalseAndAcceptedByIsNullAndExpiresAtAfter(eventId, Instant.now())
        >= 100) {
      throw new DomainException(DomainErrorCode.LIMIT_EXCEEDED, "Revoke an invitation before creating another.");
    }
    String token = Accounts.secret();
    var invitation = new EventInvitationEntity(UUID.randomUUID());
    invitation.setEventId(eventId);
    invitation.setAllowGuests(allowGuests);
    invitation.setCreatedBy(actor.id());
    invitation.setTokenHash(SecurityConfig.digest(token));
    invitation.setReusable(reusable);
    if (days != null) {
      invitation.setExpiresAt(Instant.now().plus(days, ChronoUnit.DAYS));
    }
    data.eventInvitations().persist(invitation);
    audit(
        actor,
        event,
        reusable ? AccessAuditAction.EVENT_LINK_CREATED : AccessAuditAction.EVENT_INVITATION_CREATED,
        invitation.getId());
    return new InvitationGrant(token, view(invitation, event));
  }

  public Invitation preview(Actor actor, String token) {
    Access.requireSession(actor);
    var invitation = tokenRow(token);
    return usable(actor, invitation, invitation.getEvent());
  }

  @Transactional
  public EventData accept(Actor actor, String token) {
    Access.requireSession(actor);
    access.write(actor);
    var locked = lockInvitation(token);
    var event = locked.event();
    var invitation = locked.invitation();
    usable(actor, invitation, event);
    if (!claimed(invitation, actor.id())) {
      var key = new EventAttendeeId(event.getId(), actor.id());
      if (!access.member(actor, event.getOrganizationId()) && !data.attendees().existsById(key)) {
        data.attendees().persist(new EventAttendeeEntity(key));
      }
      claim(invitation, actor.id());
      audit(actor, event, AccessAuditAction.EVENT_INVITATION_ACCEPTED, invitation.getId());
    }
    return staffing.event(actor, event.getId());
  }

  public List<Invitation> list(Actor actor, UUID eventId, int first, int offset) {
    var page = page(first, offset, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")));
    var event = event(eventId);
    manager(actor, event);
    return data.eventInvitations().findByEventIdAndReusableFalse(eventId, page).stream()
        .map(i -> view(i, event))
        .toList();
  }

  @Transactional
  public boolean revoke(Actor actor, UUID eventId, UUID id) {
    var event = lockEvent(eventId);
    manager(actor, event);
    data.eventInvitations()
        .findById(id)
        .filter(i -> i.getEventId().equals(eventId) && i.getAcceptedBy() == null && !i.isRevoked())
        .ifPresent(i -> {
          i.setRevoked(true);
          audit(
              actor,
              event,
              i.isReusable() ? AccessAuditAction.EVENT_LINK_REVOKED : AccessAuditAction.EVENT_INVITATION_REVOKED,
              id);
        });
    return true;
  }

  public List<AssignmentCandidate> attendees(Actor actor, UUID eventId, int first, int offset) {
    var page = page(first, offset, Sort.by("user.displayName", "id.userId"));
    manager(actor, event(eventId));
    return data.attendees().findByIdEventId(eventId, page).stream()
        .map(a ->
            new AssignmentCandidate(
                a.getId().getUserId(),
                a.getUser().getDisplayName(),
                Access.reference(eventId, a.getId().getUserId()),
                data.guests().existsById(a.getId().getUserId())))
        .toList();
  }

  @Transactional
  public boolean remove(Actor actor, UUID eventId, UUID userId) {
    var event = lockEvent(eventId);
    manager(actor, event);
    var key = new EventAttendeeId(eventId, userId);
    data.attendees()
        .findById(key)
        .ifPresent(attendee -> {
          // Also block this account from rejoining through an already distributed link.
          data.eventInvitations()
              .findByEventIdAndReusableTrueAndRevokedFalse(eventId)
              .filter(link -> !data.guests().existsById(userId) && !claimed(link, userId))
              .ifPresent(link -> claim(link, userId));
          data.attendees().delete(attendee);
          audit(actor, event, AccessAuditAction.EVENT_ATTENDEE_REMOVED, userId);
        });
    return true;
  }

  /** Caller holds the organization lock, shared with invitation creation/acceptance. */
  @Transactional
  public void invalidateIssuer(UUID organizationId, UUID userId) {
    for (var invitation :
        data.eventInvitations()
            .findByCreatedByAndAcceptedByIsNullAndRevokedFalseAndEventOrganizationId(userId, organizationId)) {
      if (!issuer(invitation, invitation.getEvent())) {
        invitation.setRevoked(true);
      }
    }
  }

  boolean claimed(EventInvitationEntity invitation, UUID userId) {
    return invitation.isReusable()
        ? data.linkClaims().existsByInvitationIdAndUserId(invitation.getId(), userId)
        : userId.equals(invitation.getAcceptedBy());
  }

  void claim(EventInvitationEntity invitation, UUID userId) {
    if (invitation.isReusable()) {
      data.linkClaims().persist(new EventLinkClaimEntity(invitation.getId(), userId));
    } else {
      invitation.setAcceptedBy(userId);
    }
  }

  record LockedInvitation(EventEntity event, EventInvitationEntity invitation) {}

  LockedInvitation lockInvitation(String token) {
    var initial = tokenRow(token);
    var event = lockEvent(initial.getEventId());
    var invitation = data.eventInvitations().lockById(initial.getId()).orElseThrow(EventInvitations::unavailable);
    return new LockedInvitation(event, invitation);
  }

  boolean seriesAuthority(LockedInvitation locked) {
    return access.organizer(
        new Actor(locked.invitation().getCreatedBy(), null, false, true), locked.event().getOrganizationId());
  }

  void requireGuestAvailable(LockedInvitation locked) {
    require(
        locked.invitation().isAllowGuests()
            && locked.event().getVisibility() != EventVisibility.HIDDEN
            && view(locked.invitation(), locked.event()).status().equals("AVAILABLE"));
  }

  public Invitation guestPreview(String token) {
    var invitation = tokenRow(token);
    var locked = new LockedInvitation(invitation.getEvent(), invitation);
    requireGuestAvailable(locked);
    return view(invitation, locked.event());
  }
}
