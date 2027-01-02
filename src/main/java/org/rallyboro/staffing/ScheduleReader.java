package org.rallyboro.staffing;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.rallyboro.domain.EventVisibility;
import org.rallyboro.domain.RegistrationStatus;
import org.rallyboro.persistence.EventEntity;
import org.rallyboro.persistence.JobEntity;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.RegistrationEntity;
import org.rallyboro.persistence.ShiftEntity;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.staffing.Models.BookedSchedule;
import org.rallyboro.staffing.Models.EventData;
import org.rallyboro.staffing.Models.JobData;
import org.rallyboro.staffing.Models.RegistrationData;
import org.rallyboro.staffing.Models.ShiftData;
import org.springframework.stereotype.Component;

/** Assemble authorized schedules inside the calling service's transaction. */
@Component
class ScheduleReader {
  private final Rsvps rsvps;
  private final PersistenceRepositories data;
  private final Access access;

  ScheduleReader(Rsvps rsvps, PersistenceRepositories data, Access access) {
    this.rsvps = rsvps;
    this.data = data;
    this.access = access;
  }

  EventData eventData(Actor actor, EventEntity event) {
    return new EventData(
        event.getId(),
        event.getSeriesId(),
        actor.writeEnabled() && access.organizer(actor, event.getOrganizationId()),
        event.getOrganizationId(),
        data.organizations().findById(event.getOrganizationId()).orElseThrow().getName(),
        event.getTitle(),
        event.getDescription(),
        event.getLocation(),
        event.getEventDate().toString(),
        event.getTimezone(),
        event.getVisibility().name(),
        event.isSignupOpen(),
        event.getRevision(),
        access.manageEvent(actor, event.getId(), event.getOrganizationId()),
        event.getVisibility() != EventVisibility.HIDDEN
            && access.participate(actor, event.getId(), event.getOrganizationId()),
        Access.reference(event.getId(), actor.id()),
        event.getLatitude(),
        event.getLongitude(),
        event.isDiscoverable(),
        event.getStartsAt().toString(),
        event.getEndsAt().toString(),
        event.isPublished(),
        event.getFirstPublishedAt() == null ? null : event.getFirstPublishedAt().toString(),
        event.getPublishedAt() == null ? null : event.getPublishedAt().toString(),
        event.isCancelled(),
        rsvps.settings(event),
        schedule(event.getId()));
  }

  List<JobData> schedule(UUID eventId) {
    var jobs = data.jobs().findByEventIdAndRemovedFalseOrderById(eventId);
    if (jobs.isEmpty()) {
      return List.of();
    }
    var shifts =
        data.shifts().findByJobEventIdAndRemovedFalseOrderByStartsAtAscIdAsc(eventId).stream()
            .collect(Collectors.groupingBy(ShiftEntity::getJobId));
    var counts = data.counts().confirmed(eventId);
    return jobs.stream().map(job -> jobData(job, shifts.getOrDefault(job.getId(), List.of()), counts)).toList();
  }

  JobData jobData(JobEntity job, List<ShiftEntity> shifts, Map<UUID, Integer> counts) {
    return new JobData(
        job.getId(),
        job.getEventId(),
        job.getName(),
        job.getDescription(),
        job.getEligibility(),
        job.getRevision(),
        Questions.read(job.getQuestions()),
        shifts.stream().map(shift -> shiftData(shift, counts.getOrDefault(shift.getId(), 0))).toList(),
        job.getQueueRules());
  }

  ShiftData shiftData(ShiftEntity shift) {
    return shiftData(
        shift,
        Math.toIntExact(data.registrations().countByShiftIdAndStatus(shift.getId(), RegistrationStatus.CONFIRMED)));
  }

  private static ShiftData shiftData(ShiftEntity shift, int filled) {
    return new ShiftData(
        shift.getId(),
        shift.getJobId(),
        shift.getStartsAt().toString(),
        shift.getEndsAt().toString(),
        shift.getCapacity(),
        filled,
        shift.isCancelled() ? 0 : shift.getCapacity() - filled,
        shift.getRevision(),
        Questions.read(shift.getQuestions()),
        shift.getQueueRules(),
        shift.isCancelled());
  }

  static BookedSchedule booked(RegistrationEntity row) {
    return new BookedSchedule(
        row.getBookedJob(), row.getBookedStart().toString(), row.getBookedEnd().toString(), row.getBookedZone());
  }

  static Map<UUID, ShiftData> byShift(EventData event) {
    return event.jobs().stream()
        .flatMap(job -> job.shifts().stream())
        .collect(Collectors.toMap(ShiftData::id, shift -> shift));
  }

  // A cancelled registration can outlive its shift on the active schedule.
  static ShiftData registrationShift(Map<UUID, ShiftData> shifts, RegistrationEntity registration) {
    var current = shifts.get(registration.getShiftId());
    return current != null ? current : shiftData(registration.getShift(), 0);
  }

  record Schedule(EventData event, Map<UUID, ShiftData> shifts) {
    Schedule(EventData event) {
      this(event, byShift(event));
    }

    RegistrationData row(RegistrationEntity registration, UUID user, String name) {
      return new RegistrationData(
          registration.getId(),
          registration.participationStatus(),
          registration.isCancelledBySchedule(),
          user,
          name,
          Access.reference(event.id(), user),
          event,
          registrationShift(shifts, registration),
          booked(registration),
          Questions.answers(registration.visibleAnswers(Instant.parse(event.endsAt()))));
    }

    RegistrationData row(RegistrationEntity registration) {
      var person = registration.getParticipant();
      return row(registration, person.getUserId(), person.getUser().getDisplayName());
    }
  }
}
