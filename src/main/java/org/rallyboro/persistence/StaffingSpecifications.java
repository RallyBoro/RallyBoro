package org.rallyboro.persistence;

import java.time.Instant;
import java.util.UUID;
import org.rallyboro.domain.EventVisibility;
import org.rallyboro.domain.RegistrationStatus;
import org.springframework.data.jpa.domain.Specification;

public final class StaffingSpecifications {
  private StaffingSpecifications() {}

  public static Specification<EventEntity> eventPeriod(boolean past, Instant now) {
    return (event, query, criteriaBuilder) ->
        past
            ? criteriaBuilder.lessThanOrEqualTo(event.get(EventEntity_.endsAt), now)
            : criteriaBuilder.greaterThan(event.get(EventEntity_.endsAt), now);
  }

  public static Specification<RegistrationEntity> registrationPeriod(boolean past, Instant now) {
    return (registration, query, criteriaBuilder) -> {
      var upcoming =
          criteriaBuilder.and(
              criteriaBuilder.equal(registration.get(RegistrationEntity_.status), RegistrationStatus.CONFIRMED),
              criteriaBuilder.greaterThan(registration.get(RegistrationEntity_.bookedEnd), now));
      return past ? criteriaBuilder.not(upcoming) : upcoming;
    };
  }

  public static Specification<EventEntity> visibleEvents(UUID organization, UUID user, boolean allEvents) {
    return (event, query, criteriaBuilder) -> {
      var inOrganization = criteriaBuilder.equal(event.get(EventEntity_.organizationId), organization);
      if (allEvents) {
        return inOrganization;
      }
      if (user == null) {
        return criteriaBuilder.and(
            inOrganization, criteriaBuilder.notEqual(event.get(EventEntity_.visibility), EventVisibility.HIDDEN));
      }
      var grants = query.subquery(Integer.class);
      var grant = grants.from(EventManagerEntity.class);
      grants
          .select(criteriaBuilder.literal(1))
          .where(
              criteriaBuilder.equal(
                  grant.get(EventManagerEntity_.id).get(EventManagerId_.eventId), event.get(EventEntity_.id)),
              criteriaBuilder.equal(grant.get(EventManagerEntity_.id).get(EventManagerId_.userId), user));
      return criteriaBuilder.and(
          inOrganization,
          criteriaBuilder.or(
              criteriaBuilder.notEqual(event.get(EventEntity_.visibility), EventVisibility.HIDDEN),
              criteriaBuilder.exists(grants)));
    };
  }

  public static Specification<EventEntity> confirmedEvents(UUID user) {
    return (event, query, criteriaBuilder) -> {
      var bookings = query.subquery(UUID.class);
      var row = bookings.from(RegistrationEntity.class);
      bookings
          .select(row.get(RegistrationEntity_.shift).get(ShiftEntity_.job).get(JobEntity_.eventId))
          .where(
              criteriaBuilder.equal(row.get(RegistrationEntity_.participant).get(ParticipantEntity_.userId), user),
              criteriaBuilder.equal(row.get(RegistrationEntity_.status), RegistrationStatus.CONFIRMED));
      return event.get(EventEntity_.id).in(bookings);
    };
  }

  public static Specification<RegistrationEntity> ownRegistrations(UUID user, UUID organization) {
    return (registration, query, criteriaBuilder) -> {
      var own =
          criteriaBuilder.equal(registration.get(RegistrationEntity_.participant).get(ParticipantEntity_.userId), user);
      return organization == null
          ? own
          : criteriaBuilder.and(
              own,
              criteriaBuilder.equal(
                  registration
                      .get(RegistrationEntity_.shift)
                      .get(ShiftEntity_.job)
                      .get(JobEntity_.event)
                      .get(EventEntity_.organizationId),
                  organization));
    };
  }

