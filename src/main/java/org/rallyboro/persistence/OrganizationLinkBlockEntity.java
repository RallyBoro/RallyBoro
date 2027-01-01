package org.rallyboro.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "organization_link_block")
public class OrganizationLinkBlockEntity {
  @Id private UUID id;

  @Column(name = "invitation_id")
  private UUID invitationId;

  @Column(name = "user_id")
  private UUID userId;

  protected OrganizationLinkBlockEntity() {}

  public OrganizationLinkBlockEntity(UUID invitationId, UUID userId) {
    this.id = UUID.randomUUID();
    this.invitationId = invitationId;
    this.userId = userId;
  }
}
