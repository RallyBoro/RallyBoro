package org.rallyboro.staffing;

import static org.rallyboro.staffing.DomainException.require;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.domain.RegistrationStatus;
import org.rallyboro.persistence.CommitmentEntity;
import org.rallyboro.persistence.EventEntity;
import org.rallyboro.persistence.ParticipantEntity;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.RegistrationEntity;
import org.rallyboro.persistence.ShiftEntity;
import org.rallyboro.persistence.StaffingAdjustment;
import org.rallyboro.persistence.StaffingAdjustmentRepository;
import org.rallyboro.persistence.SupplyEntity;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.security.SecurityConfig;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class StaffingAdjustments {
  public record Target(UUID eventId, UUID shiftId, UUID supplyId) {}

  public record Place(UUID id, String name, String reference, int quantity, boolean awaiting) {}

  public record Destination(UUID id, String label, int remaining) {}

  public record Roster(
      String version, String label, int capacity, List<Place> places, List<Destination> destinations) {}

  public record Change(UUID id, int retain, UUID destination, UUID replacement) {
    boolean assigned() {
      return destination != null || replacement != null;
    }
  }

  public record Plan(Target target, String version, int capacity, List<Change> changes, boolean agreed) {}

  private record Snapshot(
      EventEntity event,
      ShiftEntity shift,
      SupplyEntity supply,
      List<RegistrationEntity> registrations,
      List<CommitmentEntity> commitments,
      Map<UUID, ShiftEntity> destinations,
      Roster roster) {}

  private final PersistenceRepositories data;
  private final Access access;
  private final ShiftQueue queue;
  private final ScheduleChanges notices;
  private final StaffingAdjustmentRepository history;

  public StaffingAdjustments(
      PersistenceRepositories data,
      Access access,
      ShiftQueue queue,
      ScheduleChanges notices,
      StaffingAdjustmentRepository history) {
    this.data = data;
    this.access = access;
    this.queue = queue;
    this.notices = notices;
    this.history = history;
  }

  private static void check(boolean valid, String message) {
    require(valid, DomainErrorCode.INVALID_INPUT, message);
  }

  private static String label(ShiftEntity shift) {
    return shift.getJob().getName()
        + " · "
        + ScheduleChanges.range(shift.getStartsAt(), shift.getEndsAt(), shift.getJob().getEvent().getTimezone());
  }

  public Roster roster(Actor actor, Target target) {
    return snapshot(actor, target, false).roster();
  }

  private Snapshot snapshot(Actor actor, Target target, boolean lock) {
    check((target.shiftId() == null) != (target.supplyId() == null), "Choose one shift or supply request.");
    var event = data.events().findById(target.eventId()).orElseThrow(StaffingService::unavailable);
    access.requireEvent(actor, event.getId(), event.getOrganizationId());
    if (lock) {
      event = data.events().lockById(target.eventId()).orElseThrow(StaffingService::unavailable);
      access.requireEvent(actor, event.getId(), event.getOrganizationId());
    }
    var now = Instant.now();
    require(
        event.isPublished() && !event.isCancelled() && event.getEndsAt().isAfter(now),
        DomainErrorCode.CLOSED,
        "Event unavailable.");
    Set<String> version = new TreeSet<>();
    version.add(event.getId() + ":" + event.getRevision());
    if (target.supplyId() != null) {
      return supplies(event, target.supplyId(), version);
    }
    var shifts =
        data.shifts().findByJobEventIdAndRemovedFalseOrderByStartsAtAscIdAsc(event.getId()).stream()
            .filter(s -> !s.isCancelled() && !s.getJob().isRemoved() && s.getEndsAt().isAfter(now))
            .toList();
    var source =
        shifts.stream()
            .filter(s -> s.getId().equals(target.shiftId()))
            .findFirst()
            .orElseThrow(StaffingService::unavailable);
    version.add("source:" + source.getId());
    var rows =
        data.registrations()
            .findByShiftJobEventIdAndStatus(event.getId(), RegistrationStatus.CONFIRMED, Pageable.unpaged());
    Map<UUID, Long> counts =
        rows.stream().collect(Collectors.groupingBy(RegistrationEntity::getShiftId, Collectors.counting()));
    var held = rows.stream().filter(r -> r.getShiftId().equals(source.getId())).toList();
    List<Place> places = new ArrayList<>();
    for (var row : held) {
      var user = row.getParticipant().getUser();
      places.add(
          new Place(
              row.getId(),
              user.getDisplayName(),
              Access.reference(event.getId(), user.getId()),
              1,
              row.getResponseId() != null));
      version.add(row.getId() + ":" + row.getResponseId());
    }
    Map<UUID, ShiftEntity> destinations = new HashMap<>();
    List<Destination> choices = new ArrayList<>();
    for (var shift : shifts) {
      int remaining = shift.getCapacity() - counts.getOrDefault(shift.getId(), 0L).intValue();
      version.add(shift.getId() + ":" + shift.getRevision() + ":" + shift.getJob().getRevision() + ":" + remaining);
      if (event.isSignupOpen() && !shift.getId().equals(source.getId()) && remaining > 0) {
        destinations.put(shift.getId(), shift);
        choices.add(new Destination(shift.getId(), label(shift), remaining));
      }
    }
    return new Snapshot(
        event,
        source,
        null,
        held,
        List.of(),
        destinations,
        roster(version, label(source), source.getCapacity(), places, choices));
  }

  private Snapshot supplies(EventEntity event, UUID id, Set<String> version) {
    var item =
        data.supplies()
            .findById(id)
            .filter(i -> event.getId().equals(i.getEventId()))
            .orElseThrow(StaffingService::unavailable);
    var rows = data.commitments().findByRequestIdInAndCancelledFalse(List.of(id));
    var users =
        data.users().findAllById(rows.stream().map(CommitmentEntity::getUserId).toList()).stream()
            .collect(Collectors.toMap(u -> u.getId(), Function.identity()));
    version.add(id + ":" + item.getRevision());
    List<Place> places = new ArrayList<>();
    for (var row : rows) {
      var user = users.get(row.getUserId());
      places.add(
          new Place(
              row.getId(),
              user.getDisplayName(),
              Access.reference(event.getId(), user.getId()),
              row.getQuantity(),
              row.getResponseId() != null));
      version.add(row.getId() + ":" + row.getQuantity() + ":" + row.getResponseId());
    }
    return new Snapshot(
        event,
        null,
        item,
        List.of(),
        rows,
        Map.of(),
        roster(version, item.getName(), item.getQuantity(), places, List.of()));
  }

  private static Roster roster(
      Set<String> version, String label, int capacity, List<Place> places, List<Destination> destinations) {
    places.sort(Comparator.comparing(Place::name).thenComparing(Place::reference));
    return new Roster(SecurityConfig.digest(String.join("|", version)), label, capacity, places, destinations);
  }

  @Transactional
  public boolean apply(Actor actor, Plan plan) {
    access.write(actor);
    var snapshot = snapshot(actor, plan.target(), true);
    var roster = snapshot.roster();
    require(
        roster.version().equals(plan.version()),
        DomainErrorCode.CONFLICT,
        "Staffing changed. Reopen and review the current commitments.");
    check(
        plan.capacity() > 0 && plan.capacity() <= roster.capacity(),
        "Choose a positive capacity. Use cancellation to close a shift.");
    Map<UUID, Change> changes = new HashMap<>();
    for (var change : plan.changes()) {
      check(changes.put(change.id(), change) == null, "Select each commitment once.");
    }
    check(!changes.isEmpty(), "Choose at least one commitment.");
    int held = 0;
    for (var place : roster.places()) {
      var change = changes.get(place.id());
      if (change == null) {
        held += place.quantity();
        continue;
      }
      check(change.retain() >= 0 && change.retain() < place.quantity(), "Choose a smaller quantity.");
      if (snapshot.supply() != null) {
        check(
            change.destination() == null && change.replacement() == null,
            "Only quantity reductions are allowed for supplies.");
      } else if (change.replacement() != null) {
        check(
            change.destination() == null && plan.capacity() == roster.capacity(),
            "Replace a volunteer on the same shift.");
        held++;
      }
      held += change.retain();
    }
    check(
        roster.places().stream().filter(p -> changes.containsKey(p.id())).count() == changes.size(),
        "Unknown commitment.");
    if (plan.capacity() < roster.capacity()) {
      check(held == plan.capacity(), "Release exactly the places or items above the new capacity.");
    } else {
      check(
          snapshot.shift() != null && changes.size() == 1 && plan.changes().getFirst().assigned(),
          "Choose one replacement or destination.");
    }
    UUID operation = UUID.randomUUID();
    var now = Instant.now();
    Map<UUID, List<String>> messages = new HashMap<>();
    if (snapshot.supply() != null) {
      reduceSupplies(actor, snapshot, plan, changes, operation, now, messages);
    } else {
      adjustShift(actor, snapshot, plan, changes, operation, now, messages);
    }
    notices.send(snapshot.event(), now, operation, messages, messages.keySet(), false);
    return true;
  }

  private void reduceSupplies(
      Actor actor,
      Snapshot snapshot,
      Plan plan,
      Map<UUID, Change> changes,
      UUID operation,
      Instant now,
      Map<UUID, List<String>> messages) {
    var item = snapshot.supply();
    for (var row : snapshot.commitments()) {
      var change = changes.get(row.getId());
      if (change == null) {
        continue;
      }
      int retain = change.retain();
      history.persist(
          new StaffingAdjustment(
              operation,
              actor.id(),
              item.getEventId(),
              row.getUserId(),
              now,
              null,
              item.getId(),
              row.getId(),
              null,
              row.getQuantity(),
              retain,
              item.getQuantity(),
              plan.capacity()));
      messages.put(
          row.getUserId(),
          List.of(item.getName() + " · Your quantity changed from " + row.getQuantity() + " to " + retain + "."));
      if (retain == 0) {
        data.commitments().delete(row);
      } else {
        row.setQuantity(retain);
      }
    }
    item.revise(item.getName(), item.getDescription(), item.isDurable(), plan.capacity());
  }

  private void adjustShift(
      Actor actor,
      Snapshot snapshot,
      Plan plan,
      Map<UUID, Change> changes,
      UUID operation,
      Instant now,
      Map<UUID, List<String>> messages) {
    var event = snapshot.event();
    var source = snapshot.shift();
    var rows = snapshot.registrations().stream().filter(r -> changes.containsKey(r.getId())).toList();
    Set<UUID> users = new TreeSet<>();
    for (var row : rows) {
      var change = changes.get(row.getId());
      users.add(row.getParticipant().getUserId());
      if (change.assigned()) {
        check(plan.agreed(), "Confirm that every receiving volunteer agreed.");
        require(event.isSignupOpen(), DomainErrorCode.CLOSED, "Signup is closed.");
      }
      if (change.replacement() != null) {
        check(!change.replacement().equals(row.getParticipant().getUserId()), "Choose a different volunteer.");
        users.add(change.replacement());
      }
    }
    Map<UUID, ParticipantEntity> locked = new HashMap<>();
    for (var user : users) {
      var person = data.participants().findByUserId(user).orElseThrow(StaffingService::unavailable);
      locked.put(user, data.participants().lockById(person.getId()).orElseThrow(StaffingService::unavailable));
    }
    // Release before checking overlaps. Any failure rolls back every release, notice and queue decision.
    for (var row : rows) {
      row.cancelSchedule(now);
    }
    data.registrations().flush();
    for (var row : rows) {
      var change = changes.get(row.getId());
      UUID user = row.getParticipant().getUserId();
      messages.computeIfAbsent(user, key -> new ArrayList<>()).add("Released from " + label(source));
      UUID replacement = null;
      if (change.assigned()) {
        var destination = change.destination() == null ? source : snapshot.destinations().get(change.destination());
        check(destination != null, "Choose an available shift in this event.");
        UUID receiver = change.replacement() == null ? user : change.replacement();
        var person = locked.get(receiver);
        require(
            access.participate(new Actor(receiver, null, false, true), event.getId(), event.getOrganizationId()),
            DomainErrorCode.FORBIDDEN,
            "Participant no longer has event access.");
        check(
            data.registrations()
                .findByParticipantIdAndShiftIdAndStatus(
                    person.getId(), destination.getId(), RegistrationStatus.CONFIRMED)
                .isEmpty(),
            "Volunteer already holds this place.");
        replacement = queue.direct(destination, person, List.of(), actor.id(), plan.agreed()).getId();
        messages.computeIfAbsent(receiver, key -> new ArrayList<>()).add("Confirmed for " + label(destination));
      }
      history.persist(
          new StaffingAdjustment(
              operation,
              actor.id(),
              event.getId(),
              user,
              now,
              source.getId(),
              null,
              row.getId(),
              replacement,
              1,
              0,
              snapshot.roster().capacity(),
              plan.capacity()));
      if (!data.registrations()
          .existsByParticipantIdAndShiftJobEventIdAndStatus(
              row.getParticipantId(), event.getId(), RegistrationStatus.CONFIRMED)) {
        locked.get(user).getEventConsent().remove(event.getId());
      }
    }
    if (source.getCapacity() != plan.capacity()) {
      source.setCapacity(plan.capacity());
      source.advanceRevision();
    } else if (plan.changes().getFirst().destination() != null) {
      queue.fill(source);
    }
  }
}
