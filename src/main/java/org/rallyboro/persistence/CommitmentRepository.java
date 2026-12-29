package org.rallyboro.persistence;

import java.util.List;
import java.util.UUID;

public interface CommitmentRepository extends LockedRepository<CommitmentEntity, UUID> {
  List<CommitmentEntity> findByRequestIdIn(List<UUID> ids);

  List<CommitmentEntity> findByUserId(UUID userId);

  boolean existsByRequestIdIn(List<UUID> ids);
}
