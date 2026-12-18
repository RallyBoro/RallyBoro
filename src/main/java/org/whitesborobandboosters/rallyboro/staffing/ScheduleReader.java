package org.whitesborobandboosters.rallyboro.staffing;

import static org.whitesborobandboosters.rallyboro.staffing.Models.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.whitesborobandboosters.rallyboro.persistence.EventEntity;
import org.whitesborobandboosters.rallyboro.persistence.JobEntity;
import org.whitesborobandboosters.rallyboro.persistence.PersistenceRepositories;
import org.whitesborobandboosters.rallyboro.persistence.RegistrationEntity;
import org.whitesborobandboosters.rallyboro.persistence.ShiftEntity;
import org.whitesborobandboosters.rallyboro.security.Access;
import org.whitesborobandboosters.rallyboro.security.Access.Actor;

/** Assemble authorized schedules inside the calling service's transaction. */
@Component
class ScheduleReader {
  private final PersistenceRepositories data;
  private final Access access;

  ScheduleReader(PersistenceRepositories data, Access access) {
    this.data = data;
    this.access = access;
  }

  EventData eventData(Actor actor, EventEntity event) {
    return new EventData(
        event.getId(),
        event.getOrganizationId(),
        data.organizations().findById(event.getOrganizationId()).orElseThrow().getName(),
        event.getTitle(),
        event.getDescription(),
        event.getLocation(),
        event.getEventDate().toString(),
        event.getTimezone(),
        event.getVisibility(),
        event.isSignupOpen(),
        event.getRevision(),
        access.manageEvent(actor, event.getId(), event.getOrganizationId()),
        !event.getVisibility().equals("HIDDEN")
            && access.participate(actor, event.getId(), event.getOrganizationId()),
        Access.reference(event.getId(), actor.id()),
        event.getLatitude(),
        event.getLongitude(),
        event.isDiscoverable(),
        schedule(event.getId()));
  }

  List<JobData> schedule(UUID eventId) {
    var jobs = data.jobs().findByEventIdOrderById(eventId);
    if (jobs.isEmpty()) return List.of();
    var shifts =
        data.shifts().findByJobEventIdOrderByStartsAtAscIdAsc(eventId).stream()
            .collect(Collectors.groupingBy(ShiftEntity::getJobId));
    var counts = data.counts().confirmed(eventId);
    return jobs.stream()
        .map(job -> jobData(job, shifts.getOrDefault(job.getId(), List.of()), counts))
        .toList();
  }

  JobData jobData(JobEntity job, List<ShiftEntity> shifts, Map<UUID, Integer> counts) {
    return new JobData(
        job.getId(),
        job.getEventId(),
        job.getName(),
        job.getDescription(),
        job.getEligibility(),
        job.getRevision(),
        shifts.stream()
            .map(shift -> shiftData(shift, counts.getOrDefault(shift.getId(), 0)))
            .toList());
  }

  ShiftData shiftData(ShiftEntity shift) {
    return shiftData(
        shift,
        Math.toIntExact(data.registrations().countByShiftIdAndStatus(shift.getId(), "CONFIRMED")));
  }

  private ShiftData shiftData(ShiftEntity shift, int filled) {
    return new ShiftData(
        shift.getId(),
        shift.getJobId(),
        shift.getStartsAt().toString(),
        shift.getEndsAt().toString(),
        shift.getCapacity(),
        filled,
        shift.getCapacity() - filled,
        shift.getRevision());
  }

  static BookedSchedule booked(RegistrationEntity row) {
    return new BookedSchedule(
        row.getBookedJob(),
        row.getBookedStart().toString(),
        row.getBookedEnd().toString(),
        row.getBookedZone(),
        row.isReconstructed());
  }

  static Map<UUID, ShiftData> byShift(EventData event) {
    return event.jobs().stream()
        .flatMap(job -> job.shifts().stream())
        .collect(Collectors.toMap(ShiftData::id, shift -> shift));
  }

  record Schedule(EventData event, Map<UUID, ShiftData> shifts) {
    Schedule(EventData event) {
      this(event, byShift(event));
    }

    RegistrationData row(RegistrationEntity registration, UUID user, String name) {
      return new RegistrationData(
          registration.getId(),
          registration.getStatus(),
          name,
          Access.reference(event.id(), user),
          event,
          shifts.get(registration.getShiftId()),
          booked(registration));
    }

    RegistrationData row(RegistrationEntity registration) {
      var person = registration.getParticipant();
      return row(registration, person.getUserId(), person.getUser().getDisplayName());
    }
  }
}
