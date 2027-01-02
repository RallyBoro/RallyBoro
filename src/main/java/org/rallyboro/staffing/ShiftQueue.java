package org.rallyboro.staffing;

import static org.rallyboro.staffing.DomainException.require;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.domain.QueueStatus;
import org.rallyboro.domain.RegistrationStatus;
import org.rallyboro.persistence.EventEntity;
import org.rallyboro.persistence.MutationReceiptEntity;
import org.rallyboro.persistence.ParticipantEntity;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.PromotionEmail;
import org.rallyboro.persistence.PromotionEmailRepository;
import org.rallyboro.persistence.QueueRules;
import org.rallyboro.persistence.ReceiptId;
import org.rallyboro.persistence.RegistrationEntity;
import org.rallyboro.persistence.ShiftEntity;
import org.rallyboro.persistence.ShiftRequest;
import org.rallyboro.persistence.ShiftRequestRepository;
import org.rallyboro.push.PushQueue;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.security.AccountMail;
import org.rallyboro.security.MinuteLimit;
import org.rallyboro.security.SecurityConfig;
import org.rallyboro.staffing.Models.Answer;
import org.rallyboro.staffing.Models.AnswerInput;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ShiftQueue {
  public enum Action {
    APPROVE,
    DECLINE,
    PROMOTE,
    WITHDRAW,
    OPT_IN,
    OPT_OUT
  }

  public record Info(
      boolean approvalRequired,
      boolean applicationsEnabled,
      boolean waitlistEnabled,
      int pending,
      int waiting,
      UUID mine,
      QueueStatus status,
      boolean automatic,
      boolean autoAvailable,
      int cutoffHours) {}

  public record Entry(
      UUID id,
      QueueStatus status,
      String name,
      String jobName,
      String eventTitle,
      String startsAt,
      String timezone,
      Integer position,
      boolean automatic,
      boolean autoAvailable,
      int cutoffHours,
      boolean conflict,
      List<Answer> answers,
      boolean emailFailed) {}

  private static final List<QueueStatus> ACTIVE = List.of(QueueStatus.PENDING, QueueStatus.WAITLISTED);
  private static final String RESOLVE = "Resolve outstanding requests before moving or deleting this schedule.";
  private final Rsvps rsvps;
  private final MinuteLimit applications = new MinuteLimit();
  private final PersistenceRepositories data;
  private final Access access;
  private final ShiftRequestRepository requests;
  private final PromotionEmailRepository emails;
  private final Optional<AccountMail> mail;
  private final ManagedGuestPolicy managed;
  private final boolean guestMail;
  private final boolean approvals;
  private final boolean waitlists;
  private final int cutoff;

  private final PushQueue push;

  public ShiftQueue(
      Rsvps rsvps,
      ManagedGuestPolicy managed,
      PushQueue push,
      PersistenceRepositories data,
      Access access,
      ShiftRequestRepository requests,
      PromotionEmailRepository emails,
      Optional<AccountMail> mail,
      @Value("${rallyboro.guest-email-enabled:false}") boolean guestMail,
      @Value("${rallyboro.approvals-enabled}") boolean approvals,
      @Value("${rallyboro.waitlists-enabled}") boolean waitlists,
      @Value("${rallyboro.auto-promotion-cutoff-hours}") int cutoff) {
    this.rsvps = rsvps;
    if (cutoff < 0) {
      throw new IllegalArgumentException("Promotion cutoff must be nonnegative.");
    }
    this.push = push;
    this.data = data;
    this.access = access;
    this.requests = requests;
    this.emails = emails;
    this.mail = mail;
    this.managed = managed;
    this.guestMail = guestMail;
    this.approvals = approvals;
    this.waitlists = waitlists;
    this.cutoff = cutoff;
  }

  boolean approvals() {
    return approvals;
  }

  boolean waitlists() {
    return waitlists;
  }

  QueueRules settings(QueueRules old, QueueRules input) {
    if (input == null) {
      return old;
    }
    require(
        (approvals || input.approvalRequired() == null) && (waitlists || input.waitlistEnabled() == null),
        DomainErrorCode.FORBIDDEN,
        "This signup option is disabled.");
    return new QueueRules(
        approvals ? input.approvalRequired() : old.approvalRequired(),
        waitlists ? input.waitlistEnabled() : old.waitlistEnabled());
  }

  private static boolean enabled(Boolean override, Boolean fallback) {
    return Boolean.TRUE.equals(override == null ? fallback : override);
  }

  private boolean review(ShiftEntity shift) {
    return enabled(shift.getQueueRules().approvalRequired(), shift.getJob().getQueueRules().approvalRequired());
  }

  private boolean waiting(ShiftEntity shift) {
    return waitlists
        && enabled(shift.getQueueRules().waitlistEnabled(), shift.getJob().getQueueRules().waitlistEnabled());
  }

  void requireEmptyShift(UUID id) {
    require(!requests.existsByShiftIdAndStatusIn(id, ACTIVE), DomainErrorCode.CONFLICT, RESOLVE);
  }

  void requireEmptyJob(UUID id) {
    require(!requests.existsByShiftJobIdAndStatusIn(id, ACTIVE), DomainErrorCode.CONFLICT, RESOLVE);
  }

  private ShiftEntity lock(UUID id) {
    var shift = data.shifts().findById(id).orElseThrow(StaffingService::unavailable);
    data.events().lockById(shift.getJob().getEventId()).orElseThrow(StaffingService::unavailable);
    data.jobs().lockById(shift.getJobId()).filter(job -> !job.isRemoved()).orElseThrow(StaffingService::unavailable);
    return data.shifts().lockById(id).filter(row -> !row.isRemoved()).orElseThrow(StaffingService::unavailable);
  }

  private ParticipantEntity participant(UUID user) {
    var row = data.participants().findByUserId(user).orElseThrow(StaffingService::unavailable);
    return data.participants().lockById(row.getId()).orElseThrow(StaffingService::unavailable);
  }

  private boolean eligible(UUID user, EventEntity event) {
    return access.participate(new Actor(user, null, false, true), event.getId(), event.getOrganizationId());
  }

  private boolean open(ShiftEntity shift) {
    var event = shift.getJob().getEvent();
    return !shift.isCancelled()
        && event.isPublished()
        && event.isSignupOpen()
        && shift.getEndsAt().isAfter(Instant.now());
  }

  private boolean room(ShiftEntity shift) {
    return data.registrations().countByShiftIdAndStatus(shift.getId(), RegistrationStatus.CONFIRMED)
        < shift.getCapacity();
  }

  boolean conflict(ShiftEntity shift, UUID participant) {
    return data.registrations()
        .existsByParticipantIdAndStatusAndResponseIdIsNullAndBookedStartLessThanAndBookedEndGreaterThan(
            participant, RegistrationStatus.CONFIRMED, shift.getEndsAt(), shift.getStartsAt());
  }

  // Callers hold the event and participant locks. All paths use the same capacity and overlap checks.
  RegistrationEntity register(ShiftEntity shift, ParticipantEntity participant, String answers, boolean assignment) {
    require(room(shift), DomainErrorCode.FULL, "This shift is full. Please choose another shift.");
    require(
        !conflict(shift, participant.getId()),
        DomainErrorCode.OVERLAP,
        assignment
            ? "This participant already has a shift at that time."
            : "You already have a shift at this time. View My registrations to review your bookings.");
    rsvps.register(shift.getJob().getEvent(), participant.getUserId());
    var registration = new RegistrationEntity(UUID.randomUUID());
    registration.setParticipantId(participant.getId());
    registration.setShiftId(shift.getId());
    registration.setStatus(RegistrationStatus.CONFIRMED);
    registration.setAnswers(answers);
    registration.captureSchedule(shift, shift.getJob().getEvent().getTimezone());
    data.registrations().persist(registration);
    return registration;
  }

  RegistrationEntity direct(ShiftEntity shift, ParticipantEntity participant, List<AnswerInput> answers, UUID manager) {
    return direct(shift, participant, answers, manager, false);
  }

  RegistrationEntity direct(
      ShiftEntity shift, ParticipantEntity participant, List<AnswerInput> answers, UUID manager, boolean agreed) {
    if (manager != null
        && !managed.enabled()
        && data.guests().findById(participant.getUserId()).map(g -> g.isManaged()).orElse(false)) {
      managed.requireEnabled();
    }
    var active = requests.findByShiftIdAndUserIdAndStatusIn(shift.getId(), participant.getUserId(), ACTIVE);
    require(
        manager != null || (!review(shift) && active.isEmpty()),
        DomainErrorCode.CONFLICT,
        "Use the shift request workflow.");
    if (active.isEmpty()) {
      return register(shift, participant, Questions.capture(shift, answers), manager != null);
    }
    var row = active.get();
    if (row.getStatus() == QueueStatus.WAITLISTED && agreed && waitlists && manager != null) {
      var promoted = register(shift, participant, row.getAnswers(), true);
      row.confirm(promoted.getId(), manager);
      return promoted;
    }
    require(
        row.getStatus() == QueueStatus.PENDING,
        DomainErrorCode.CONFLICT,
        "Confirm volunteer agreement before promotion.");
    checkReview(shift);
    row.decide(manager, true);
    var registration = register(shift, participant, row.getAnswers(), true);
    row.confirm(registration.getId(), manager);
    return registration;
  }

  private void checkReview(ShiftEntity shift) {
    require(
        approvals && shift.getJob().getEvent().getStartsAt().isAfter(Instant.now()),
        DomainErrorCode.CLOSED,
        "Application review is closed.");
  }

  private boolean verified(UUID user) {
    return waitlists
        && mail.isPresent()
        && (data.credentials().findById(user).map(c -> c.getVerifiedEmail() != null).orElse(false)
            || (guestMail && data.guests().findById(user).map(g -> g.isEmailVerified()).orElse(false)));
  }

  private boolean timely(ShiftEntity shift) {
    return beforeCutoff(Instant.now(), shift.getStartsAt(), cutoff);
  }

  static boolean beforeCutoff(Instant now, Instant start, int hours) {
    return Duration.between(now, start).compareTo(Duration.ofHours(hours)) >= 0;
  }

  private void consent(ShiftRequest row, String input) {
    UUID user = row.getUser().getId();
    require(
        waiting(row.getShift()) && timely(row.getShift()) && verified(user),
        DomainErrorCode.INVALID_INPUT,
        "Automatic promotion is unavailable.");
    row.setRecipient(
        mail.orElseThrow()
            .verifiedRecipient(
                row.getId(),
                data.credentials().findById(user).orElse(null),
                guestMail ? data.guests().findById(user).orElse(null) : null,
                input));
  }

  String recipient(ShiftRequest row) {
    if (mail.isEmpty() || row.getRecipient() == null) {
      return null;
    }
    UUID user = row.getUser().getId();
    return mail.get()
        .verifiedAddress(
            row.getId(),
            row.getRecipient(),
            data.credentials().findById(user).orElse(null),
            guestMail ? data.guests().findById(user).orElse(null) : null);
  }

  @Transactional
  public UUID join(
      Actor actor, UUID shiftId, UUID requestId, List<AnswerInput> answers, boolean automatic, String guestEmail) {
    access.write(actor);
    var initial = data.shifts().findById(shiftId).orElseThrow(StaffingService::unavailable).getJob().getEvent();
    if (!access.participate(actor, initial.getId(), initial.getOrganizationId())) {
      Access.denied();
    }
    var shift = lock(shiftId);
    data.users().lockActive(actor.id());
    var event = shift.getJob().getEvent();
    if (!access.participate(actor, event.getId(), event.getOrganizationId())) {
      Access.denied();
    }
    var person = participant(actor.id());
    var key = new ReceiptId(actor.id(), requestId);
    String fingerprint = SecurityConfig.digest("queue" + shiftId + automatic + Questions.fingerprint(answers));
    var previous = data.receipts().findById(key);
    if (previous.isPresent()) {
      require(
          previous.get().getFingerprint().equals(fingerprint),
          DomainErrorCode.CONFLICT,
          "This request ID was already used for another action.");
      return previous.get().getResultId();
    }
    require(open(shift), DomainErrorCode.CLOSED, "Signup is closed.");
    boolean approval = review(shift);
    if (approval) {
      checkReview(shift);
    }
    require(
        room(shift) ? approval : waiting(shift),
        DomainErrorCode.CONFLICT,
        "Availability changed. Reload the schedule.");
    require(
        requests.findByShiftIdAndUserIdAndStatusIn(shiftId, actor.id(), ACTIVE).isEmpty()
            && data.registrations()
                .findByParticipantIdAndShiftIdAndStatus(person.getId(), shiftId, RegistrationStatus.CONFIRMED)
                .isEmpty(),
        DomainErrorCode.CONFLICT,
        "You already have a request or place.");
    require(
        applications.allow(actor.id().toString(), 30),
        DomainErrorCode.LIMIT_EXCEEDED,
        "Too many applications. Try again shortly.");
    var row =
        new ShiftRequest(shift, data.users().getReferenceById(actor.id()), approval, Questions.capture(shift, answers));
    if (automatic) {
      consent(row, guestEmail);
    }
    requests.persist(row);
    var receipt = new MutationReceiptEntity(key, event.getId());
    receipt.setFingerprint(fingerprint);
    receipt.setResultId(row.getId());
    data.receipts().persist(receipt);
    return row.getId();
  }

  @Transactional
  public boolean update(Actor actor, UUID id, Action action, boolean contacted, String guestEmail) {
    access.write(actor);
    var original = requests.findById(id).orElseThrow(StaffingService::unavailable);
    var initial = original.getShift().getJob().getEvent();
    boolean personal = action == Action.WITHDRAW || action == Action.OPT_IN || action == Action.OPT_OUT;
    if (!personal) {
      access.requireEvent(actor, initial.getId(), initial.getOrganizationId());
    } else if (!actor.id().equals(original.getUser().getId())) {
      Access.denied();
    }
    var shift = lock(original.getShift().getId());
    var event = shift.getJob().getEvent();
    var row = requests.lockById(id).orElseThrow(StaffingService::unavailable);
    UUID user = row.getUser().getId();
    if (personal) {
      if (!actor.id().equals(user)
          || (actor.organizationId() != null && !actor.organizationId().equals(event.getOrganizationId()))) {
        Access.denied();
      }
    } else {
      access.requireEvent(actor, event.getId(), event.getOrganizationId());
    }
    require(row.getStatus().active(), DomainErrorCode.CONFLICT, "Request already resolved.");
    if (action == Action.WITHDRAW) {
      row.withdraw();
      return true;
    }
    if (action == Action.OPT_OUT) {
      row.setRecipient(null);
      return true;
    }
    require(open(shift), DomainErrorCode.CLOSED, "Signup is closed.");
    if (!personal) {
      push.notifyUser(event.getId(), user);
    }
    if (action == Action.DECLINE || action == Action.APPROVE) {
      checkReview(shift);
      require(
          row.getStatus() == QueueStatus.PENDING, DomainErrorCode.CONFLICT, "Only pending requests can be reviewed.");
      if (action == Action.DECLINE) {
        row.decide(actor.id(), false);
        return true;
      }
    }
    var person = participant(user);
    require(eligible(user, event), DomainErrorCode.FORBIDDEN, "Participant no longer has event access.");
    if (action == Action.OPT_IN) {
      consent(row, guestEmail);
      return true;
    }
    if (action == Action.PROMOTE) {
      require(
          waitlists && row.getStatus() == QueueStatus.WAITLISTED && contacted,
          DomainErrorCode.CONFLICT,
          "Contact the volunteer and confirm agreement first.");
    } else {
      row.decide(actor.id(), true);
      if (!room(shift) && waiting(shift)) {
        return true;
      }
    }
    row.confirm(register(shift, person, row.getAnswers(), true).getId(), actor.id());
    return true;
  }

  void fill(ShiftEntity shift) {
    if (!waiting(shift) || mail.isEmpty() || !open(shift) || !timely(shift)) {
      return;
    }
    for (var row :
        requests.findByShiftIdAndStatusAndRecipientIsNotNullOrderByAppliedAtAscIdAsc(
            shift.getId(), QueueStatus.WAITLISTED)) {
      if (!room(shift) || !timely(shift)) {
        break;
      }

      var person = participant(row.getUser().getId());
      if (!eligible(person.getUserId(), shift.getJob().getEvent())
          || conflict(shift, person.getId())
          || !rsvps.canRegister(shift.getJob().getEvent(), person.getUserId())
          || recipient(row) == null
          || !timely(shift)) {
        continue;
      }
      row.confirm(register(shift, person, row.getAnswers(), true).getId(), null);
      emails.persist(new PromotionEmail(row.getId()));
      push.notifyUser(shift.getJob().getEventId(), person.getUserId());
    }
  }

  Map<UUID, Info> guidance(Actor actor, UUID event, List<ShiftEntity> shifts) {
    Map<UUID, Info> result = new HashMap<>();
    var parent = shifts.getFirst().getJob().getEvent();
    if (!access.participate(actor, event, parent.getOrganizationId())
        && !access.manageEvent(actor, event, parent.getOrganizationId())) {
      return result;
    }
    boolean available = verified(actor.id());
    for (var shift : shifts) {
      if (review(shift) || waiting(shift)) {
        result.put(
            shift.getId(),
            new Info(
                review(shift),
                approvals,
                waiting(shift),
                0,
                0,
                null,
                null,
                false,
                available && timely(shift) && waiting(shift),
                cutoff));
      }
    }
    for (var row : requests.findByShiftJobEventIdAndStatusInOrderByAppliedAtAscIdAsc(event, ACTIVE)) {
      var shift = row.getShift();
      var info =
          result.getOrDefault(shift.getId(), new Info(false, approvals, false, 0, 0, null, null, false, false, cutoff));
      boolean mine = row.getUser().getId().equals(actor.id());
      boolean pending = row.getStatus() == QueueStatus.PENDING;
      result.put(
          shift.getId(),
          new Info(
              info.approvalRequired(),
              info.applicationsEnabled(),
              info.waitlistEnabled(),
              info.pending() + (pending ? 1 : 0),
              info.waiting() + (pending ? 0 : 1),
              mine ? row.getId() : info.mine(),
              mine ? row.getStatus() : info.status(),
              mine ? row.getRecipient() != null : info.automatic(),
              info.autoAvailable(),
              cutoff));
    }
    return result;
  }

  @Transactional(readOnly = true)
  public List<Entry> list(Actor actor, UUID shiftId, int page) {
    require(page >= 0 && page < 10000, DomainErrorCode.INVALID_INPUT, "Invalid page.");
    var limit = PageRequest.of(page, 25);
    if (shiftId != null) {
      require(approvals || waitlists, DomainErrorCode.FEATURE_DISABLED, "Shift review is disabled.");
      var event = data.shifts().findById(shiftId).orElseThrow(StaffingService::unavailable).getJob().getEvent();
      access.requireEvent(actor, event.getId(), event.getOrganizationId());
      return requests.findByShiftIdOrderByAppliedAtDescIdDesc(shiftId, limit).stream()
          .map(row -> entry(row, true))
          .toList();
    }
    return requests
        .findByUserIdAndStatusInOrderByAppliedAtDescIdDesc(
            actor.id(), List.of(QueueStatus.PENDING, QueueStatus.WAITLISTED, QueueStatus.DECLINED), limit)
        .stream()
        .filter(row -> {
          var event = row.getShift().getJob().getEvent();
          return event.isPublished() && access.participate(actor, event.getId(), event.getOrganizationId());
        })
        .map(row -> entry(row, false))
        .toList();
  }

  private Entry entry(ShiftRequest row, boolean manager) {
    var shift = row.getShift();
    var event = shift.getJob().getEvent();
    var user = row.getUser();
    Integer position = null;
    if (row.getStatus() == QueueStatus.WAITLISTED) {
      position =
          1
              + Math.toIntExact(
                  requests.countByShiftIdAndStatusAndAppliedAtBefore(
                          shift.getId(), QueueStatus.WAITLISTED, row.getAppliedAt())
                      + requests.countByShiftIdAndStatusAndAppliedAtAndIdLessThan(
                          shift.getId(), QueueStatus.WAITLISTED, row.getAppliedAt(), row.getId()));
    }
    boolean overlap =
        row.getStatus().active()
            && conflict(shift, data.participants().findByUserId(user.getId()).orElseThrow().getId());
    boolean failed =
        manager
            && row.getStatus() == QueueStatus.CONFIRMED
            && emails.findById(row.getId()).map(PromotionEmail::isFailed).orElse(false);
    return new Entry(
        row.getId(),
        row.getStatus(),
        user.getDisplayName(),
        shift.getJob().getName(),
        event.getTitle(),
        shift.getStartsAt().toString(),
        event.getTimezone(),
        position,
        row.getRecipient() != null,
        !manager && waiting(shift) && timely(shift) && verified(user.getId()),
        cutoff,
        overlap,
        Questions.answers(row.visibleAnswers(Instant.now())),
        failed);
  }
}
