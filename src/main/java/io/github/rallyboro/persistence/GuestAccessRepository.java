package io.github.rallyboro.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GuestAccessRepository extends LockedRepository<GuestAccessEntity, UUID> {
  List<GuestAccessEntity> findByEmailTagOrderByCreatedAtDesc(String emailTag);

  Optional<GuestAccessEntity> findByTokenHash(String hash);
}
