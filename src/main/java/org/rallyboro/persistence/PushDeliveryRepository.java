package org.rallyboro.persistence;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface PushDeliveryRepository extends LockedRepository<PushDelivery, UUID> {
  List<PushDelivery> findTop40ByDueAtLessThanEqualOrderByDueAt(Instant now);
}
