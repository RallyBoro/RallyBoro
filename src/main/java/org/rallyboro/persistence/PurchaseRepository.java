package org.rallyboro.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;

public interface PurchaseRepository extends LockedRepository<PurchaseEntity, UUID> {
  List<PurchaseEntity> findByOrganizationIdOrderByCreatedAtDescIdDesc(UUID organizationId, Pageable page);
}
