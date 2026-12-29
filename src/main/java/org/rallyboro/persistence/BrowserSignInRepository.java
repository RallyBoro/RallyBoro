package org.rallyboro.persistence;

import java.time.Instant;
import java.util.UUID;

public interface BrowserSignInRepository extends LockedRepository<BrowserSignInEntity, String> {
  void deleteByUserId(UUID userId);

  void deleteByRenewedAtBefore(Instant cutoff);
}
