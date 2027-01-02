package org.rallyboro.persistence;

import java.util.List;
import java.util.UUID;
import org.rallyboro.domain.PurchaseStatus;
import org.springframework.data.domain.Pageable;

public interface PurchaseRepository extends LockedRepository<PurchaseEntity, UUID> {
  int countByOrganizationIdAndStatus(UUID organizationId, PurchaseStatus status);

  List<PurchaseEntity> findByOrganizationIdOrderByCreatedAtDescIdDesc(UUID organizationId, Pageable page);
}
