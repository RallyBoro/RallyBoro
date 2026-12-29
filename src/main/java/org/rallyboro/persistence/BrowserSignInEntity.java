package org.rallyboro.persistence;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "browser_sign_in")
public class BrowserSignInEntity {
  @Id private String tokenHash;
  private UUID userId;
  private int authVersion;
  private UUID linkId;
  private Instant signedInAt;
  private Instant renewedAt;

  protected BrowserSignInEntity() {}

  public BrowserSignInEntity(String tokenHash, UUID userId, int authVersion, UUID linkId) {
    this.tokenHash = tokenHash;
    this.userId = userId;
    this.authVersion = authVersion;
    this.linkId = linkId;
    this.signedInAt = this.renewedAt = Instant.now();
  }

  public UUID getUserId() {
    return userId;
  }

  public int getAuthVersion() {
    return authVersion;
  }

  public UUID getLinkId() {
    return linkId;
  }

  public Instant getSignedInAt() {
    return signedInAt;
  }

  public Instant getRenewedAt() {
    return renewedAt;
  }

  public void renew(Instant now) {
    renewedAt = now;
  }
}
