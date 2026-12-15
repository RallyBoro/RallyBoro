package org.whitesborobandboosters.rallyboro.persistence;

import java.util.Optional;
import java.util.UUID;

public interface GuestAccessRepository extends LockedRepository<GuestAccessEntity, UUID> {
  Optional<GuestAccessEntity> findByTokenHash(String hash);
}
