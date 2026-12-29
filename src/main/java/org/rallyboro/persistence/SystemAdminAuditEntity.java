package org.rallyboro.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.rallyboro.domain.SystemAdminAuditAction;

@Entity
@Immutable
@Table(name = "system_admin_audit")
public class SystemAdminAuditEntity {
  @Id @GeneratedValue private UUID id;
  private UUID organizationId;
  private UUID actorId;

  @Column(length = 50)
  @Enumerated(EnumType.STRING)
  private SystemAdminAuditAction action;

  private Instant createdAt;

  @Column(length = 500)
  private String reason;

  private Integer quantity;

  public SystemAdminAuditEntity(
      UUID organizationId, UUID actorId, SystemAdminAuditAction action, int quantity, String reason) {
    this(organizationId, actorId);
    this.action = action;
    this.quantity = quantity;
    this.reason = reason;
  }

  public String getReason() {
    return reason;
  }

  public Integer getQuantity() {
    return quantity;
  }

  protected SystemAdminAuditEntity() {}

  public SystemAdminAuditEntity(UUID organizationId, UUID actorId) {
    this.organizationId = organizationId;
    this.actorId = actorId;
    this.action = SystemAdminAuditAction.ORGANIZATION_REVIEWED;
    this.createdAt = Instant.now();
  }

  public UUID getId() {
    return id;
  }

  public UUID getActorId() {
    return actorId;
  }

  public SystemAdminAuditAction getAction() {
    return action;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
