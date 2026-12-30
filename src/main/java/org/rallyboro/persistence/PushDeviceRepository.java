package org.rallyboro.persistence;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;

public interface PushDeviceRepository extends LockedRepository<PushDevice, UUID> {
  // Keep sign-out from deleting a device between selecting it and inserting the outbox row.
  @Lock(LockModeType.PESSIMISTIC_READ)
  List<PushDevice> findByUserIdIn(Collection<UUID> users);

  Optional<PushDevice> findByEndpointHash(String hash);

  long countByUserId(UUID user);

  void deleteByUserId(UUID user);

  void deleteByBrowserHash(String hash);
}
