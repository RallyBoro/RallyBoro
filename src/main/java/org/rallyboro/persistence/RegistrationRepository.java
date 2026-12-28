package org.rallyboro.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;

public interface RegistrationRepository extends LockedRepository<RegistrationEntity, UUID> {
  List<RegistrationEntity> findByParticipantUserIdAndStatusAndShiftJobEventSeriesIdOrderByCreatedAtDesc(
      UUID user, String status, UUID seriesId);

  @EntityGraph(attributePaths = "shift.job.event")
  List<RegistrationEntity>
      findByParticipantUserIdAndStatusAndBookedEndAfterOrderByBookedStartAscIdAsc(
          UUID user, String status, Instant now);

  boolean existsByParticipantIdAndShiftJobEventIdAndStatus(UUID participant, UUID event, String status);

  boolean existsByParticipantUserIdAndShiftJobEventId(UUID user, UUID event);

  boolean existsByShiftJobIdAndStatus(UUID job, String status);

  boolean existsByShiftJobEventIdAndStatus(UUID event, String status);

  long countByShiftIdAndStatus(UUID shift, String status);

  Optional<RegistrationEntity> findByParticipantIdAndShiftIdAndStatus(
      UUID person, UUID shift, String status);

  boolean existsByParticipantIdAndStatusAndShiftStartsAtLessThanAndShiftEndsAtGreaterThan(
      UUID person, String status, Instant end, Instant start);

  @EntityGraph(attributePaths = "shift")
  List<RegistrationEntity>
      findByParticipantUserIdAndStatusAndShiftStartsAtLessThanAndShiftEndsAtGreaterThan(
          UUID user, String status, Instant end, Instant start);

  List<RegistrationEntity> findByParticipantUserIdAndShiftJobEventId(
      UUID user, UUID event, Pageable page);

  @EntityGraph(attributePaths = {"participant.user", "shift.job.event"})
  List<RegistrationEntity> findByShiftJobEventIdAndStatus(UUID event, String status, Pageable page);
}
