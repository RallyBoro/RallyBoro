package org.rallyboro.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "event_series")
public class EventSeriesEntity {
  @Id private UUID id;

  @Column(name = "organization_id")
  private UUID organizationId;

  @Column(length = 120)
  private String title;

  protected EventSeriesEntity() {}

  public EventSeriesEntity(UUID organizationId) {
    this.id = UUID.randomUUID();
    this.organizationId = organizationId;
  }

  public void setOrganizationId(UUID organizationId) {
    this.organizationId = organizationId;
  }

  public UUID getId() {
    return id;
  }

  public String getTitle() {
    return title;
  }

  public void setTitle(String title) {
    this.title = title;
  }
}
