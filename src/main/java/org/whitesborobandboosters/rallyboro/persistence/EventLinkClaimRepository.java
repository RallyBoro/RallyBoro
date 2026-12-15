package org.whitesborobandboosters.rallyboro.persistence;

import java.util.UUID;

public interface EventLinkClaimRepository extends LockedRepository<EventLinkClaimEntity, UUID> {
  boolean existsByInvitationIdAndUserId(UUID invitationId, UUID userId);
}
