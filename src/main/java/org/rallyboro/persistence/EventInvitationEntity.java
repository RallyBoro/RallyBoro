package org.rallyboro.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "event_invitation")
public class EventInvitationEntity {
  @Id
  @Column(name = "id")
  private UUID id;

  @Column(name = "created_by")
  private UUID createdBy;

  private Boolean transferredSeriesAccess;

  public void transfer(boolean seriesAccess) {
    transferredSeriesAccess = seriesAccess;
  }

  public Boolean getTransferredSeriesAccess() {
    return transferredSeriesAccess;
  }

  @Column(name = "token_hash", length = 64)
  private String tokenHash;

  @Column(name = "event_id")
  private UUID eventId;

  @Column(name = "expires_at")
  private Instant expiresAt;

  @Column(name = "allow_guests")
  private boolean allowGuests;

  @Column(name = "reusable")
  private boolean reusable;

  public boolean isReusable() {
    return reusable;
  }

  public void setReusable(boolean reusable) {
    this.reusable = reusable;
  }

  @Column(name = "revoked")
  private boolean revoked;

  @Column(name = "accepted_by")
  private UUID acceptedBy;

  @Column(name = "created_at")
  private Instant createdAt = Instant.now();

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "event_id", insertable = false, updatable = false)
  private EventEntity event;

  protected EventInvitationEntity() {}

  public EventInvitationEntity(UUID id) {
    this.id = id;
  }

  public UUID getId() {
    return id;
  }

  public UUID getCreatedBy() {
    return createdBy;
  }

  public void setCreatedBy(UUID createdBy) {
    this.createdBy = createdBy;
  }

  public String getTokenHash() {
    return tokenHash;
  }

  public void setTokenHash(String tokenHash) {
    this.tokenHash = tokenHash;
  }

  public UUID getEventId() {
    return eventId;
  }

  public void setEventId(UUID eventId) {
    this.eventId = eventId;
  }

  public Instant getExpiresAt() {
    return expiresAt;
  }

  public void setExpiresAt(Instant expiresAt) {
    this.expiresAt = expiresAt;
  }

  public boolean isAllowGuests() {
    return allowGuests;
  }

  public void setAllowGuests(boolean allowGuests) {
    this.allowGuests = allowGuests;
  }

  public boolean isRevoked() {
    return revoked;
  }

  public void setRevoked(boolean revoked) {
    this.revoked = revoked;
  }

  public UUID getAcceptedBy() {
    return acceptedBy;
  }

  public void setAcceptedBy(UUID acceptedBy) {
    this.acceptedBy = acceptedBy;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(Instant createdAt) {
    this.createdAt = createdAt;
  }

  public EventEntity getEvent() {
    return event;
  }
}
