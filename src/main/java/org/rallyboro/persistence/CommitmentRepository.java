package org.rallyboro.persistence;

import java.util.List;
import java.util.UUID;

public interface CommitmentRepository extends LockedRepository<CommitmentEntity, UUID> {
  List<CommitmentEntity> findByUserIdAndRequestIdInAndCancelledFalse(UUID user, List<UUID> ids);

  List<CommitmentEntity> findByRequestIdInAndCancelledFalse(List<UUID> ids);

  List<CommitmentEntity> findByUserId(UUID user);

  List<CommitmentEntity> findByUserIdAndCancelledFalse(UUID userId);

  List<CommitmentEntity> findByRequestIdInAndResponseIdIsNotNull(List<UUID> ids);

  List<CommitmentEntity> findByResponseIdIn(List<UUID> ids);

  List<CommitmentEntity> findByUserIdAndResponseIdIsNotNull(UUID user);

  boolean existsByRequestIdIn(List<UUID> ids);
}
