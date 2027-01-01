package org.rallyboro.persistence;

import java.util.UUID;

public interface OrganizationLinkBlockRepository extends LockedRepository<OrganizationLinkBlockEntity, UUID> {
  boolean existsByInvitationIdAndUserId(UUID invitationId, UUID userId);
}
