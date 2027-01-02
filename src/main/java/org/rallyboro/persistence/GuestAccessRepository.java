package org.rallyboro.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.rallyboro.domain.Retention;
import org.springframework.data.jpa.domain.Specification;

public interface GuestAccessRepository extends LockedRepository<GuestAccessEntity, UUID> {
  List<GuestAccessEntity> findByClaimIssuer(UUID issuer);

  List<GuestAccessEntity> findByEmailTagOrderByCreatedAtDesc(String emailTag);

  Optional<GuestAccessEntity> findByClaimHash(String hash);

  Optional<GuestAccessEntity> findByTokenHash(String hash);

  default boolean pastRetention(UUID id) {
    return exists(
        due(Instant.now()).and((guest, query, builder) -> builder.equal(guest.get(GuestAccessEntity_.userId), id)));
  }

  // Removed attendee grants do not erase a volunteer's independent booking or supply history.
  static Specification<GuestAccessEntity> due(Instant now) {
    var cutoff = now.minus(Retention.GUESTS);
    return (guest, query, builder) -> {
      var user = guest.get(GuestAccessEntity_.userId);
      var source = query.subquery(Integer.class);
      var event = source.from(EventEntity.class);
      source
          .select(builder.literal(1))
          .where(
              builder.equal(event.get(EventEntity_.id), guest.get(GuestAccessEntity_.eventId)),
              builder.lessThanOrEqualTo(event.get(EventEntity_.endsAt), cutoff));

      var grants = query.subquery(Integer.class);
      var attendee = grants.from(EventAttendeeEntity.class);
      grants
          .select(builder.literal(1))
          .where(
              builder.equal(attendee.get(EventAttendeeEntity_.id).get(EventAttendeeId_.userId), user),
              builder.greaterThan(attendee.get(EventAttendeeEntity_.event).get(EventEntity_.endsAt), cutoff));

      var bookings = query.subquery(Integer.class);
      var registration = bookings.from(RegistrationEntity.class);
      bookings
          .select(builder.literal(1))
          .where(
              builder.equal(registration.get(RegistrationEntity_.participant).get(ParticipantEntity_.userId), user),
              builder.greaterThan(
                  registration
                      .get(RegistrationEntity_.shift)
                      .get(ShiftEntity_.job)
                      .get(JobEntity_.event)
                      .get(EventEntity_.endsAt),
                  cutoff));

      var requests = query.subquery(Integer.class);
      var request = requests.from(ShiftRequest.class);
      requests
          .select(builder.literal(1))
          .where(
              builder.equal(request.get(ShiftRequest_.user).get(UserEntity_.id), user),
              builder.greaterThan(
                  request.get(ShiftRequest_.shift).get(ShiftEntity_.job).get(JobEntity_.event).get(EventEntity_.endsAt),
                  cutoff));

      var attendance = query.subquery(Integer.class);
      var response = attendance.from(RsvpEntity.class);
      attendance
          .select(builder.literal(1))
          .where(
              builder.equal(response.get(RsvpEntity_.userId), user),
              builder.greaterThan(response.get(RsvpEntity_.event).get(EventEntity_.endsAt), cutoff));
      var supplies = query.subquery(Integer.class);
      var commitment = supplies.from(CommitmentEntity.class);
      var item = supplies.from(SupplyEntity.class);
      var date = supplies.from(EventEntity.class);
      supplies
          .select(builder.literal(1))
          .where(
              builder.equal(commitment.get(CommitmentEntity_.userId), user),
              builder.equal(commitment.get(CommitmentEntity_.requestId), item.get(SupplyEntity_.id)),
              builder.equal(item.get(SupplyEntity_.eventId), date.get(EventEntity_.id)),
              builder.greaterThan(date.get(EventEntity_.endsAt), cutoff));
      return builder.and(
          builder.isFalse(guest.get(GuestAccessEntity_.anonymized)),
          builder.isFalse(guest.get(GuestAccessEntity_.converted)),
          builder.exists(source),
          builder.not(builder.exists(grants)),
          builder.not(builder.exists(bookings)),
          builder.not(builder.exists(requests)),
          builder.not(builder.exists(attendance)),
          builder.not(builder.exists(supplies)));
    };
  }
}
