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
    return (token, query, cb) -> {
      var expiry = token.get(AgentTokenEntity_.expiresAt);
      return cb.and(
          cb.equal(token.get(AgentTokenEntity_.userId), user),
          cb.isFalse(token.get(AgentTokenEntity_.revoked)),
          cb.or(cb.isNull(expiry), cb.greaterThan(expiry, now)));
    };
  }

  List<AgentTokenEntity> findByUserIdAndRevokedTrueOrUserIdAndExpiresAtLessThanEqual(
      UUID revokedOwner, UUID expiredOwner, Instant now, Pageable page);

  Optional<AgentTokenEntity> findByTokenHashAndRevokedFalse(String hash);
}
