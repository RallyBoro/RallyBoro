package org.rallyboro.persistence;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "supply_commitment")
public class CommitmentEntity {
  private UUID responseId;

  public UUID getResponseId() {
    return responseId;
  }

  public void requestResponse() {
    responseId = UUID.randomUUID();
  }

  public void reconfirm() {
    responseId = null;
  }

  private boolean cancelled;

  public void cancel() {
    responseId = null;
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

  public void transfer(UUID account) {
    userId = account;
  }

  public boolean isCancelled() {
    return cancelled;
  }

  public UUID getUserId() {
    return userId;
  }

  public int getQuantity() {
    return quantity;
  }

  public void setQuantity(int value) {
    if (responseId != null && quantity != value) {
      requestResponse();
    }
    quantity = value;
  }
}
