package org.rallyboro.staffing;

import static org.rallyboro.staffing.DomainException.require;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.persistence.EventEntity;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.RegistrationEntity;
import org.rallyboro.persistence.SupplyEntity;
import org.rallyboro.persistence.UserEntity;
import org.rallyboro.push.PushQueue;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Reconfirmations {
  public record Pending(
      UUID id, UUID eventId, String title, String participant, String commitment, String interval, boolean conflict) {}

  private final PersistenceRepositories data;
  private final Access access;
  private final ShiftQueue queue;
  private final StaffingService staffing;

  private final PushQueue push;

  public Reconfirmations(
      PushQueue push, PersistenceRepositories data, Access access, ShiftQueue queue, StaffingService staffing) {
    this.push = push;
    this.data = data;
    this.access = access;
    this.queue = queue;
    this.staffing = staffing;
  }

  private EventEntity event(UUID id) {
    return data.events().findById(id).orElseThrow(StaffingService::unavailable);
  }

  private boolean visible(Actor actor, EventEntity event, boolean manager) {
    return manager || access.participate(actor, event.getId(), event.getOrganizationId());
  }

  @Transactional(readOnly = true)
  public List<Pending> pending(Actor actor, UUID managedEvent) {
    Access.requireSession(actor);
    boolean manager = managedEvent != null;
    if (manager) {
      access.requireEvent(actor, managedEvent, event(managedEvent).getOrganizationId());
    }
    var result = new ArrayList<Pending>();
    var bookings =
        manager
            ? data.registrations().findByShiftJobEventIdAndResponseIdIsNotNull(managedEvent)
            : data.registrations().findByParticipantUserIdAndResponseIdIsNotNull(actor.id());
    for (var row : bookings) {
      var event = row.getShift().getJob().getEvent();
      if (row.getResponseId() == null || !visible(actor, event, manager)) {
        continue;
      }
      var person = row.getParticipant();
      result.add(
          new Pending(
              row.getResponseId(),
              event.getId(),
              event.getTitle(),
              manager
                  ? person.getUser().getDisplayName() + " · " + Access.reference(event.getId(), person.getUserId())
                  : null,
              row.getBookedJob(),
              ScheduleChanges.range(row.getBookedStart(), row.getBookedEnd(), row.getBookedZone()),
              queue.conflict(row.getShift(), person.getId())));
    }
    var supplies =
        manager
            ? data.commitments()
                .findByRequestIdInAndResponseIdIsNotNull(
                    data.supplies().findByEventIdOrderByName(managedEvent).stream().map(SupplyEntity::getId).toList())
            : data.commitments().findByUserIdAndResponseIdIsNotNull(actor.id());
    var items =
        data.supplies().findAllById(supplies.stream().map(c -> c.getRequestId()).toList()).stream()
            .collect(Collectors.toMap(SupplyEntity::getId, Function.identity()));
    var names =
        data.users().findAllById(supplies.stream().map(c -> c.getUserId()).distinct().toList()).stream()
            .collect(Collectors.toMap(UserEntity::getId, UserEntity::getDisplayName));
    for (var row : supplies) {
      if (row.getResponseId() == null) {
        continue;
      }
      var item = items.get(row.getRequestId());
      var event = event(item.getEventId());
      if (visible(actor, event, manager)) {
        result.add(
            new Pending(
                row.getResponseId(),
                event.getId(),
                event.getTitle(),
                manager ? names.get(row.getUserId()) + " · " + Access.reference(event.getId(), row.getUserId()) : null,
                row.getQuantity() + " × " + item.getName(),
                ScheduleChanges.range(event.getStartsAt(), event.getEndsAt(), event.getTimezone()),
                false));
      }
    }
    result.sort(Comparator.comparing(Pending::interval).thenComparing(Pending::commitment).thenComparing(Pending::id));
    return result;
  }

  private void authorize(Actor actor, EventEntity event, UUID owner, boolean confirm, boolean agreed) {
    if (!owner.equals(actor.id())) {
      access.requireEvent(actor, event.getId(), event.getOrganizationId());
      require(!confirm || agreed, DomainErrorCode.CONFLICT, "Contact the volunteer and confirm their agreement first.");
    }
    if (confirm
        && !access.participate(
            new Actor(owner, event.getOrganizationId(), false, true), event.getId(), event.getOrganizationId())) {
      Access.denied();
    }
  }

  @Transactional
  public boolean respond(Actor actor, UUID eventId, List<UUID> ids, boolean confirm, boolean agreed) {
    Access.requireSession(actor);
    access.write(actor);
    require(
        !ids.isEmpty() && new HashSet<>(ids).size() == ids.size() && (confirm || ids.size() == 1),
        DomainErrorCode.INVALID_INPUT,
        "Select commitments to confirm or one to decline.");
    var event = data.events().lockById(eventId).orElseThrow(StaffingService::unavailable);
    var bookings = new ArrayList<>(data.registrations().findByResponseIdIn(ids));
    var supplies = data.commitments().findByResponseIdIn(ids);
    require(
        bookings.size() + supplies.size() == ids.size() && !event.isCancelled(),
        DomainErrorCode.CONFLICT,
        "The schedule or response changed. Refresh and review it again.");
    bookings.sort(Comparator.comparing(RegistrationEntity::getParticipantId));
    for (var booking : bookings) {
      if (!eventId.equals(booking.getShift().getJob().getEventId())) {
        Access.denied();
      }
      boolean manager = !actor.id().equals(booking.getParticipant().getUserId());
      authorize(actor, event, booking.getParticipant().getUserId(), confirm, agreed);
      if (!confirm) {
        staffing.cancel(actor, booking.getId(), manager);
      } else {
        data.participants().lockById(booking.getParticipantId()).orElseThrow(StaffingService::unavailable);
        require(
            !queue.conflict(booking.getShift(), booking.getParticipantId()),
            DomainErrorCode.OVERLAP,
            "This shift conflicts with another confirmed commitment.");
        booking.reconfirm();
        booking.setUpdatedAt(Instant.now());
      }
    }
    for (var supply : supplies) {
      var item = data.supplies().findById(supply.getRequestId()).orElseThrow(StaffingService::unavailable);
      if (!eventId.equals(item.getEventId())) {
        Access.denied();
      }
      authorize(actor, event, supply.getUserId(), confirm, agreed);
      if (confirm) {
        supply.reconfirm();
      } else {
        if (!actor.id().equals(supply.getUserId())) {
          push.notifyUser(eventId, supply.getUserId());
        }
        data.commitments().delete(supply);
      }
    }
    return true;
  }
}
