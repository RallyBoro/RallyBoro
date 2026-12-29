package org.rallyboro.persistence;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "supply_request")
public class SupplyEntity {
  @Id private UUID id;
  private UUID eventId;
  private UUID itemKey;
  private String name;
  private String description;
  private boolean durable;
  private int quantity;
  private int revision;

  protected SupplyEntity() {}

  public SupplyEntity(UUID eventId, UUID key, String name, String description, boolean durable, int quantity) {
    this.id = UUID.randomUUID();
    this.eventId = eventId;
    this.itemKey = key;
    this.name = name;
    this.description = description;
    this.durable = durable;
    this.quantity = quantity;
  }

  public SupplyEntity copy(UUID target) {
    return new SupplyEntity(target, itemKey, name, description, durable, quantity);
  }

  public void revise(String name, String description, boolean durable, int quantity) {
    this.name = name;
    this.description = description;
    this.durable = durable;
    this.quantity = quantity;
    revision++;
  }

  public UUID getId() {
    return id;
  }

  public UUID getEventId() {
    return eventId;
  }

  public UUID getItemKey() {
    return itemKey;
  }

  public String getName() {
    return name;
  }

  public String getDescription() {
    return description;
  }

  public boolean isDurable() {
    return durable;
  }

  public int getQuantity() {
    return quantity;
  }

  public int getRevision() {
    return revision;
  }
}
