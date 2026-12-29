package org.rallyboro.persistence;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.rallyboro.domain.QueueStatus;
import org.springframework.data.domain.Pageable;

public interface ShiftRequestRepository extends LockedRepository<ShiftRequest, UUID> {
  List<ShiftRequest> findByShiftJobEventIdAndStatusInOrderByAppliedAtAscIdAsc(
      UUID eventId, Collection<QueueStatus> states);

  long countByShiftIdAndStatusAndAppliedAtBefore(UUID shift, QueueStatus status, Instant time);

  long countByShiftIdAndStatusAndAppliedAtAndIdLessThan(UUID shift, QueueStatus status, Instant time, UUID id);

  List<ShiftRequest> findByShiftIdAndStatusAndRecipientIsNotNullOrderByAppliedAtAscIdAsc(
      UUID shift, QueueStatus status);

  List<ShiftRequest> findByShiftIdOrderByAppliedAtDescIdDesc(UUID shift, Pageable page);

  List<ShiftRequest> findByUserIdAndStatusInOrderByAppliedAtDescIdDesc(
      UUID user, Collection<QueueStatus> states, Pageable page);

  Optional<ShiftRequest> findByShiftIdAndUserIdAndStatusIn(UUID shift, UUID user, Collection<QueueStatus> states);

  boolean existsByShiftIdAndStatusIn(UUID shift, Collection<QueueStatus> states);

  boolean existsByShiftJobIdAndStatusIn(UUID job, Collection<QueueStatus> states);

  boolean existsByShiftJobEventIdAndStatusIn(UUID event, Collection<QueueStatus> states);
}
