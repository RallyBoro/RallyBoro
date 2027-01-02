package org.rallyboro.staffing;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.rallyboro.domain.QueueStatus;
import org.rallyboro.domain.RegistrationStatus;
import org.rallyboro.persistence.CancellationNotice;
import org.rallyboro.persistence.CancellationNoticeRepository;
import org.rallyboro.persistence.EventEntity;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.ShiftEntity;
import org.rallyboro.persistence.ShiftRequestRepository;
import org.rallyboro.persistence.SupplyEntity;
import org.rallyboro.push.PushQueue;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Called while the editor holds the occurrence lock. One private notice per affected person per save. */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class ScheduleChanges {
  private static final DateTimeFormatter LOCAL = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm");
  private final Rsvps rsvps;
  private final PersistenceRepositories data;
  private final ShiftRequestRepository requests;
  private final ShiftQueue queue;
  private final CancellationInbox inbox;
  private final CancellationNoticeRepository notices;

  private final PushQueue push;

  public ScheduleChanges(
      Rsvps rsvps,
      PushQueue push,
      PersistenceRepositories data,
      ShiftRequestRepository requests,
      ShiftQueue queue,
      CancellationInbox inbox,
      CancellationNoticeRepository notices) {
    this.rsvps = rsvps;
    this.push = push;
    this.data = data;
    this.requests = requests;
    this.queue = queue;
    this.inbox = inbox;
    this.notices = notices;
  }

  static String range(Instant start, Instant end, String zone) {
    var format = LOCAL.withZone(ZoneId.of(zone));
    return format.format(start) + " – " + format.format(end) + " " + zone;
  }

  public void event(EventEntity event, boolean shiftsMoved, boolean intervalChanged, boolean locationChanged) {
    apply(event, null, shiftsMoved, intervalChanged, locationChanged);
  }

  public void shift(EventEntity event, ShiftEntity shift) {
    apply(event, shift.getId(), true, false, false);
  }

  private void apply(
      EventEntity event, UUID shiftId, boolean shiftsMoved, boolean intervalChanged, boolean locationChanged) {
    var now = Instant.now();
    if (!event.getEndsAt().isAfter(now)) {
      return;
    }
    Map<UUID, List<String>> messages = new HashMap<>();
    if (shiftsMoved || locationChanged) {
      var rows =
          data
              .registrations()
              .findByShiftJobEventIdAndStatus(event.getId(), RegistrationStatus.CONFIRMED, Pageable.unpaged())
              .stream()
              .filter(row ->
                  (shiftId == null || shiftId.equals(row.getShiftId())) && row.getShift().getEndsAt().isAfter(now))
              .toList();
      if (shiftsMoved) {
        // Mark the entire group before checking conflicts so none conflict with their own old bookings.
        for (var row : rows) {
          row.captureSchedule(row.getShift(), event.getTimezone());
          row.requestResponse();
          row.setUpdatedAt(now);
        }
      }
      for (var row : rows) {
        var lines = messages.computeIfAbsent(row.getParticipant().getUserId(), key -> new ArrayList<>());
        if (shiftsMoved) {
          String details =
              "Please reconfirm "
                  + row.getBookedJob()
                  + " · "
                  + range(row.getBookedStart(), row.getBookedEnd(), event.getTimezone());
          if (queue.conflict(row.getShift(), row.getParticipantId())) {
            details +=
                ". This time conflicts with another confirmed commitment. Resolve the conflict before reconfirming.";
          }
          lines.add(details);
        }
      }
    }
    if (intervalChanged || locationChanged) {
      for (var row : rsvps.participants(event)) {
        var lines = messages.computeIfAbsent(row.getUserId(), key -> new ArrayList<>());
        if (intervalChanged) {
          row.reconfirm();
          lines.add("Please reconfirm your RSVP.");
        }
      }
      var items =
          data.supplies().findByEventIdOrderByName(event.getId()).stream()
              .collect(Collectors.toMap(SupplyEntity::getId, Function.identity()));
      if (!items.isEmpty()) {
        for (var item : data.commitments().findByRequestIdInAndCancelledFalse(List.copyOf(items.keySet()))) {
          var lines = messages.computeIfAbsent(item.getUserId(), key -> new ArrayList<>());
          if (intervalChanged) {
            item.requestResponse();
            lines.add("Please reconfirm " + item.getQuantity() + " × " + items.get(item.getRequestId()).getName());
          }
        }
      }
    }
    var committed = Set.copyOf(messages.keySet());
    if (shiftsMoved) {
      var active = List.of(QueueStatus.PENDING, QueueStatus.WAITLISTED);
      for (var request : requests.findByShiftJobEventIdAndStatusInOrderByAppliedAtAscIdAsc(event.getId(), active)) {
        var shift = request.getShift();
        if (shiftId == null || shiftId.equals(shift.getId())) {
          request.cancel(now);
          messages
              .computeIfAbsent(request.getUser().getId(), key -> new ArrayList<>())
              .add(
                  "Request closed for "
                      + shift.getJob().getName()
                      + " · "
                      + range(shift.getStartsAt(), shift.getEndsAt(), event.getTimezone())
                      + ". Apply again if available.");
        }
      }
    }
    send(event, now, UUID.randomUUID(), messages, committed, locationChanged);
  }

  void send(
      EventEntity event,
      Instant now,
      UUID operation,
      Map<UUID, List<String>> messages,
      Set<UUID> committed,
      boolean locationChanged) {
    push.notifyGroup(operation, event.getId(), committed);
    String summary =
        event.getTitle() + " · " + range(event.getStartsAt(), event.getEndsAt(), event.getTimezone()) + "\n";
    if (locationChanged) {
      summary += "New location · " + (event.getLocation().isBlank() ? "To be announced" : event.getLocation()) + ".\n";
    }
    for (var user : data.users().findAllById(messages.keySet())) {
      String details = summary + String.join("\n", messages.get(user.getId()));
      notices.persist(
          CancellationNotice.change(
              operation,
              user.getId(),
              event.getOrganizationId(),
              now,
              details,
              committed.contains(user.getId()) && inbox.address(user) != null));
    }
  }
}
