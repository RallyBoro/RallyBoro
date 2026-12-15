package org.whitesborobandboosters.rallyboro.persistence;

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
