package org.rallyboro.persistence;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "credit_ledger")
public class CreditLedgerEntity {
  @Id private UUID id;
  private UUID organizationId;
  private UUID actorId;
  private Instant createdAt;
  private int delta;
  private UUID purchaseId;
  private UUID grantId;
  private UUID eventId;
  private UUID transferId;

  public static CreditLedgerEntity transfer(UUID workspace, UUID actor, Instant now, int delta, UUID transfer) {
    var entry = new CreditLedgerEntity(workspace, actor, now, delta, null, null, null);
    entry.transferId = transfer;
    return entry;
  }

  protected CreditLedgerEntity() {}

  public CreditLedgerEntity(
      UUID organizationId, UUID actorId, Instant createdAt, int delta, UUID purchaseId, UUID grantId, UUID eventId) {
    this.id = UUID.randomUUID();
    this.organizationId = organizationId;
    this.actorId = actorId;
    this.createdAt = createdAt;
    this.delta = delta;
    this.purchaseId = purchaseId;
    this.grantId = grantId;
    this.eventId = eventId;
  }
}
