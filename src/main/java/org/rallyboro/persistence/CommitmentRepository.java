package org.rallyboro.persistence;

import java.util.List;
import java.util.UUID;

public interface CommitmentRepository extends LockedRepository<CommitmentEntity, UUID> {
  List<CommitmentEntity> findByRequestIdInAndCancelledFalse(List<UUID> ids);

  List<CommitmentEntity> findByUserIdAndCancelledFalse(UUID userId);

  boolean existsByRequestIdIn(List<UUID> ids);
}
