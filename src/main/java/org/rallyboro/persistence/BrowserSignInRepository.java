package org.rallyboro.persistence;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

public interface BrowserSignInRepository extends LockedRepository<BrowserSignInEntity, String> {
  Duration RECENT_LOGIN = Duration.ofMinutes(10);

  default boolean recentlySignedIn(String browserHash, UUID userId) {
    return findById(browserHash)
        .filter(session ->
            session.getUserId().equals(userId) && session.getSignedInAt().isAfter(Instant.now().minus(RECENT_LOGIN)))
        .isPresent();
  }

  void deleteByUserId(UUID userId);

  void deleteByRenewedAtBefore(Instant cutoff);
}
