package org.rallyboro.persistence;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface PromotionEmailRepository extends LockedRepository<PromotionEmail, UUID> {
  List<PromotionEmail> findTop20ByDueAtLessThanEqualOrderByDueAt(Instant now);
}
