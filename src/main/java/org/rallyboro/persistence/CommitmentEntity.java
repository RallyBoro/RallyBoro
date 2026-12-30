package org.rallyboro.persistence;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "supply_commitment")
public class CommitmentEntity {
  private boolean cancelled;

  public void cancel() {
    cancelled = true;
  }

  @Id private UUID id;
  private UUID requestId;
  private UUID userId;
  private int quantity;

  protected CommitmentEntity() {}

  public CommitmentEntity(UUID requestId, UUID userId, int quantity) {
    this.id = UUID.randomUUID();
    this.requestId = requestId;
    this.userId = userId;
    this.quantity = quantity;
  }

  public UUID getId() {
    return id;
  }

  public UUID getRequestId() {
    return requestId;
  }

  public UUID getUserId() {
    return userId;
  }

  public int getQuantity() {
    return quantity;
  }

  public void setQuantity(int value) {
    quantity = value;
  }
}
