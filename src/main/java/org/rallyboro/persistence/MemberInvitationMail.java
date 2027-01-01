package org.rallyboro.persistence;

import jakarta.persistence.Entity;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Entity
public class MemberInvitationMail extends MailAttempt {
  private UUID organizationId;
  private UUID senderId;
  private UUID userId;
  private UUID consent;
  private UUID seriesId;
  private UUID[] eventIds;
  private Instant reservedAt;

  protected MemberInvitationMail() {}

  public MemberInvitationMail(UUID sender, MembershipEntity member, UUID series, List<UUID> events, Instant now) {
    super(UUID.randomUUID(), true);
    senderId = sender;
    organizationId = member.getId().getOrganizationId();
    userId = member.getId().getUserId();
    consent = member.getInvitationConsent();
    seriesId = series;
    reserve(events, now);
  }

  public void reserve(List<UUID> events, Instant now) {
    eventIds = events.toArray(UUID[]::new);
    reservedAt = now;
  }

  public UUID getOrganizationId() {
    return organizationId;
  }

  public UUID getUserId() {
    return userId;
  }

  public UUID getSenderId() {
    return senderId;
  }

  public UUID getConsent() {
    return consent;
  }

  public UUID getSeriesId() {
    return seriesId;
  }

  public List<UUID> getEventIds() {
    return List.of(eventIds);
  }
}
