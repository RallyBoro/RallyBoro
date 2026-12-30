package org.rallyboro.persistence;

import java.util.List;
import java.util.UUID;

public interface ShiftRepository extends LockedRepository<ShiftEntity, UUID> {
  List<ShiftEntity> findByJobIdAndRemovedFalseOrderByStartsAtAscIdAsc(UUID job);

  List<ShiftEntity> findByJobEventIdAndRemovedFalseOrderByStartsAtAscIdAsc(UUID event);

  long countByJobIdAndRemovedFalse(UUID job);

  long countByJobEventIdAndRemovedFalse(UUID event);

  void deleteByJobEventId(UUID eventId);
}
