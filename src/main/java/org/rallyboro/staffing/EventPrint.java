package org.rallyboro.staffing;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.domain.RegistrationStatus;
import org.rallyboro.persistence.CommitmentEntity;
import org.rallyboro.persistence.JobEntity;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.RegistrationEntity;
import org.rallyboro.persistence.SupplyEntity;
import org.rallyboro.persistence.UserEntity;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EventPrint {
  public record Snapshot(
      String title,
      String location,
      String eventDate,
      String timezone,
      String generatedAt,
      List<Shift> shifts,
      List<Item> supplies,
      List<Rsvps.Person> rsvps) {}

  public record Shift(
      UUID id, UUID jobId, String job, String startsAt, String endsAt, int capacity, List<Person> volunteers) {}

  public record Person(String name, String reference, boolean guest, boolean awaiting) {}

  public record Item(UUID id, String name, boolean durable, int quantity, List<Contribution> contributions) {}

  public record Contribution(Person contributor, int quantity) {}

  private final Rsvps rsvps;
  private final PersistenceRepositories data;
  private final Access access;
  private final StaffingService staffing;

  public EventPrint(Rsvps rsvps, PersistenceRepositories data, Access access, StaffingService staffing) {
    this.rsvps = rsvps;
    this.data = data;
    this.access = access;
    this.staffing = staffing;
  }

  // Read all pages and both sheets at the same point in time, even during concurrent signups.
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Snapshot snapshot(Actor actor, UUID eventId) {
    var event = data.events().findById(eventId).orElseThrow(StaffingService::unavailable);
    access.requireEvent(actor, eventId, event.getOrganizationId());
    DomainException.require(!event.isCancelled(), DomainErrorCode.CLOSED, "This event was cancelled.");
    String generatedAt = Instant.now().toString();
    var registrations =
        data.registrations().findByShiftJobEventIdAndStatus(eventId, RegistrationStatus.CONFIRMED, Pageable.unpaged());
    var items = data.supplies().findByEventIdOrderByName(eventId);
    List<CommitmentEntity> commitments =
        items.isEmpty()
            ? List.of()
            : data.commitments().findByRequestIdInAndCancelledFalse(items.stream().map(SupplyEntity::getId).toList());
    var supplyNames =
        data.users().findAllById(commitments.stream().map(CommitmentEntity::getUserId).distinct().toList()).stream()
            .collect(Collectors.toMap(UserEntity::getId, UserEntity::getDisplayName));
    var users = new HashSet<>(supplyNames.keySet());
    registrations.forEach(r -> users.add(r.getParticipant().getUserId()));
    var guests = staffing.guestParticipants(List.copyOf(users));

    var byShift =
        registrations.stream()
            .collect(
                Collectors.groupingBy(
                    RegistrationEntity::getShiftId,
                    Collectors.mapping(
                        row -> {
                          var user = row.getParticipant().getUser();
                          return new Person(
                              user.getDisplayName(),
                              Access.reference(eventId, user.getId()),
                              guests.contains(user.getId()),
                              row.getResponseId() != null);
                        },
                        Collectors.toList())));
    var jobs =
        data.jobs().findByEventIdAndRemovedFalseOrderById(eventId).stream()
            .collect(Collectors.toMap(JobEntity::getId, JobEntity::getName));
    var shifts =
        data.shifts().findByJobEventIdAndRemovedFalseOrderByStartsAtAscIdAsc(eventId).stream()
            .filter(s -> !s.isCancelled() && jobs.containsKey(s.getJobId()))
            .map(s ->
                new Shift(
                    s.getId(),
                    s.getJobId(),
                    jobs.get(s.getJobId()),
                    s.getStartsAt().toString(),
                    s.getEndsAt().toString(),
                    s.getCapacity(),
                    byShift.getOrDefault(s.getId(), List.of())))
            .toList();
    var byRequest =
        commitments.stream()
            .collect(
                Collectors.groupingBy(
                    CommitmentEntity::getRequestId,
                    Collectors.mapping(
                        row -> {
                          var user = row.getUserId();
                          return new Contribution(
                              new Person(
                                  supplyNames.get(user),
                                  Access.reference(eventId, user),
                                  guests.contains(user),
                                  row.getResponseId() != null),
                              row.getQuantity());
                        },
                        Collectors.toList())));
    var supplies =
        items.stream()
            .map(item ->
                new Item(
                    item.getId(),
                    item.getName(),
                    item.isDurable(),
                    item.getQuantity(),
                    byRequest.getOrDefault(item.getId(), List.of())))
            .toList();
    return new Snapshot(
        event.getTitle(),
        event.getLocation(),
        event.getEventDate().toString(),
        event.getTimezone(),
        generatedAt,
        shifts,
        supplies,
        rsvps.roster(event, rsvps.participants(event)));
  }
}
