package org.rallyboro.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;

public interface OrganizationRepository extends LockedRepository<OrganizationEntity, UUID> {
  Optional<OrganizationEntity> findByPersonalOwnerId(UUID user);

  List<OrganizationEntity> findByPersonalOwnerIdIsNullAndNameContainingIgnoreCase(String term, Pageable page);
}
