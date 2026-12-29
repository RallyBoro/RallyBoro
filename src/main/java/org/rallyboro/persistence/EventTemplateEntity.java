package org.rallyboro.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "event_template")
public class EventTemplateEntity {
  @Id private UUID id;
  private UUID organizationId;
  private String name;

  @Column(columnDefinition = "text")
  private String description;

  private int revision;

  @Column(columnDefinition = "text")
  private String snapshot;

  protected EventTemplateEntity() {}

  public EventTemplateEntity(UUID organizationId) {
    this.id = UUID.randomUUID();
    this.organizationId = organizationId;
  }

  public void revise(String name, String description, String snapshot) {
    this.name = name;
    this.description = description;
    this.snapshot = snapshot;
    revision++;
  }

  public UUID getId() {
    return id;
  }

  public UUID getOrganizationId() {
    return organizationId;
  }

  public String getName() {
    return name;
  }

  public String getDescription() {
    return description;
  }

  public int getRevision() {
    return revision;
  }

  public String getSnapshot() {
    return snapshot;
  }
}
