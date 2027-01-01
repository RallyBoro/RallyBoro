package org.rallyboro.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.rallyboro.domain.AccessAuditAction;

@Entity
@Table(name = "access_audit")
public class AccessAuditEntity {
  @Id
  @Column(name = "id")
  private UUID id;

  @Column(name = "organization_id")
  private UUID organizationId;

  @Column(name = "actor_id")
  private UUID actorId;

  @Column(name = "action", length = 50)
  @Enumerated(EnumType.STRING)
  private AccessAuditAction action;

  @Column(name = "target_id")
  private UUID targetId;

  @Column(name = "created_at")
  private Instant createdAt = Instant.now();

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "actor_id", insertable = false, updatable = false)
  private UserEntity actor;

  private Integer recipientCount;

  public Integer getRecipientCount() {
    return recipientCount;
  }

  public void setRecipientCount(int count) {
    recipientCount = count;
  }

  protected AccessAuditEntity() {}

  public AccessAuditEntity(UUID organizationId, UUID actorId, AccessAuditAction action, UUID targetId) {
    this.id = UUID.randomUUID();
    this.organizationId = organizationId;
    this.actorId = actorId;
    this.action = action;
    this.targetId = targetId;
  }

  public UUID getId() {
    return id;
  }

  public UUID getOrganizationId() {
    return organizationId;
  }

  public UUID getActorId() {
    return actorId;
  }

  public AccessAuditAction getAction() {
    return action;
  }

  public UUID getTargetId() {
    return targetId;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public UserEntity getActor() {
    return actor;
  }
}
