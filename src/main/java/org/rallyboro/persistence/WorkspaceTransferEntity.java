package org.rallyboro.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "workspace_transfer")
public class WorkspaceTransferEntity {
  public enum Kind {
    EVENT,
    CREDITS,
    PASS,
    TEMPLATE
  }

  @Id private UUID id;
  private UUID sourceId;
  private UUID destinationId;
  private UUID actorId;
  private Instant createdAt;

  @Enumerated(EnumType.STRING)
  @Column(length = 20)
  private Kind kind;

  private UUID[] eventIds;
  private UUID templateId;
  private UUID copyId;

  protected WorkspaceTransferEntity() {}

  public WorkspaceTransferEntity(
      UUID id,
      UUID source,
      UUID destination,
      UUID actor,
      Instant time,
      Kind kind,
      UUID[] events,
      UUID template,
      UUID copy) {
    this.id = id;
    sourceId = source;
    destinationId = destination;
    actorId = actor;
    createdAt = time;
    this.kind = kind;
    eventIds = events;
    templateId = template;
    copyId = copy;
  }
}
