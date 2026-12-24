package org.rallyboro.persistence;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends LockedRepository<UserEntity, UUID> {
  Optional<UserEntity> findByCalendarHash(String hash);
}
