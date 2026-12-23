package org.rallyboro.security;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.rallyboro.persistence.AgentTokenEntity;
import org.rallyboro.persistence.OffsetPage;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.staffing.DomainException;
import org.rallyboro.staffing.Models.AgentToken;
import org.rallyboro.staffing.Models.TokenGrant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class AgentTokens {
  private final PersistenceRepositories data;
  private final Access access;

  private final List<Integer> lifetimes;

  public List<Integer> lifetimes() {
    return lifetimes;
  }

  public AgentTokens(
      PersistenceRepositories data,
      Access access,
      @Value("${rallyboro.api-key-max-days:90}") int maxDays) {
    lifetimes = List.of(7, 30, 90, 365).stream().filter(days -> days <= maxDays).toList();
    if (lifetimes.isEmpty() || maxDays > 365)
      throw new IllegalArgumentException("API key maximum must be between 7 and 365 days.");
    this.data = data;
    this.access = access;
  }

  private AgentToken details(AgentTokenEntity token, Instant now) {
    return new AgentToken(
        token.getId(),
        token.getName(),
        token.getOrganizationId(),
        token.getOrganizationId() == null
            ? null
            : data.organizations().findById(token.getOrganizationId()).orElseThrow().getName(),
        token.isWriteEnabled(),
        token.getExpiresAt().toString(),
        token.getLastUsedAt() == null ? null : token.getLastUsedAt().toString(),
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

  @Transactional
  public Actor authenticate(String raw) {
    var token =
        data.tokens()
            .findByTokenHashAndRevokedFalseAndExpiresAtAfter(
                SecurityConfig.digest(raw), Instant.now())
            .orElse(null);
    if (token == null) return null;
    var actor =
        new Actor(token.getUserId(), token.getOrganizationId(), true, token.isWriteEnabled());
    if (!actor.personalKey() && !access.member(actor, token.getOrganizationId())) return null;
    // Coalesce activity writes and refresh under lock so a concurrent revocation always wins.
    var now = Instant.now();
    if (token.getLastUsedAt() == null || token.getLastUsedAt().isBefore(now.minusSeconds(60))) {
      var current = data.tokens().lockById(token.getId()).orElse(null);
      if (current == null || current.isRevoked() || !current.getExpiresAt().isAfter(now))
        return null;
      current.markUsed(now);
    }
    return actor;
  }

  @Transactional
  public TokenGrant create(Actor actor, UUID org, String name, boolean write) {
    return create(actor, org, name, write, 7);
  }

  @Transactional
  public TokenGrant create(Actor actor, UUID org, String name, boolean write, int days) {
    access.session(actor);
    if (!lifetimes.contains(days))
      throw new DomainException("INVALID_INPUT", "Choose an allowed API key lifetime.");
    // Membership removal locks the organization. Password changes and recovery lock the user.
    if (org != null)
      data.organizations()
          .lockById(org)
          .orElseThrow(() -> new DomainException("FORBIDDEN", "Organization unavailable."));
    var user = data.users().lockById(actor.id()).orElseThrow();
    if (actor.localVersion() != null && actor.localVersion() != user.getAuthVersion())
      throw new DomainException("UNAUTHENTICATED", "Please sign in again.");
    if (org != null && !access.member(actor, org)) Access.denied();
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
    token.setExpiresAt(Instant.now().plus(days, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MICROS));
    data.tokens().persist(token);
    return new TokenGrant(raw, details(token, Instant.now()));
  }

  @Transactional
  public boolean revoke(Actor actor, UUID id) {
    access.session(actor);
    data.tokens()
        .lockById(id)
        .filter(t -> t.getUserId().equals(actor.id()))
        .ifPresent(t -> t.setRevoked(true));
    return true;
  }
}
