package org.rallyboro.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.rallyboro.domain.PaymentAttemptStatus;

@Entity
@Table(name = "payment_attempt")
public class PaymentAttemptEntity {
  @Id private UUID id;
  private UUID purchaseId;

  @Column(length = 30)
  private String provider;

  @Column(length = 255)
  private String transactionId;

  @Column(length = 255)
  private String checkoutId;

  @Column(length = 255)
  private String reversalId;

  private Instant reversedAt;
  private int expectedCents;
  private Integer collectedCents;

  @Column(length = 3)
  private String currency;

  @Column(length = 20)
  @Enumerated(EnumType.STRING)
  private PaymentAttemptStatus status;

  private Instant createdAt;
  private Instant settledAt;

  @Column(length = 500)
  private String failureReason;

  protected PaymentAttemptEntity() {}

  public PaymentAttemptEntity(UUID purchaseId, String provider, int expectedCents, String currency, Instant createdAt) {
    this.id = UUID.randomUUID();
    this.purchaseId = purchaseId;
    this.provider = provider;
    this.expectedCents = expectedCents;
    this.createdAt = createdAt;
    this.currency = currency;
    this.status = PaymentAttemptStatus.PENDING;
  }

  public String getCheckoutId() {
    return checkoutId;
  }

  public void attachCheckout(String reference) {
    checkoutId = reference;
  }

  public String getReversalId() {
    return reversalId;
  }

  public void reverse(String reference, Instant time) {
    reversalId = reference;
    reversedAt = time;
  }

  public void fail(String reason) {
    status = PaymentAttemptStatus.FAILED;
    failureReason = reason;
  }

  public void settle(String reference, int cents, Instant time, boolean duplicate) {
    transactionId = reference;
    collectedCents = cents;
    settledAt = time;
    status = duplicate ? PaymentAttemptStatus.DUPLICATE : PaymentAttemptStatus.SETTLED;
  }

  public UUID getId() {
    return id;
  }

  public UUID getPurchaseId() {
    return purchaseId;
  }

  public String getProvider() {
    return provider;
  }

  public String getTransactionId() {
    return transactionId;
  }

  public int getExpectedCents() {
    return expectedCents;
  }

  public Integer getCollectedCents() {
    return collectedCents;
  }

  public String getCurrency() {
    return currency;
  }

  public PaymentAttemptStatus getStatus() {
    return status;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getSettledAt() {
    return settledAt;
  }

  public String getFailureReason() {
    return failureReason;
  }
}
