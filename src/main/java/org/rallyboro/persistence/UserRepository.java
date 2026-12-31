package org.rallyboro.persistence;

import java.util.Optional;
import java.util.UUID;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.staffing.DomainException;

public interface UserRepository extends LockedRepository<UserEntity, UUID> {
  default UserEntity lockActive(UUID id) {
    return lockById(id)
        .filter(user -> !user.isDeleted())
        .orElseThrow(() -> new DomainException(DomainErrorCode.UNAUTHENTICATED, "Please sign in again."));
  }

  Optional<UserEntity> findByCalendarHash(String hash);
}
