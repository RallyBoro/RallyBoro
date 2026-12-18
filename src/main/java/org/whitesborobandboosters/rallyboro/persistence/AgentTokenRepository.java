package org.whitesborobandboosters.rallyboro.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

public interface AgentTokenRepository extends LockedRepository<AgentTokenEntity, UUID> {
  List<AgentTokenEntity> findByUserId(UUID user);

  List<AgentTokenEntity> findByUserIdAndOrganizationId(UUID user, UUID org);

  List<AgentTokenEntity> findByUserIdAndRevokedFalseAndExpiresAtAfter(
      UUID user, Instant now, Sort order);

  List<AgentTokenEntity> findByUserIdAndRevokedTrueOrUserIdAndExpiresAtLessThanEqual(
      UUID revokedOwner, UUID expiredOwner, Instant now, Pageable page);

  long countByUserIdAndRevokedFalseAndExpiresAtAfter(UUID user, Instant now);

  Optional<AgentTokenEntity> findByTokenHashAndRevokedFalseAndExpiresAtAfter(
      String hash, Instant now);
}
