package org.whitesborobandboosters.rallyboro.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "event_link_claim")
public class EventLinkClaimEntity {
  @Id private UUID id;

  @Column(name = "invitation_id")
  private UUID invitationId;

  @Column(name = "user_id")
  private UUID userId;

  protected EventLinkClaimEntity() {}

  public EventLinkClaimEntity(UUID invitationId, UUID userId) {
    this.id = UUID.randomUUID();
    this.invitationId = invitationId;
    this.userId = userId;
  }
}
