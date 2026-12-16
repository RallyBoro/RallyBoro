package org.whitesborobandboosters.rallyboro.security;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.whitesborobandboosters.rallyboro.persistence.AgentTokenEntity;
import org.whitesborobandboosters.rallyboro.persistence.OffsetPage;
import org.whitesborobandboosters.rallyboro.persistence.PersistenceRepositories;
import org.whitesborobandboosters.rallyboro.security.Access.Actor;
import org.whitesborobandboosters.rallyboro.staffing.DomainException;
import org.whitesborobandboosters.rallyboro.staffing.Models.AgentToken;
import org.whitesborobandboosters.rallyboro.staffing.Models.TokenGrant;

@Service
@Transactional(readOnly = true)
public class AgentTokens {
  private final PersistenceRepositories data;
  private final Access access;

  public AgentTokens(PersistenceRepositories data, Access access) {
    this.data = data;
    this.access = access;
  }

  private AgentToken details(AgentTokenEntity token, Instant now) {
    return new AgentToken(
        token.getId(),
        token.getName(),
        token.getOrganizationId(),
        data.organizations().findById(token.getOrganizationId()).orElseThrow().getName(),
        token.isWriteEnabled(),
        token.getExpiresAt().toString(),
        token.isRevoked(),
        !token.getExpiresAt().isAfter(now));
  }

  public List<AgentToken> list(Actor actor, int historyOffset, int historySize) {
    access.session(actor);
    if (historyOffset < 0 || historyOffset > 10000 || historySize < 0 || historySize > 100)
      throw new DomainException("INVALID_INPUT", "Invalid token history page.");
    var now = Instant.now();
    var order = Sort.by(Sort.Direction.DESC, "expiresAt", "id");
    var results = new ArrayList<AgentToken>();
    data.tokens()
        .findByUserIdAndRevokedFalseAndExpiresAtAfter(actor.id(), now, order)
        .forEach(token -> results.add(details(token, now)));
    if (historySize > 0)
      data.tokens()
          .findByUserIdAndRevokedTrueOrUserIdAndExpiresAtLessThanEqual(
              actor.id(), actor.id(), now, new OffsetPage(historySize, historyOffset, order))
          .forEach(token -> results.add(details(token, now)));
    return results;
  }

  public Actor authenticate(String raw) {
    var token =
        data.tokens()
            .findByTokenHashAndRevokedFalseAndExpiresAtAfter(
                SecurityConfig.digest(raw), Instant.now())
            .orElse(null);
    if (token == null) return null;
    var actor =
        new Actor(token.getUserId(), token.getOrganizationId(), true, token.isWriteEnabled());
    return access.member(actor, token.getOrganizationId()) ? actor : null;
  }

  @Transactional
  public TokenGrant create(Actor actor, UUID org, String name, boolean write) {
    access.session(actor);
    // Membership removal locks the organization. Password changes and recovery lock the user.
    data.organizations()
        .lockById(org)
        .orElseThrow(() -> new DomainException("FORBIDDEN", "Organization unavailable."));
    var user = data.users().lockById(actor.id()).orElseThrow();
    if (actor.localVersion() != null && actor.localVersion() != user.getAuthVersion())
      throw new DomainException("UNAUTHENTICATED", "Please sign in again.");
    if (!access.member(actor, org)) Access.denied();
    if (name.isBlank() || name.length() > 80)
      throw new DomainException("INVALID_INPUT", "Token name must be 1–80 characters.");
    if (data.tokens().countByUserIdAndRevokedFalseAndExpiresAtAfter(actor.id(), Instant.now())
        >= 10)
      throw new DomainException(
          "LIMIT_EXCEEDED", "Revoke an existing token before creating another.");
    String raw = "rb_" + Accounts.secret();
    var token = new AgentTokenEntity(UUID.randomUUID());
    token.setUserId(actor.id());
    token.setOrganizationId(org);
    token.setName(name.strip());
    token.setTokenHash(SecurityConfig.digest(raw));
    token.setWriteEnabled(write);
    token.setExpiresAt(Instant.now().plus(7, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MICROS));
    data.tokens().persist(token);
    return new TokenGrant(raw, details(token, Instant.now()));
  }

  @Transactional
  public boolean revoke(Actor actor, UUID id) {
    access.session(actor);
    data.tokens()
        .findById(id)
        .filter(t -> t.getUserId().equals(actor.id()))
        .ifPresent(t -> t.setRevoked(true));
    return true;
  }
}