  public static Specification<EventEntity> invitedEventFilter(UUID user, UUID organization) {
    return (event, query, criteriaBuilder) -> {
      var grants = query.subquery(Integer.class);
      var grant = grants.from(EventAttendeeEntity.class);
      grants
          .select(criteriaBuilder.literal(1))
          .where(
              criteriaBuilder.equal(
                  grant.get(EventAttendeeEntity_.id).get(EventAttendeeId_.eventId), event.get(EventEntity_.id)),
              criteriaBuilder.equal(grant.get(EventAttendeeEntity_.id).get(EventAttendeeId_.userId), user));
      var visible =
          criteriaBuilder.and(
              criteriaBuilder.notEqual(event.get(EventEntity_.visibility), EventVisibility.HIDDEN),
              criteriaBuilder.exists(grants));
      return organization == null
          ? visible
          : criteriaBuilder.and(visible, criteriaBuilder.equal(event.get(EventEntity_.organizationId), organization));
    };
  }

  public static Specification<EventEntity> guestDates(UUID user, UUID series) {
    Specification<EventEntity> booked =
        (event, query, criteriaBuilder) -> {
          var history = query.subquery(Integer.class);
          var row = history.from(RegistrationEntity.class);
          history
              .select(criteriaBuilder.literal(1))
              .where(
                  criteriaBuilder.equal(row.get(RegistrationEntity_.participant).get(ParticipantEntity_.userId), user),
                  criteriaBuilder.equal(
                      row.get(RegistrationEntity_.shift).get(ShiftEntity_.job).get(JobEntity_.eventId),
                      event.get(EventEntity_.id)));
          return criteriaBuilder.exists(history);
        };
    return invitedEventFilter(user, null)
        .or(booked)
        .and((event, q, criteriaBuilder) -> criteriaBuilder.equal(event.get(EventEntity_.seriesId), series));
  }

  public static Specification<GuestAccessEntity> activeSeriesGuests(UUID series) {
    return (guest, query, criteriaBuilder) -> {
      var grants = query.subquery(Integer.class);
      var row = grants.from(EventAttendeeEntity.class);
      grants
          .select(criteriaBuilder.literal(1))
          .where(
              criteriaBuilder.equal(row.get(EventAttendeeEntity_.event).get(EventEntity_.seriesId), series),
              criteriaBuilder.equal(
                  row.get(EventAttendeeEntity_.id).get(EventAttendeeId_.eventId),
                  guest.get(GuestAccessEntity_.eventId)),
              criteriaBuilder.equal(
                  row.get(EventAttendeeEntity_.id).get(EventAttendeeId_.userId), guest.get(GuestAccessEntity_.userId)));
      return criteriaBuilder.and(
          criteriaBuilder.isTrue(guest.get(GuestAccessEntity_.seriesAccess)), criteriaBuilder.exists(grants));
    };
  }

  public static Specification<UserEntity> eventCandidates(UUID eventId, UUID organization) {
    return (user, query, criteriaBuilder) -> {
      var memberships = query.subquery(Integer.class);
      var member = memberships.from(MembershipEntity.class);
      memberships
          .select(criteriaBuilder.literal(1))
          .where(
              criteriaBuilder.equal(
                  member.get(MembershipEntity_.id).get(MembershipId_.userId), user.get(UserEntity_.id)),
              criteriaBuilder.equal(member.get(MembershipEntity_.id).get(MembershipId_.organizationId), organization));
      var attendees = query.subquery(Integer.class);
      var attendee = attendees.from(EventAttendeeEntity.class);
      attendees
          .select(criteriaBuilder.literal(1))
          .where(
              criteriaBuilder.equal(
                  attendee.get(EventAttendeeEntity_.id).get(EventAttendeeId_.userId), user.get(UserEntity_.id)),
              criteriaBuilder.equal(attendee.get(EventAttendeeEntity_.id).get(EventAttendeeId_.eventId), eventId));
      return criteriaBuilder.or(criteriaBuilder.exists(memberships), criteriaBuilder.exists(attendees));
    };
  }
}
