package org.rallyboro.persistence;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.util.UUID;

@Entity
public class PushDevice {
  @Id private UUID id;
  private UUID userId;
  private String browserHash;
  private String guestHash;
  private String endpointHash;
  private byte[] sealedEndpoint;

  protected PushDevice() {}

  public PushDevice(UUID userId, String browserHash, String guestHash, String endpointHash, byte[] sealedEndpoint) {
    this.id = UUID.randomUUID();
    this.userId = userId;
    this.browserHash = browserHash;
    this.guestHash = guestHash;
    this.endpointHash = endpointHash;
    this.sealedEndpoint = sealedEndpoint;
  }

  public UUID getId() {
    return id;
  }

  public UUID getUserId() {
    return userId;
  }

  public String getBrowserHash() {
    return browserHash;
  }

  public String getGuestHash() {
    return guestHash;
  }

  public byte[] getSealedEndpoint() {
    return sealedEndpoint;
  }
}
