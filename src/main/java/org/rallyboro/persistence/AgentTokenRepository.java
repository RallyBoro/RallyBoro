package org.rallyboro.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

public interface AgentTokenRepository extends LockedRepository<AgentTokenEntity, UUID> {
  List<AgentTokenEntity> findByUserId(UUID user);

  List<AgentTokenEntity> findByUserIdAndOrganizationId(UUID user, UUID org);

  static Specification<AgentTokenEntity> activeFor(UUID user, Instant now) {
    return (token, query, criteriaBuilder) -> {
      var expiry = token.get(AgentTokenEntity_.expiresAt);
      return criteriaBuilder.and(
          criteriaBuilder.equal(token.get(AgentTokenEntity_.userId), user),
          criteriaBuilder.isFalse(token.get(AgentTokenEntity_.revoked)),
          criteriaBuilder.or(criteriaBuilder.isNull(expiry), criteriaBuilder.greaterThan(expiry, now)));
    };
  }

  List<AgentTokenEntity> findByUserIdAndRevokedTrueOrUserIdAndExpiresAtLessThanEqual(
      UUID revokedOwner, UUID expiredOwner, Instant now, Pageable page);

  Optional<AgentTokenEntity> findByTokenHashAndRevokedFalse(String hash);
}
