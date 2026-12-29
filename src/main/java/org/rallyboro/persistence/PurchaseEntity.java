package org.rallyboro.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.rallyboro.domain.PurchaseStatus;

@Entity
@Table(name = "purchase")
public class PurchaseEntity {
  @Id private UUID id;
  private UUID organizationId;
  private UUID purchaserId;

  @Column(length = 20)
  private String productType;

  private int quantity;
  private int amountCents;

  @Column(length = 3)
  private String currency;

  private Integer taxCents;

  @Column(length = 20)
  @Enumerated(EnumType.STRING)
  private PurchaseStatus status;

  private Instant createdAt;
  private Instant completedAt;

  protected PurchaseEntity() {}

  public PurchaseEntity(
      UUID organizationId,
      UUID purchaserId,
      String productType,
      int quantity,
      int amountCents,
      String currency,
      Integer taxCents,
      Instant createdAt) {
    this.id = UUID.randomUUID();
    this.organizationId = organizationId;
    this.purchaserId = purchaserId;
    this.productType = productType;
    this.quantity = quantity;
    this.amountCents = amountCents;
    this.taxCents = taxCents;
    this.createdAt = createdAt;
    this.currency = currency;
    this.status = PurchaseStatus.PENDING;
  }

  public void complete(Instant time) {
    status = PurchaseStatus.COMPLETED;
    completedAt = time;
  }

  public UUID getId() {
    return id;
  }

  public UUID getOrganizationId() {
    return organizationId;
  }

  public UUID getPurchaserId() {
    return purchaserId;
  }

  public String getProductType() {
    return productType;
  }

  public int getQuantity() {
    return quantity;
  }

  public int getAmountCents() {
    return amountCents;
  }

  public String getCurrency() {
    return currency;
  }

  public Integer getTaxCents() {
    return taxCents;
  }

  public PurchaseStatus getStatus() {
    return status;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getCompletedAt() {
    return completedAt;
  }
}
