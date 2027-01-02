package org.rallyboro.staffing;

import static org.rallyboro.staffing.DomainException.require;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.rallyboro.billing.BillingService;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.domain.QueueStatus;
import org.rallyboro.domain.RegistrationStatus;
import org.rallyboro.persistence.CancellationNotice;
import org.rallyboro.persistence.CancellationNoticeRepository;
import org.rallyboro.persistence.CommitmentEntity;
import org.rallyboro.persistence.EventEntity;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.RegistrationEntity;
import org.rallyboro.persistence.ShiftEntity;
import org.rallyboro.persistence.ShiftRequest;
import org.rallyboro.persistence.ShiftRequestRepository;
import org.rallyboro.persistence.SupplyEntity;
import org.rallyboro.push.PushQueue;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.security.SecurityConfig;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Cancellations {
  public record Selection(List<UUID> eventIds, UUID shiftId) {}

  public record DateOption(UUID id, String title, String date, int registrations, int supplies) {}

  public record Impact(
      int shifts,
      int registrations,
      int pending,
      int waiting,
      int supplies,
      int participants,
      int emails,
      int credits,
      String version) {}

  private record Change(
      EventEntity event,
      List<ShiftEntity> shifts,
      List<RegistrationEntity> registrations,
      List<ShiftRequest> requests,
      List<CommitmentEntity> supplies,
      boolean restore) {}

  private record Plan(List<Change> changes, Map<UUID, List<String>> messages, Set<UUID> reachable, Impact impact) {}

  private final Rsvps rsvps;
  private final PersistenceRepositories data;
  private final Access access;
  private final BillingService billing;
  private final ShiftRequestRepository requests;
  private final CancellationInbox inbox;
  private final CancellationNoticeRepository notices;
  private static final List<QueueStatus> ACTIVE = List.of(QueueStatus.PENDING, QueueStatus.WAITLISTED);

  private final PushQueue push;

  public Cancellations(
      Rsvps rsvps,
      PushQueue push,
      PersistenceRepositories data,
      Access access,
      BillingService billing,
      ShiftRequestRepository requests,
      CancellationInbox inbox,
      CancellationNoticeRepository notices) {
    this.rsvps = rsvps;
    this.push = push;
    this.data = data;
    this.access = access;
    this.billing = billing;
    this.requests = requests;
    this.inbox = inbox;
    this.notices = notices;
  }

  static boolean eligible(EventEntity event, Instant now) {
    return event.isPublished() && !event.isCancelled() && event.getEndsAt().isAfter(now);
  }

  private EventEntity managed(Actor actor, UUID id) {
    var event = data.events().findById(id).orElseThrow(StaffingService::unavailable);
    access.requireEvent(actor, id, event.getOrganizationId());
    return event;
  }

  private List<CommitmentEntity> supplies(UUID event) {
    var ids = data.supplies().findByEventIdOrderByName(event).stream().map(SupplyEntity::getId).toList();
    return ids.isEmpty() ? List.of() : data.commitments().findByRequestIdInAndCancelledFalse(ids);
  }

  private List<RegistrationEntity> registrations(UUID event) {
    return data.registrations().findByShiftJobEventIdAndStatus(event, RegistrationStatus.CONFIRMED, Pageable.unpaged());
  }

  @Transactional(readOnly = true)
  public List<DateOption> dates(Actor actor, UUID id) {
    access.write(actor);
    var source = managed(actor, id);
    Instant now = Instant.now();
    return data.events().findBySeriesIdOrderByEventDate(source.getSeriesId()).stream()
        .filter(event -> eligible(event, now) && access.manageEvent(actor, event.getId(), event.getOrganizationId()))
        .map(event ->
            new DateOption(
                event.getId(),
                event.getTitle(),
                event.getEventDate().toString(),
                Math.toIntExact(
                    registrations(event.getId()).stream().filter(r -> r.getBookedEnd().isAfter(now)).count()),
                supplies(event.getId()).size()))
        .toList();
  }

  @Transactional(readOnly = true)
  public Impact preview(Actor actor, Selection selection) {
    return plan(actor, selection, false).impact();
  }

  private Plan plan(Actor actor, Selection input, boolean lock) {
    access.write(actor);
    var ids = input.eventIds();
    require(
        !ids.isEmpty()
            && ids.size() <= 366
            && new HashSet<>(ids).size() == ids.size()
            && (input.shiftId() == null || ids.size() == 1),
        DomainErrorCode.INVALID_INPUT,
        "Choose distinct dates or one shift.");
    var source = managed(actor, ids.getFirst());
    var org = source.getOrganizationId();
    UUID series = source.getSeriesId();
    if (lock) {
      data.organizations().lockById(org).orElseThrow(StaffingService::unavailable);
    }
    List<EventEntity> events = new ArrayList<>();
    for (UUID id : ids.stream().sorted().toList()) {
      var event = managed(actor, id);
      require(
          series.equals(event.getSeriesId()) && org.equals(event.getOrganizationId()),
          DomainErrorCode.INVALID_INPUT,
          "Select dates from one series.");
      if (lock) {
        event = data.events().lockById(id).orElseThrow(StaffingService::unavailable);
        access.requireEvent(actor, id, org);
      }
      events.add(event);
    }
    return calculate(events, input.shiftId());
  }

  private Plan calculate(List<EventEntity> events, UUID shiftId) {
    Instant now = Instant.now();
    events.sort(Comparator.comparing(EventEntity::getEventDate));
    var changes = new ArrayList<Change>();
    var messages = new HashMap<UUID, List<String>>();
    var committed = new HashSet<UUID>();
    var fingerprint = new TreeSet<String>();
    int slots = 0, bookings = 0, pending = 0, waiting = 0, items = 0, credits = 0;
    for (var event : events) {
      require(eligible(event, now), DomainErrorCode.CLOSED, "Only published, unfinished events can be cancelled.");
      var change = change(event, shiftId, now);
      changes.add(change);
      fingerprint.add("event" + event.getId() + ":" + event.getRevision() + ":" + change.restore());
      String description = event.getTitle() + " · " + event.getEventDate();
      if (shiftId != null) {
        var shift = change.shifts().getFirst();
        var start = shift.getStartsAt().atZone(ZoneId.of(event.getTimezone()));
        description =
            "Shift cancelled · "
                + event.getTitle()
                + " · "
                + shift.getJob().getName()
                + " · "
                + DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm VV").format(start);
      } else {
        description = "Event cancelled · " + description;
      }
      var affected = new HashSet<UUID>();
      for (var shift : change.shifts()) {
        fingerprint.add("shift" + shift.getId() + ":" + shift.getRevision());
      }
      for (var row : change.registrations()) {
        affected.add(row.getParticipant().getUserId());
        fingerprint.add("booking" + row.getId());
      }
      for (var item : change.supplies()) {
        affected.add(item.getUserId());
        fingerprint.add("item" + item.getId() + ":" + item.getQuantity());
      }
      if (shiftId == null) {
        for (var row : rsvps.participants(event)) {
          affected.add(row.getUserId());
          fingerprint.add("rsvp" + row.getVersion());
        }
      }
      committed.addAll(affected);
      for (UUID person : affected) {
        messages.computeIfAbsent(person, key -> new ArrayList<>()).add(description);
      }
      for (var row : change.requests()) {
        fingerprint.add(row.getStatus().name() + row.getId());
        if (row.getStatus() == QueueStatus.PENDING) {
          pending++;
        } else {
          waiting++;
        }
        UUID person = row.getUser().getId();
        if (affected.add(person)) {
          messages.computeIfAbsent(person, key -> new ArrayList<>()).add(description + " · Request closed");
        }
      }
      slots += change.shifts().size();
      bookings += change.registrations().size();
      items += change.supplies().size();
      if (change.restore()) {
        credits++;
      }
    }
    var reachable = new HashSet<UUID>();
    for (var user : data.users().findAllById(committed)) {
      if (inbox.address(user) != null) {
        reachable.add(user.getId());
        fingerprint.add("email" + user.getId());
      }
    }
    fingerprint.add("target" + shiftId);
    var impact =
        new Impact(
            slots,
            bookings,
            pending,
            waiting,
            items,
            committed.size(),
            reachable.size(),
            credits,
            SecurityConfig.digest(String.join("|", fingerprint)));
    return new Plan(changes, messages, reachable, impact);
  }

  private Change change(EventEntity event, UUID shiftId, Instant now) {
    var shifts =
        data.shifts().findByJobEventIdAndRemovedFalseOrderByStartsAtAscIdAsc(event.getId()).stream()
            .filter(
                s -> !s.isCancelled() && s.getEndsAt().isAfter(now) && (shiftId == null || shiftId.equals(s.getId())))
            .toList();
    require(shiftId == null || !shifts.isEmpty(), DomainErrorCode.CLOSED, "This shift cannot be cancelled.");
    var selected = new HashSet<>(shifts.stream().map(ShiftEntity::getId).toList());
    var bookings = registrations(event.getId()).stream().filter(r -> selected.contains(r.getShiftId())).toList();
    var applications =
        requests.findByShiftJobEventIdAndStatusInOrderByAppliedAtAscIdAsc(event.getId(), ACTIVE).stream()
            .filter(r -> shiftId == null || selected.contains(r.getShift().getId()))
            .toList();
    return new Change(
        event,
        shifts,
        bookings,
        applications,
        shiftId == null ? supplies(event.getId()) : List.of(),
        shiftId == null && BillingService.restorable(event, now));
  }

  @Transactional
  public Impact cancel(Actor actor, Selection selection, String version, String explanation) {
    String reason = explanation == null || explanation.isBlank() ? null : explanation.strip();
    require(reason == null || reason.length() <= 500, DomainErrorCode.INVALID_INPUT, "Use at most 500 characters.");
    var plan = plan(actor, selection, true);
    require(
        plan.impact().version().equals(version),
        DomainErrorCode.CONFLICT,
        "The schedule or cancellation impact changed. Review it again.");
    return apply(actor, plan, selection.shiftId(), reason);
  }

  // Account deletion already holds the workspace and event locks, even when hosting is disabled.
  void retirePersonalEvents(Actor actor) {
    data.organizations()
        .findByPersonalOwnerId(actor.id())
        .ifPresent(workspace -> {
          workspace.setName("Former host");
          var active = new ArrayList<EventEntity>();
          Instant now = Instant.now();
          for (var event : data.events().findByOrganizationId(workspace.getId())) {
            data.managers().deleteByIdEventId(event.getId());
            if (eligible(event, now)) {
              active.add(event);
            }
          }
          if (!active.isEmpty()) {
            apply(actor, calculate(active, null), null, "Host account deleted.");
          }
        });
  }

  private Impact apply(Actor actor, Plan plan, UUID shiftId, String reason) {
    var org = data.organizations().getReferenceById(plan.changes().getFirst().event().getOrganizationId());
    Instant now = Instant.now();
    for (var change : plan.changes()) {
      var event = change.event();
      require(eligible(event, now), DomainErrorCode.CLOSED, "This event has ended.");
      if (change.restore()) {
        billing.restore(actor, org, event, now);
      }
      if (shiftId == null) {
        event.cancel(actor.id(), now, reason);
      }
      for (var shift : change.shifts()) {
        require(
            shift.getEndsAt().isAfter(now), DomainErrorCode.CONFLICT, "A shift ended. Review the cancellation again.");
        shift.cancel(actor.id(), now, reason);
      }
      change.requests().forEach(row -> row.cancel(now));
      change.supplies().forEach(CommitmentEntity::cancel);
      // Never use ordinary withdrawal here. No vacancy exists for automatic promotion.
      for (var registration : change.registrations()) {
        registration.cancelSchedule(now);
      }
      for (var person :
          change.registrations().stream().map(RegistrationEntity::getParticipantId).distinct().sorted().toList()) {
        if (!data.registrations()
            .existsByParticipantIdAndShiftJobEventIdAndStatus(person, event.getId(), RegistrationStatus.CONFIRMED)) {
          data.participants().lockById(person).orElseThrow().getEventConsent().remove(event.getId());
        }
      }
    }
    UUID operation = UUID.randomUUID();
    Map<UUID, UUID> affected = new HashMap<>();
    for (var change : plan.changes()) {
      UUID eventId = change.event().getId();
      change.registrations().forEach(row -> affected.put(row.getParticipant().getUserId(), eventId));
      change.supplies().forEach(row -> affected.put(row.getUserId(), eventId));
      if (shiftId == null) {
        rsvps.participants(change.event()).forEach(row -> affected.put(row.getUserId(), eventId));
      }
    }
    push.enqueue(operation, affected);
    plan.messages()
        .forEach((user, lines) ->
            notices.persist(
                new CancellationNotice(
                    operation,
                    user,
                    org.getId(),
                    now,
                    String.join("\n", lines),
                    reason,
                    plan.reachable().contains(user))));
    return plan.impact();
  }
}
