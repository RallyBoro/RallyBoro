package org.rallyboro.persistence;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.data.jpa.domain.Specification;

public final class StaffingSpecifications {
  private StaffingSpecifications() {}

  public static Specification<EventEntity> eventPeriod(boolean past, Instant now) {
    return (event, query, cb) -> {
      var lastEnd = query.subquery(Instant.class);
      var shift = lastEnd.from(ShiftEntity.class);
      lastEnd
          .select(cb.greatest(shift.get(ShiftEntity_.endsAt)))
          .where(
              cb.isFalse(shift.get(ShiftEntity_.removed)),
              cb.equal(
                  shift.get(ShiftEntity_.job).get(JobEntity_.eventId), event.get(EventEntity_.id)));
      // Supply an explicit offset so PostgreSQL converts an instant into local time, not vice versa.
      var localToday =
          cb.function(
                  "timezone",
                  LocalDateTime.class,
                  event.get(EventEntity_.timezone),
                  cb.literal(now.atOffset(ZoneOffset.UTC)))
              .cast(LocalDate.class);
      // Only unscheduled events use the calendar date. Overnight shifts stay current until they end.
      var ended =
          cb.coalesce(
              cb.lessThanOrEqualTo(lastEnd, now),
              cb.lessThan(event.get(EventEntity_.eventDate), localToday));
      return cb.equal(ended, past);
    };
  }

  public static Specification<RegistrationEntity> registrationPeriod(boolean past, Instant now) {
    return (registration, query, cb) -> {
      var upcoming =
          cb.and(
              cb.equal(registration.get(RegistrationEntity_.status), "CONFIRMED"),
              cb.greaterThan(registration.get(RegistrationEntity_.bookedEnd), now));
      return past ? cb.not(upcoming) : upcoming;
    };
  }

  public static Specification<EventEntity> visibleEvents(
      UUID organization, UUID user, boolean allEvents) {
    return (event, query, cb) -> {
      var inOrganization = cb.equal(event.get(EventEntity_.organizationId), organization);
      if (allEvents) return inOrganization;
      if (user == null)
        return cb.and(inOrganization, cb.notEqual(event.get(EventEntity_.visibility), "HIDDEN"));
      var grants = query.subquery(Integer.class);
      var grant = grants.from(EventManagerEntity.class);
      grants
          .select(cb.literal(1))
          .where(
              cb.equal(
                  grant.get(EventManagerEntity_.id).get(EventManagerId_.eventId),
                  event.get(EventEntity_.id)),
              cb.equal(grant.get(EventManagerEntity_.id).get(EventManagerId_.userId), user));
      return cb.and(
          inOrganization,
          cb.or(cb.notEqual(event.get(EventEntity_.visibility), "HIDDEN"), cb.exists(grants)));
    };
  }

  public static Specification<EventEntity> confirmedEvents(UUID user) {
    return (event, query, cb) -> {
      var bookings = query.subquery(UUID.class);
      var row = bookings.from(RegistrationEntity.class);
      bookings
          .select(row.get(RegistrationEntity_.shift).get(ShiftEntity_.job).get(JobEntity_.eventId))
          .where(
              cb.equal(row.get(RegistrationEntity_.participant).get(ParticipantEntity_.userId), user),
              cb.equal(row.get(RegistrationEntity_.status), "CONFIRMED"));
      return event.get(EventEntity_.id).in(bookings);
    };
  }

  public static Specification<RegistrationEntity> ownRegistrations(UUID user, UUID organization) {
    return (registration, query, cb) -> {
      var own =
          cb.equal(
              registration.get(RegistrationEntity_.participant).get(ParticipantEntity_.userId),
              user);
      return organization == null
          ? own
          : cb.and(
              own,
              cb.equal(
                  registration
                      .get(RegistrationEntity_.shift)
                      .get(ShiftEntity_.job)
                      .get(JobEntity_.event)
                      .get(EventEntity_.organizationId),
                  organization));
    };
  }

  public static Specification<EventEntity> invitedEventFilter(UUID user, UUID organization) {
    return (event, query, cb) -> {
      var grants = query.subquery(Integer.class);
      var grant = grants.from(EventAttendeeEntity.class);
      grants
          .select(cb.literal(1))
          .where(
              cb.equal(
                  grant.get(EventAttendeeEntity_.id).get(EventAttendeeId_.eventId),
                  event.get(EventEntity_.id)),
              cb.equal(grant.get(EventAttendeeEntity_.id).get(EventAttendeeId_.userId), user));
      var visible =
          cb.and(cb.notEqual(event.get(EventEntity_.visibility), "HIDDEN"), cb.exists(grants));
      return organization == null
          ? visible
          : cb.and(visible, cb.equal(event.get(EventEntity_.organizationId), organization));
    };
  }

  public static Specification<EventEntity> guestDates(UUID user, UUID series) {
    Specification<EventEntity> booked = (event, query, cb) -> {
      var history = query.subquery(Integer.class);
      var row = history.from(RegistrationEntity.class);
      history.select(cb.literal(1)).where(
          cb.equal(row.get(RegistrationEntity_.participant).get(ParticipantEntity_.userId), user),
          cb.equal(row.get(RegistrationEntity_.shift).get(ShiftEntity_.job).get(JobEntity_.eventId),
              event.get(EventEntity_.id)));
      return cb.exists(history);
    };
    return invitedEventFilter(user, null).or(booked)
        .and((event, q, cb) -> cb.equal(event.get(EventEntity_.seriesId), series));
  }

  public static Specification<GuestAccessEntity> activeSeriesGuests(UUID series) {
    return (guest, query, cb) -> {
      var grants = query.subquery(Integer.class);
      var row = grants.from(EventAttendeeEntity.class);
      grants.select(cb.literal(1)).where(
          cb.equal(row.get(EventAttendeeEntity_.event).get(EventEntity_.seriesId), series),
          cb.equal(row.get(EventAttendeeEntity_.id).get(EventAttendeeId_.eventId),
              guest.get(GuestAccessEntity_.eventId)),
          cb.equal(row.get(EventAttendeeEntity_.id).get(EventAttendeeId_.userId),
              guest.get(GuestAccessEntity_.userId)));
      return cb.and(cb.isTrue(guest.get(GuestAccessEntity_.seriesAccess)), cb.exists(grants));
    };
  }

  public static Specification<UserEntity> eventCandidates(UUID eventId, UUID organization) {
    return (user, query, cb) -> {
      var memberships = query.subquery(Integer.class);
      var member = memberships.from(MembershipEntity.class);
      memberships
          .select(cb.literal(1))
          .where(
              cb.equal(
                  member.get(MembershipEntity_.id).get(MembershipId_.userId),
                  user.get(UserEntity_.id)),
              cb.equal(
                  member.get(MembershipEntity_.id).get(MembershipId_.organizationId),
                  organization));
      var attendees = query.subquery(Integer.class);
      var attendee = attendees.from(EventAttendeeEntity.class);
      attendees
          .select(cb.literal(1))
          .where(
              cb.equal(
                  attendee.get(EventAttendeeEntity_.id).get(EventAttendeeId_.userId),
                  user.get(UserEntity_.id)),
              cb.equal(
                  attendee.get(EventAttendeeEntity_.id).get(EventAttendeeId_.eventId), eventId));
      return cb.or(cb.exists(memberships), cb.exists(attendees));
    };
  }
}
