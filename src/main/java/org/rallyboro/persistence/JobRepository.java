package org.rallyboro.persistence;

import java.util.List;
import java.util.UUID;

public interface JobRepository extends LockedRepository<JobEntity, UUID> {
  List<JobEntity> findByEventIdAndRemovedFalseOrderById(UUID event);

  long countByEventIdAndRemovedFalse(UUID event);

  void deleteByEventId(UUID eventId);
}
