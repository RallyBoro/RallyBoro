package org.rallyboro.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.rallyboro.domain.RegistrationStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;

public interface RegistrationRepository extends LockedRepository<RegistrationEntity, UUID> {
  List<RegistrationEntity> findByParticipantUserIdAndStatusAndShiftJobEventSeriesIdOrderByCreatedAtDesc(
      UUID user, RegistrationStatus status, UUID seriesId);

  @EntityGraph(attributePaths = "shift.job.event")
  List<RegistrationEntity> findByParticipantUserIdAndStatusAndBookedEndAfterOrderByBookedStartAscIdAsc(
      UUID user, RegistrationStatus status, Instant now);

  boolean existsByParticipantIdAndShiftJobEventIdAndStatus(UUID participant, UUID event, RegistrationStatus status);

  boolean existsByParticipantUserIdAndShiftJobEventId(UUID user, UUID event);

  boolean existsByShiftJobIdAndStatus(UUID job, RegistrationStatus status);

  boolean existsByShiftJobEventIdAndStatus(UUID event, RegistrationStatus status);

  long countByShiftIdAndStatus(UUID shift, RegistrationStatus status);

  Optional<RegistrationEntity> findByParticipantIdAndShiftIdAndStatus(
      UUID person, UUID shift, RegistrationStatus status);

  boolean existsByParticipantIdAndStatusAndShiftStartsAtLessThanAndShiftEndsAtGreaterThan(
      UUID person, RegistrationStatus status, Instant end, Instant start);

  @EntityGraph(attributePaths = "shift")
  List<RegistrationEntity> findByParticipantUserIdAndStatusAndShiftStartsAtLessThanAndShiftEndsAtGreaterThan(
      UUID user, RegistrationStatus status, Instant end, Instant start);

  List<RegistrationEntity> findByParticipantUserIdAndShiftJobEventId(UUID user, UUID event, Pageable page);

  @EntityGraph(attributePaths = {"participant.user", "shift.job.event"})
  List<RegistrationEntity> findByShiftJobEventIdAndStatus(UUID event, RegistrationStatus status, Pageable page);
}
