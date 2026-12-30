package org.rallyboro.persistence;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Entity
public class PushDelivery {
  private static final int MAX_ATTEMPTS = 5;
  private static final Duration LIFETIME = Duration.ofHours(6);
  @Id private UUID id;
  private UUID operationId;
  private UUID deviceId;
  private UUID eventId;
  private Instant dueAt;
  private Instant expiresAt;
  private int attempts;

  protected PushDelivery() {}

  public PushDelivery(UUID operation, UUID device, UUID event) {
    id = UUID.randomUUID();
    operationId = operation;
    deviceId = device;
    eventId = event;
    dueAt = Instant.now();
    expiresAt = dueAt.plus(LIFETIME);
  }

  public UUID getId() {
    return id;
  }

  public UUID getDeviceId() {
    return deviceId;
  }

  public UUID getEventId() {
    return eventId;
  }

  public boolean due() {
    return !dueAt.isAfter(Instant.now());
  }

  public boolean expired() {
    return attempts >= MAX_ATTEMPTS || !expiresAt.isAfter(Instant.now());
  }

  public int claim() {
    dueAt = Instant.now().plusSeconds(30L << attempts);
    return ++attempts;
  }

  public int getAttempts() {
    return attempts;
  }
}
