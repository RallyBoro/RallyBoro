package org.whitesborobandboosters.rallyboro.staffing;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.whitesborobandboosters.rallyboro.persistence.AccessAuditEntity;
import org.whitesborobandboosters.rallyboro.persistence.EventAttendeeEntity;
import org.whitesborobandboosters.rallyboro.persistence.EventAttendeeId;
import org.whitesborobandboosters.rallyboro.persistence.GuestAccessEntity;
import org.whitesborobandboosters.rallyboro.persistence.OffsetPage;
import org.whitesborobandboosters.rallyboro.persistence.ParticipantEntity;
import org.whitesborobandboosters.rallyboro.persistence.PersistenceRepositories;
import org.whitesborobandboosters.rallyboro.persistence.UserEntity;
import org.whitesborobandboosters.rallyboro.security.Access.Actor;
import org.whitesborobandboosters.rallyboro.security.SecurityConfig;
import org.whitesborobandboosters.rallyboro.staffing.Models.EventData;
import org.whitesborobandboosters.rallyboro.staffing.Models.JobData;
import org.whitesborobandboosters.rallyboro.staffing.Models.RegistrationData;
import org.whitesborobandboosters.rallyboro.staffing.Models.ShiftData;
import org.whitesborobandboosters.rallyboro.staffing.Models.SignupGuidance;

@Service
@Transactional(readOnly = true)
public class Guests {
  private final PersistenceRepositories data;
  private final EventInvitations invitations;
  private final StaffingService staffing;
  private final int limit;

  private record Window(long minute, int count) {}

  private final ConcurrentHashMap<String, Window> attempts = new ConcurrentHashMap<>();

  public Guests(
      PersistenceRepositories data,
      EventInvitations invitations,
      StaffingService staffing,
      @Value("${rallyboro.guest-starts-per-minute:30}") int limit) {
    this.data = data;
    this.invitations = invitations;
    this.staffing = staffing;
    this.limit = limit;
  }

  public record GuestEvent(
      UUID id,
      String organizationName,
      String title,
      String description,
      String location,
      String eventDate,
      String timezone,
      boolean signupOpen,
      boolean canParticipate,
      List<JobData> jobs) {}

  public record GuestRegistration(UUID id, String status, ShiftData shift) {}

  public record Portal(
      String displayName,
      GuestEvent event,
      List<GuestRegistration> registrations,
      List<SignupGuidance> signupGuidance) {}

  private static DomainException unavailable() {
    return new DomainException("NOT_FOUND", "This guest access is unavailable.");
  }

  private static String digest(String key) {
    if (key == null || !key.matches("[A-Za-z0-9_-]{43}")) throw unavailable();
    return SecurityConfig.digest(key);
  }

  private void throttle(String address) {
    long minute = Instant.now().getEpochSecond() / 60;
    if (attempts.size() > 10000) attempts.entrySet().removeIf(e -> e.getValue().minute() != minute);
    if (attempts.size() >= 10000 && !attempts.containsKey(address))
      throw new DomainException(
          "LIMIT_EXCEEDED", "Too many guest requests. Please try again later.");
    var current =
        attempts.compute(
            address,
            (k, v) -> new Window(minute, v == null || v.minute() != minute ? 1 : v.count() + 1));
    if (current.count() > limit)
      throw new DomainException(
          "LIMIT_EXCEEDED", "Too many guest requests. Please try again later.");
  }

  private GuestAccessEntity entry(String key) {
    return data.guests().findByTokenHash(digest(key)).orElseThrow(Guests::unavailable);
  }

  /** Internal actor only: return keys are never account/session/agent principals. */
  private Actor actor(GuestAccessEntity guest) {
    var event = data.events().findById(guest.getEventId()).orElseThrow(Guests::unavailable);
    return new Actor(guest.getUserId(), event.getOrganizationId(), false, true);
  }

  @Transactional
  public boolean begin(String token, String displayName, String returnKey, String address) {
    throttle(address);
    String hash = digest(returnKey);
    if (displayName == null || displayName.isBlank() || displayName.length() > 80)
      throw new DomainException("INVALID_INPUT", "Display name must be 1–80 characters.");
    var locked = invitations.lockInvitation(token);
    var invitation = locked.invitation();
    var event = locked.event();
    var existing = data.guests().findByTokenHash(hash);
    if (invitation.isAllowGuests()
        && existing.isPresent()
        && existing.get().getEventId().equals(event.getId())
        && invitations.claimed(invitation, existing.get().getUserId())) return true;
    invitations.requireGuestAvailable(locked);
    if (existing.isPresent()) throw unavailable();
    UUID userId = UUID.randomUUID();
    var user = new UserEntity(userId);
    user.setDisplayName(displayName.strip());
    data.users().persist(user);
    var participant = new ParticipantEntity(userId);
    participant.setUserId(userId);
    data.participants().persist(participant);
    data.guests().persist(new GuestAccessEntity(userId, event.getId(), hash));
    data.attendees().persist(new EventAttendeeEntity(new EventAttendeeId(event.getId(), userId)));
    invitations.claim(invitation, userId);
    var audit = new AccessAuditEntity(UUID.randomUUID());
    audit.setOrganizationId(event.getOrganizationId());
    audit.setActorId(userId);
    audit.setAction("EVENT_GUEST_ACCEPTED");
    audit.setTargetId(invitation.getId());
    data.audit().persist(audit);
    return true;
  }

  public Portal portal(String returnKey, int first, int offset) {
    if (first < 1 || first > 100 || offset < 0 || offset > 10000)
      throw new DomainException("INVALID_INPUT", "Use a page size of 1–100 and offset of 0–10000.");
    var guest = entry(returnKey);
    var actor = actor(guest);
    var event = staffing.event(actor, guest.getEventId());
    var registrations =
        data
            .registrations()
            .findByParticipantUserIdAndShiftJobEventId(
                guest.getUserId(),
                guest.getEventId(),
                new OffsetPage(
                    first, offset, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"))))
            .stream()
            .map(r ->
                new GuestRegistration(r.getId(), r.getStatus(), staffing.shiftData(r.getShift())))
            .toList();
    return new Portal(
        data.users().findById(guest.getUserId()).orElseThrow(Guests::unavailable).getDisplayName(),
        event(event),
        registrations,
        staffing.signupGuidance(actor, guest.getEventId()));
  }

  @Transactional
  public GuestRegistration signup(String returnKey, UUID shiftId, UUID requestId) {
    var guest = entry(returnKey);
    data.shifts()
        .findById(shiftId)
        .filter(s -> s.getJob().getEventId().equals(guest.getEventId()))
        .orElseThrow(Guests::unavailable);
    return registration(
        staffing.signup(actor(guest), shiftId, guest.getUserId(), requestId, false));
  }

  @Transactional
  public GuestRegistration cancel(String returnKey, UUID registrationId) {
    var guest = entry(returnKey);
    data.registrations()
        .findById(registrationId)
        .filter(r ->
            r.getParticipant().getUserId().equals(guest.getUserId())
                && r.getShift().getJob().getEventId().equals(guest.getEventId()))
        .orElseThrow(Guests::unavailable);
    return registration(staffing.cancel(actor(guest), registrationId, false));
  }

  private static GuestEvent event(EventData event) {
    return new GuestEvent(
        event.id(),
        event.organizationName(),
        event.title(),
        event.description(),
        event.location(),
        event.eventDate(),
        event.timezone(),
        event.signupOpen(),
        event.canParticipate(),
        event.jobs());
  }

  private static GuestRegistration registration(RegistrationData registration) {
    return new GuestRegistration(registration.id(), registration.status(), registration.shift());
  }
}
