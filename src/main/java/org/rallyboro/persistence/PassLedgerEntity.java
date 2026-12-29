package org.rallyboro.persistence;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "pass_ledger")
public class PassLedgerEntity {
  @Id private UUID id;
  private UUID organizationId;
  private UUID actorId;
  private Instant createdAt;
  private int days;
  private Instant previousExpiration;
  private Instant newExpiration;
  private UUID purchaseId;
  private UUID grantId;

  protected PassLedgerEntity() {}

  public PassLedgerEntity(
      UUID organizationId,
      UUID actorId,
      Instant createdAt,
      int days,
      Instant previousExpiration,
      Instant newExpiration,
      UUID purchaseId,
      UUID grantId) {
    this.id = UUID.randomUUID();
    this.organizationId = organizationId;
    this.actorId = actorId;
    this.createdAt = createdAt;
    this.days = days;
    this.previousExpiration = previousExpiration;
    this.newExpiration = newExpiration;
    this.purchaseId = purchaseId;
    this.grantId = grantId;
  }
}
