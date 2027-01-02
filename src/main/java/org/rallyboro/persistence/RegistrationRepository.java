package org.rallyboro.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.rallyboro.domain.RegistrationStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;

public interface RegistrationRepository extends LockedRepository<RegistrationEntity, UUID> {
  @EntityGraph(attributePaths = {"participant", "shift.job"})
  List<RegistrationEntity> findByParticipantUserIdAndShiftJobEventIdInAndStatusNot(
      UUID user, List<UUID> events, RegistrationStatus status);

  @EntityGraph(attributePaths = {"participant", "shift.job"})
  List<RegistrationEntity> findByShiftJobEventIdInAndStatusNot(List<UUID> events, RegistrationStatus status);

  @EntityGraph(attributePaths = {"shift.job.event"})
  List<RegistrationEntity> findByParticipantUserId(UUID user);

  List<RegistrationEntity> findByParticipantUserIdAndStatusAndShiftJobEventSeriesIdOrderByCreatedAtDesc(
      UUID user, RegistrationStatus status, UUID seriesId);

  @EntityGraph(attributePaths = "shift.job.event")
  List<RegistrationEntity>
      findByParticipantUserIdAndStatusAndResponseIdIsNullAndBookedEndAfterOrderByBookedStartAscIdAsc(
          UUID user, RegistrationStatus status, Instant now);

  boolean existsByParticipantIdAndShiftJobEventIdAndStatus(UUID participant, UUID event, RegistrationStatus status);

  boolean existsByParticipantUserIdAndShiftJobEventIdAndStatus(UUID user, UUID event, RegistrationStatus status);

  boolean existsByParticipantUserIdAndShiftJobEventId(UUID user, UUID event);

  boolean existsByShiftJobIdAndStatus(UUID job, RegistrationStatus status);

  @EntityGraph(attributePaths = {"participant.user", "shift.job.event"})
  List<RegistrationEntity> findByParticipantUserIdAndResponseIdIsNotNull(UUID user);

  @EntityGraph(attributePaths = {"participant.user", "shift.job.event"})
  List<RegistrationEntity> findByShiftJobEventIdAndResponseIdIsNotNull(UUID event);

  List<RegistrationEntity> findByResponseIdIn(List<UUID> ids);

  long countByShiftIdAndStatus(UUID shift, RegistrationStatus status);

  Optional<RegistrationEntity> findByParticipantIdAndShiftIdAndStatus(
      UUID person, UUID shift, RegistrationStatus status);

  boolean existsByParticipantIdAndStatusAndResponseIdIsNullAndBookedStartLessThanAndBookedEndGreaterThan(
      UUID person, RegistrationStatus status, Instant end, Instant start);

  @EntityGraph(attributePaths = "shift")
  List<RegistrationEntity> findByParticipantUserIdAndStatusAndShiftStartsAtLessThanAndShiftEndsAtGreaterThan(
      UUID user, RegistrationStatus status, Instant end, Instant start);

  List<RegistrationEntity> findByParticipantUserIdAndShiftJobEventId(UUID user, UUID event, Pageable page);

  @EntityGraph(attributePaths = {"participant.user", "shift.job.event"})
  List<RegistrationEntity> findByShiftJobEventIdAndStatus(UUID event, RegistrationStatus status, Pageable page);
}
