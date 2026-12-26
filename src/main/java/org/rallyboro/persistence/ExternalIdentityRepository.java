package org.rallyboro.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ExternalIdentityRepository
    extends LockedRepository<ExternalIdentityEntity, ExternalIdentityId> {
  List<ExternalIdentityEntity> findByUserId(UUID userId);

  Optional<ExternalIdentityEntity> findByLinkId(UUID linkId);
}
