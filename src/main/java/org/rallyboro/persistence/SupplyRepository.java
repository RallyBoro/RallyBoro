package org.rallyboro.persistence;

import java.util.List;
import java.util.UUID;

public interface SupplyRepository extends LockedRepository<SupplyEntity, UUID> {
  List<SupplyEntity> findByEventIdIn(List<UUID> ids);

  List<SupplyEntity> findByEventIdOrderByName(UUID eventId);

  List<SupplyEntity> findByItemKeyIn(List<UUID> keys);
}
