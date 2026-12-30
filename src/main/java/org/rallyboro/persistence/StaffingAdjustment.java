package org.rallyboro.persistence;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
public class StaffingAdjustment {
  @Id private UUID id;
  private UUID operationId;
  private UUID actorId;
  private UUID eventId;
  private UUID userId;
  private Instant createdAt;
  private UUID shiftId;
  private UUID supplyId;
  private UUID originalId;
  private UUID replacementId;
  private int previousQuantity;
  private int retainedQuantity;
  private int previousCapacity;
  private int newCapacity;

  protected StaffingAdjustment() {}

  public StaffingAdjustment(
      UUID operationId,
      UUID actorId,
      UUID eventId,
      UUID userId,
      Instant createdAt,
      UUID shiftId,
      UUID supplyId,
      UUID originalId,
      UUID replacementId,
      int previousQuantity,
      int retainedQuantity,
      int previousCapacity,
      int newCapacity) {
    id = UUID.randomUUID();
    this.operationId = operationId;
    this.actorId = actorId;
    this.eventId = eventId;
    this.userId = userId;
    this.createdAt = createdAt;
    this.shiftId = shiftId;
    this.supplyId = supplyId;
    this.originalId = originalId;
    this.replacementId = replacementId;
    this.previousQuantity = previousQuantity;
    this.retainedQuantity = retainedQuantity;
    this.previousCapacity = previousCapacity;
    this.newCapacity = newCapacity;
  }
}
