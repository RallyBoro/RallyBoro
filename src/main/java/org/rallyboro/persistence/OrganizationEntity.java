package org.rallyboro.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "organization")
public class OrganizationEntity {
  @Id
  @Column(name = "id")
  private UUID id;

  @Column(name = "name", length = 120)
  private String name;

  @Column(updatable = false)
  private UUID personalOwnerId;

  public static OrganizationEntity personal(UserEntity owner) {
    var workspace = new OrganizationEntity(UUID.randomUUID());
    workspace.personalOwnerId = owner.getId();
    workspace.setName(owner.getDisplayName());
    return workspace;
  }

  public UUID getPersonalOwnerId() {
    return personalOwnerId;
  }

  private int eventCredits;
  private Instant passExpiresAt;

  public int getEventCredits() {
    return eventCredits;
  }

  public Instant getPassExpiresAt() {
    return passExpiresAt;
  }

  public void setEventCredits(int credits) {
    eventCredits = credits;
  }

  public void setPassExpiresAt(Instant expiration) {
    passExpiresAt = expiration;
  }

  protected OrganizationEntity() {}

  public OrganizationEntity(UUID id) {
    this.id = id;
  }

  public UUID getId() {
    return id;
  }

  public String getName() {
    return name;
  }

  public void setName(String name) {
    this.name = name;
  }
}
