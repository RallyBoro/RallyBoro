package org.rallyboro.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "agent_token")
public class AgentTokenEntity {
  @Id
  @Column(name = "id")
  private UUID id;

  @Column(name = "user_id")
  private UUID userId;

  @Column(name = "organization_id")
  private UUID organizationId;

  @Column(name = "name", length = 80)
  private String name;

  @Column(name = "token_hash", length = 64)
  private String tokenHash;

  @Column(name = "write_enabled")
  private boolean writeEnabled;

  @Column(name = "expires_at")
  private Instant expiresAt;

  @Column(name = "revoked")
  private boolean revoked;

  private Instant revokedAt;

  @Column(name = "last_used_at")
  private Instant lastUsedAt;

  public Instant getLastUsedAt() {
    return lastUsedAt;
  }

  public void markUsed(Instant now) {
    lastUsedAt = now;
  }

  protected AgentTokenEntity() {}

  public AgentTokenEntity(UUID id) {
    this.id = id;
  }

  public UUID getId() {
    return id;
  }

  public UUID getUserId() {
    return userId;
  }

  public void setUserId(UUID userId) {
    this.userId = userId;
  }

  public UUID getOrganizationId() {
    return organizationId;
  }

  public void setOrganizationId(UUID organizationId) {
    this.organizationId = organizationId;
  }

  public String getName() {
    return name;
  }

  public void setName(String name) {
    this.name = name;
  }

  public String getTokenHash() {
    return tokenHash;
  }

  public void setTokenHash(String tokenHash) {
    this.tokenHash = tokenHash;
  }

  public boolean isWriteEnabled() {
    return writeEnabled;
  }

  public void setWriteEnabled(boolean writeEnabled) {
    this.writeEnabled = writeEnabled;
  }

  public boolean expiredAt(Instant now) {
    return expiresAt != null && !expiresAt.isAfter(now);
  }

  public Instant getExpiresAt() {
    return expiresAt;
  }

  public void setExpiresAt(Instant expiresAt) {
    this.expiresAt = expiresAt;
  }

  public boolean isRevoked() {
    return revoked;
  }

  public void setRevoked(boolean revoked) {
    if (this.revoked != revoked) {
      revokedAt = revoked ? Instant.now() : null;
    }
    this.revoked = revoked;
  }
}
