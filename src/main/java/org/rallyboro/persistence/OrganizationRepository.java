package org.rallyboro.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;

public interface OrganizationRepository extends LockedRepository<OrganizationEntity, UUID> {
  List<OrganizationEntity> findByNameContainingIgnoreCase(String term, Pageable page);
}
