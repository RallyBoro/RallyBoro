package org.rallyboro.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "system_admin_audit")
public class SystemAdminAuditEntity {
  @Id @GeneratedValue private UUID id;
  private UUID organizationId;
  private UUID actorId;
  @Column(length = 50) private String action;
  private Instant createdAt;

  protected SystemAdminAuditEntity() {}

  public SystemAdminAuditEntity(UUID organizationId, UUID actorId) {
    this.organizationId = organizationId;
    this.actorId = actorId;
    this.action = "ORGANIZATION_REVIEWED";
    this.createdAt = Instant.now();
  }

  public UUID getId() { return id; }
  public UUID getActorId() { return actorId; }
  public String getAction() { return action; }
  public Instant getCreatedAt() { return createdAt; }
}
