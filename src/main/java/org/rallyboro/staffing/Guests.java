package org.rallyboro.staffing;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.rallyboro.persistence.AccessAuditEntity;
import org.rallyboro.persistence.EventAttendeeEntity;
import org.rallyboro.persistence.EventAttendeeId;
import org.rallyboro.persistence.GuestAccessEntity;
import org.rallyboro.persistence.OffsetPage;
import org.rallyboro.persistence.ParticipantEntity;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.UserEntity;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.security.AccountMail;
import org.rallyboro.security.Accounts;
import org.rallyboro.security.MinuteLimit;
import org.rallyboro.security.SecurityConfig;
import org.rallyboro.staffing.Models.BookedSchedule;
import org.rallyboro.staffing.Models.EventData;
import org.rallyboro.staffing.Models.JobData;
import org.rallyboro.staffing.Models.RegistrationData;
import org.rallyboro.staffing.Models.ShiftData;
import org.rallyboro.staffing.Models.SignupGuidance;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class Guests {
  private final PersistenceRepositories data;
  private final EventInvitations invitations;
  private final StaffingService staffing;
  private final int limit;
  private final Optional<AccountMail> mail;

  private record ReturnTicket(UUID userId, String previousHash) {}

  private final Cache<String, ReturnTicket> tickets =
      Caffeine.newBuilder().maximumSize(2000).expireAfterWrite(Duration.ofMinutes(15)).build();

  public record GuestChoice(
      String title, String eventDate, String displayName, String reference, String ticket) {}

  private final MinuteLimit attempts = new MinuteLimit();

  public Guests(
      PersistenceRepositories data,
      EventInvitations invitations,
      StaffingService staffing,
      Optional<AccountMail> mail,
      @Value("${rallyboro.guest-starts-per-minute:30}") int limit) {
    this.mail = mail;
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

  public record GuestRegistration(UUID id, String status, ShiftData shift, BookedSchedule booked) {}

  public record Portal(
      boolean emailVerified,
      String displayName,
      String reference,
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
    if (!attempts.allow(address, limit))
      throw new DomainException(
          "LIMIT_EXCEEDED", "Too many guest requests. Please try again later.");
  }

  private GuestAccessEntity entry(String key) {
    return data.guests()
        .findByTokenHash(digest(key))
        .filter(g -> !g.isExpired())
        .orElseThrow(Guests::unavailable);
  }

  /** Internal actor only: return keys are never account/session/agent principals. */
  private Actor actor(GuestAccessEntity guest) {
    var event = data.events().findById(guest.getEventId()).orElseThrow(Guests::unavailable);
    return new Actor(guest.getUserId(), event.getOrganizationId(), false, true);
  }

  @Transactional
  public boolean begin(String token, String displayName, String returnKey, String address) {
    return begin(token, displayName, returnKey, null, null, address);
  }

  @Transactional
  public boolean begin(
      String token,
      String displayName,
      String returnKey,
      String email,
      String code,
      String address) {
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
        && !existing.get().isExpired()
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
    var guest = new GuestAccessEntity(userId, event.getId(), hash);
    mail.ifPresent(provider -> guest.verifyEmail(provider.verifyGuest(email, code, token)));
    data.guests().persist(guest);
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

  private AccountMail provider() {
    return mail.orElseThrow(
        () -> new DomainException("FEATURE_DISABLED", "Guest email access is disabled."));
  }

  public boolean requestCode(String email, String invitation, String address) {
    throttle(address);
    if (invitation != null) invitations.guestPreview(invitation);
    provider().sendGuestCode(email, invitation);
    return true;
  }

  private boolean canReturn(GuestAccessEntity guest) {
    return (data.attendees().existsById(new EventAttendeeId(guest.getEventId(), guest.getUserId()))
            && !data.events()
                .findById(guest.getEventId())
                .orElseThrow(Guests::unavailable)
                .getVisibility()
                .equals("HIDDEN"))
        || data.registrations()
            .existsByParticipantUserIdAndShiftJobEventId(guest.getUserId(), guest.getEventId());
  }

  // Proof of mailbox control permits choosing one guest, never merging participants or accounts.
  public List<GuestChoice> choices(String email, String code, String address) {
    throttle(address);
    String tag = provider().verifyGuest(email, code, null);
    return data.guests().findByEmailTagOrderByCreatedAtDesc(tag).stream()
        .filter(this::canReturn)
        .map(
            guest -> {
              var event =
                  data.events().findById(guest.getEventId()).orElseThrow(Guests::unavailable);
              String ticket = Accounts.secret();
              tickets.put(
                  SecurityConfig.digest(ticket),
                  new ReturnTicket(guest.getUserId(), guest.getTokenHash()));
              return new GuestChoice(
                  event.getTitle(),
                  event.getEventDate().toString(),
                  data.users()
                      .findById(guest.getUserId())
                      .orElseThrow(Guests::unavailable)
                      .getDisplayName(),
                  Access.reference(event.getId(), guest.getUserId()),
                  ticket);
            })
        .toList();
  }

  @Transactional
  public boolean resume(String ticket, String returnKey, String address) {
    throttle(address);
    provider();
    String hash = digest(returnKey);
    var proof = tickets.asMap().remove(digest(ticket));
    if (proof == null) throw unavailable();
    var guest = data.guests().lockById(proof.userId()).orElseThrow(Guests::unavailable);
    if (!guest.getTokenHash().equals(proof.previousHash()) || !canReturn(guest))
      throw unavailable();
    guest.renew(hash);
    return true;
  }

  public String calendar(String returnKey, UUID registrationId) {
    var guest = entry(returnKey);
    var booking =
        data.registrations()
            .findById(registrationId)
            .filter(
                r ->
                    r.getParticipant().getUserId().equals(guest.getUserId())
                        && r.getShift().getJob().getEventId().equals(guest.getEventId())
                        && "CONFIRMED".equals(r.getStatus())
                        && r.getBookedEnd().isAfter(Instant.now()))
            .orElseThrow(Guests::unavailable);
    return RallyCalendar.render(List.of(booking));
  }

  public Portal portal(String returnKey, int first, int offset) {
    if (first < 1 || first > 100 || offset < 0 || offset > 10000)
      throw new DomainException("INVALID_INPUT", "Use a page size of 1–100 and offset of 0–10000.");
    var guest = entry(returnKey);
    var actor = actor(guest);
    if (!canReturn(guest)) throw unavailable();
    var event = staffing.event(actor, guest.getEventId());
    var shifts = ScheduleReader.byShift(event);
    var registrations =
        data
            .registrations()
            .findByParticipantUserIdAndShiftJobEventId(
                guest.getUserId(),
                guest.getEventId(),
                new OffsetPage(
                    first, offset, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"))))
            .stream()
            .map(
                r ->
                    new GuestRegistration(
                        r.getId(),
                        r.getStatus(),
                        ScheduleReader.registrationShift(shifts, r),
                        ScheduleReader.booked(r)))
            .toList();
    return new Portal(
        guest.isEmailVerified(),
        data.users().findById(guest.getUserId()).orElseThrow(Guests::unavailable).getDisplayName(),
        event.reference(),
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
        .filter(
            r ->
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
    return new GuestRegistration(
        registration.id(), registration.status(), registration.shift(), registration.booked());
  }
}
