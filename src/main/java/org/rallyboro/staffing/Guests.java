package org.rallyboro.staffing;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.rallyboro.RequestPages;
import org.rallyboro.domain.AccessAuditAction;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.domain.RegistrationStatus;
import org.rallyboro.persistence.AccessAuditEntity;
import org.rallyboro.persistence.EventAttendeeEntity;
import org.rallyboro.persistence.EventAttendeeId;
import org.rallyboro.persistence.EventEntity;
import org.rallyboro.persistence.GuestAccessEntity;
import org.rallyboro.persistence.ParticipantEntity;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.RsvpRules;
import org.rallyboro.persistence.StaffingSpecifications;
import org.rallyboro.persistence.UserEntity;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.security.AccountMail;
import org.rallyboro.security.Accounts;
import org.rallyboro.security.MinuteLimit;
import org.rallyboro.security.SecurityConfig;
import org.rallyboro.security.TokenFormat;
import org.rallyboro.staffing.Models.BookedSchedule;
import org.rallyboro.staffing.Models.EventData;
import org.rallyboro.staffing.Models.JobData;
import org.rallyboro.staffing.Models.RegistrationData;
import org.rallyboro.staffing.Models.SeriesDate;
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

  public record GuestChoice(String title, String eventDate, String displayName, String reference, String ticket) {}

  private final MinuteLimit attempts = new MinuteLimit();

  public Guests(
      PersistenceRepositories data,
      EventInvitations invitations,
      StaffingService staffing,
      Optional<AccountMail> mail,
      @Value("${rallyboro.guest-email-enabled:false}") boolean guestEmailEnabled,
      @Value("${rallyboro.guest-starts-per-minute:30}") int limit) {
    this.mail = guestEmailEnabled ? mail : Optional.empty();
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
      String startsAt,
      String endsAt,
      boolean signupOpen,
      boolean canParticipate,
      boolean cancelled,
      RsvpRules rsvpRules,
      List<JobData> jobs) {}

  public record GuestRegistration(UUID id, String status, ShiftData shift, BookedSchedule booked) {}

  public record Portal(
      boolean emailVerified,
      String displayName,
      String reference,
      GuestEvent event,
      List<SeriesDate> dates,
      List<GuestRegistration> registrations,
      List<SignupGuidance> signupGuidance) {}

  static DomainException unavailable() {
    return new DomainException(DomainErrorCode.NOT_FOUND, "This guest access is unavailable.");
  }

  private static String digest(String key) {
    if (!TokenFormat.isValid(key)) {
      throw unavailable();
    }
    return SecurityConfig.digest(key);
  }

  enum Operation {
    START,
    CODE,
    RECOVERY
  }

  void throttle(Operation operation, String address) {
    if (!attempts.allow(operation + ":" + address, limit)) {
      throw new DomainException(DomainErrorCode.LIMIT_EXCEEDED, "Too many guest requests. Please try again later.");
    }
  }

  GuestAccessEntity entry(String key) {
    return data.guests()
        .findByTokenHash(digest(key))
        .filter(g -> !g.isExpired() && !data.guests().pastRetention(g.getUserId()))
        .orElseThrow(Guests::unavailable);
  }

  /** Internal actor only: return keys are never account/session/agent principals. */
  public Actor supplyActor(String key) {
    return actor(entry(key));
  }

  private Actor actor(GuestAccessEntity guest) {
    var event = data.events().findById(guest.getEventId()).orElseThrow(Guests::unavailable);
    return new Actor(guest.getUserId(), event.getOrganizationId(), false, true);
  }

  @Transactional
  public boolean begin(String token, String displayName, String returnKey, String address) {
    return begin(token, displayName, returnKey, null, null, address);
  }

  @Transactional
  public boolean begin(String token, String displayName, String returnKey, String email, String code, String address) {
    throttle(Operation.START, address);
    String hash = digest(returnKey);
    if (displayName == null || displayName.isBlank() || displayName.length() > 80) {
      throw new DomainException(DomainErrorCode.INVALID_INPUT, "Display name must be 1–80 characters.");
    }
    var locked = invitations.lockInvitation(token);
    var invitation = locked.invitation();
    var event = locked.event();
    var existing = data.guests().findByTokenHash(hash);
    if (invitation.isAllowGuests()
        && existing.isPresent()
        && !existing.get().isExpired()
        && !data.guests().pastRetention(existing.get().getUserId())
        && existing.get().getEventId().equals(event.getId())
        && invitations.claimed(invitation, existing.get().getUserId())) {
      return true;
    }
    invitations.requireGuestAvailable(locked);
    if (existing.isPresent()) {
      throw unavailable();
    }
    var guest = createIdentity(event, displayName, hash, invitations.seriesAuthority(locked));
    UUID userId = guest.getUserId();
    mail.ifPresent(provider -> guest.verifyEmail(provider.verifyGuest(email, code, token)));
    mail.ifPresent(provider -> provider.sendGuestLink(email, returnKey));
    invitations.claim(invitation, userId);
    data.audit()
        .persist(
            new AccessAuditEntity(
                event.getOrganizationId(), userId, AccessAuditAction.EVENT_GUEST_ACCEPTED, invitation.getId()));
    return true;
  }

  GuestAccessEntity createIdentity(EventEntity event, String displayName, String hash, boolean series) {
    UUID userId = UUID.randomUUID();
    var user = new UserEntity(userId);
    user.setDisplayName(displayName.strip());
    data.users().persist(user);
    var participant = new ParticipantEntity(userId);
    participant.setUserId(userId);
    data.participants().persist(participant);
    var guest = new GuestAccessEntity(userId, event.getId(), hash);

    data.guests().persist(guest);
    var dates = series ? data.events().findBySeriesIdOrderByEventDate(event.getSeriesId()) : List.of(event);
    for (var date : dates) {
      var grant = new EventAttendeeEntity(new EventAttendeeId(date.getId(), userId));
      if (series && date.getId().equals(event.getId())) {
        grant.enableSeries();
      }
      data.attendees().persist(grant);
    }
    return guest;
  }

  void finishClaim(GuestAccessEntity guest, String key, String email, String code, String purpose) {
    String hash = digest(key);
    if (data.guests().findByTokenHash(hash).isPresent()) {
      throw unavailable();
    }
    guest.claim(hash);
    mail.ifPresent(provider -> {
      guest.verifyEmail(provider.verifyGuest(email, code, purpose));
      provider.sendGuestLink(email, key);
    });
  }

  public boolean emailEnabled() {
    return mail.isPresent();
  }

  AccountMail provider() {
    return mail.orElseThrow(
        () -> new DomainException(DomainErrorCode.FEATURE_DISABLED, "Guest email access is disabled."));
  }

  public boolean requestCode(String email, String invitation, String address) {
    throttle(Operation.CODE, address);
    if (invitation != null) {
      invitations.guestPreview(invitation);
    }
    provider().sendGuestCode(email, invitation);
    return true;
  }

  // Explicit grants let managers remove individual dates without losing other bookings.
  private List<SeriesDate> dates(GuestAccessEntity guest) {
    var source = data.events().findById(guest.getEventId()).orElseThrow(Guests::unavailable);
    return data
        .events()
        .findAll(StaffingSpecifications.guestDates(guest.getUserId(), source.getSeriesId()), Sort.by("eventDate"))
        .stream()
        .map(e -> new SeriesDate(e.getId(), e.getEventDate().toString()))
        .toList();
  }

  private UUID defaultDate(GuestAccessEntity guest, List<SeriesDate> dates) {
    return dates.stream()
        .filter(d -> d.id().equals(guest.getEventId()))
        .findFirst()
        .or(() -> dates.stream().findFirst())
        .orElseThrow(Guests::unavailable)
        .id();
  }

  // Proof of mailbox control permits choosing one guest, never merging participants or accounts.
  public List<GuestChoice> choices(String email, String code, String address) {
    throttle(Operation.RECOVERY, address);
    String tag = provider().verifyGuest(email, code, null);
    return data.guests().findByEmailTagOrderByCreatedAtDesc(tag).stream()
        .<GuestChoice>mapMulti((guest, choices) -> {
          if (data.guests().pastRetention(guest.getUserId())) {
            return;
          }
          var available = dates(guest);
          if (available.isEmpty()) {
            return;
          }
          var event = data.events().findById(defaultDate(guest, available)).orElseThrow(Guests::unavailable);
          String ticket = Accounts.secret();
          tickets.put(SecurityConfig.digest(ticket), new ReturnTicket(guest.getUserId(), guest.getTokenHash()));
          choices.accept(
              new GuestChoice(
                  event.getTitle(),
                  event.getEventDate().toString(),
                  data.users().findById(guest.getUserId()).orElseThrow(Guests::unavailable).getDisplayName(),
                  Access.reference(event.getId(), guest.getUserId()),
                  ticket));
        })
        .toList();
  }

  @Transactional
  public boolean resume(String ticket, String returnKey, String address) {
    throttle(Operation.RECOVERY, address);
    provider();
    String hash = digest(returnKey);
    var proof = tickets.asMap().remove(digest(ticket));
    if (proof == null) {
      throw unavailable();
    }
    var guest = data.guests().lockById(proof.userId()).orElseThrow(Guests::unavailable);
    if (guest.isConverted()
        || guest.isAnonymized()
        || data.guests().pastRetention(guest.getUserId())
        || !guest.getTokenHash().equals(proof.previousHash())
        || dates(guest).isEmpty()) {
      throw unavailable();
    }
    guest.renew(hash);
    return true;
  }

  public String calendar(String returnKey, UUID registrationId) {
    var guest = entry(returnKey);
    var bookings =
        data.registrations()
            .findByParticipantUserIdAndStatusAndResponseIdIsNullAndBookedEndAfterOrderByBookedStartAscIdAsc(
                guest.getUserId(), RegistrationStatus.CONFIRMED, Instant.now());
    if (registrationId == null) {
      return RallyCalendar.render(bookings, staffing.upcomingAttendance(guest.getUserId()));
    }
    return RallyCalendar.render(
        List.of(
            bookings.stream()
                .filter(r -> r.getId().equals(registrationId))
                .findFirst()
                .orElseThrow(Guests::unavailable)));
  }

  public String eventCalendar(String returnKey, UUID eventId) {
    var guest = entry(returnKey);
    if (dates(guest).stream().noneMatch(d -> d.id().equals(eventId))) {
      throw unavailable();
    }
    var event = staffing.event(actor(guest), eventId);
    if (!event.canParticipate()) {
      throw unavailable();
    }
    return RallyCalendar.schedule(event);
  }

  public Portal portal(String returnKey, int first, int offset) {
    return portal(returnKey, null, first, offset);
  }

  public Portal portal(String returnKey, UUID eventId, int first, int offset) {
    var page = RequestPages.page(first, offset, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")));
    var guest = entry(returnKey);
    var actor = actor(guest);
    var dates = dates(guest);
    UUID selected = eventId == null ? defaultDate(guest, dates) : eventId;
    if (dates.stream().noneMatch(d -> d.id().equals(selected))) {
      throw unavailable();
    }
    var event = staffing.event(actor, selected);
    var shifts = ScheduleReader.byShift(event);
    var registrations =
        data.registrations().findByParticipantUserIdAndShiftJobEventId(guest.getUserId(), selected, page).stream()
            .map(r ->
                new GuestRegistration(
                    r.getId(),
                    r.participationStatus(),
                    ScheduleReader.registrationShift(shifts, r),
                    ScheduleReader.booked(r)))
            .toList();
    return new Portal(
        guest.isEmailVerified(),
        data.users().findById(guest.getUserId()).orElseThrow(Guests::unavailable).getDisplayName(),
        event.reference(),
        event(event),
        dates,
        registrations,
        staffing.signupGuidance(actor, selected));
  }

  public List<Models.Answer> previousAnswers(String key, UUID shiftId) {
    return staffing.previousAnswers(actor(entry(key)), shiftId);
  }

  @Transactional
  public GuestRegistration signup(String returnKey, UUID shiftId, UUID requestId) {
    return signup(returnKey, shiftId, requestId, null);
  }

  @Transactional
  public GuestRegistration signup(String returnKey, UUID shiftId, UUID requestId, List<Models.AnswerInput> answers) {
    var guest = entry(returnKey);
    data.shifts()
        .findById(shiftId)
        .filter(s -> data.attendees().existsById(new EventAttendeeId(s.getJob().getEventId(), guest.getUserId())))
        .orElseThrow(Guests::unavailable);
    return registration(staffing.signup(actor(guest), shiftId, guest.getUserId(), requestId, false, answers));
  }

  @Transactional
  public GuestRegistration cancel(String returnKey, UUID registrationId) {
    var guest = entry(returnKey);
    data.registrations()
        .findById(registrationId)
        .filter(r -> r.getParticipant().getUserId().equals(guest.getUserId()))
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
        event.startsAt(),
        event.endsAt(),
        event.signupOpen(),
        event.canParticipate(),
        event.cancelled(),
        event.rsvpRules(),
        event.jobs());
  }

  private static GuestRegistration registration(RegistrationData registration) {
    return new GuestRegistration(registration.id(), registration.status(), registration.shift(), registration.booked());
  }
}
