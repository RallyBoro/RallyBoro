package org.rallyboro.persistence;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.time.Instant;
import java.util.UUID;

@Entity
public class GuestConversion {
  @Id private UUID guestId;
  private UUID accountId;
  private String guestName;
  private Instant convertedAt;

  protected GuestConversion() {}

  public UUID getGuestId() {
    return guestId;
  }

  public void redactName() {
    guestName = "Former guest";
  }

  public GuestConversion(UUID guestId, UUID accountId, String guestName) {
    this.guestId = guestId;
    this.accountId = accountId;
    this.guestName = guestName;
    this.convertedAt = Instant.now();
  }
}
