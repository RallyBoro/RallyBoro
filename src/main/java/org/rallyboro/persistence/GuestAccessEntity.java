package org.rallyboro.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "guest_access")
public class GuestAccessEntity {
  @Id
  @Column(name = "user_id")
  private UUID userId;

  @Column(name = "event_id")
  private UUID eventId;

  @Column(name = "token_hash", length = 64)
  private String tokenHash;

  @Column(name = "created_at")
  private Instant createdAt = Instant.now();

  @Column(name = "email_tag", length = 64)
  private String emailTag;

  @Column(name = "expires_at")
  private Instant expiresAt;

  private boolean anonymized;

  public boolean isAnonymized() {
    return anonymized;
  }

  public void anonymize() {
    anonymized = true;
    managed = false;
    managedSeries = false;
    revokeClaim();
    emailTag = null;
    expiresAt = null;
  }

  private boolean converted;
  private boolean managed;
  private boolean managedSeries;

  @Column(length = 64)
  private String claimHash;

  private UUID claimIssuer;
  private UUID claimEvent;
  private Instant claimExpires;

  public void manage(boolean series) {
    managed = true;
    managedSeries = series;
  }

  public boolean isManaged() {
    return managed;
  }

  public boolean isManagedSeries() {
    return managedSeries;
  }

  public UUID getClaimIssuer() {
    return claimIssuer;
  }

  public UUID getClaimEvent() {
    return claimEvent;
  }

  public void issueClaim(String hash, UUID issuer, UUID event, Instant expires) {
    claimHash = hash;
    claimIssuer = issuer;
    claimEvent = event;
    claimExpires = expires;
  }

  public boolean canClaim(String hash) {
    return managed && hash.equals(claimHash) && claimExpires.isAfter(Instant.now());
  }

  public void revokeClaim() {
    claimHash = null;
    claimIssuer = null;
    claimEvent = null;
    claimExpires = null;
  }

  public void claim(String hash) {
    tokenHash = hash;
    managed = false;
    managedSeries = false;
    revokeClaim();
  }

  public boolean isConverted() {
    return converted;
  }

  public void retire() {
    converted = true;
    emailTag = null;
    expiresAt = null;
  }

  public void verifyEmail(String tag) {
    emailTag = tag;
    renew(tokenHash);
  }

  public void renew(String hash) {
    tokenHash = hash;
    expiresAt = Instant.now().plusSeconds(86400);
  }

  public boolean matchesEmail(String tag) {
    return tag.equals(emailTag);
  }

  public boolean isEmailVerified() {
    return emailTag != null;
  }

  public boolean isExpired() {
    return anonymized || managed || converted || (expiresAt != null && !expiresAt.isAfter(Instant.now()));
  }

  protected GuestAccessEntity() {}

  public GuestAccessEntity(UUID userId, UUID eventId, String tokenHash) {
    this.userId = userId;
    this.eventId = eventId;
    this.tokenHash = tokenHash;
  }

  public UUID getUserId() {
    return userId;
  }

  public UUID getEventId() {
    return eventId;
  }

  public String getTokenHash() {
    return tokenHash;
  }
}
