package org.rallyboro.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import java.time.Instant;
import java.util.UUID;

@Entity
public class CancellationNotice extends MailAttempt {
  private boolean scheduleChange;

  public boolean isScheduleChange() {
    return scheduleChange;
  }

  public static CancellationNotice change(
      UUID operation, UUID user, UUID organization, Instant now, String details, boolean send) {
    var notice = new CancellationNotice(operation, user, organization, now, details, null, send);
    notice.scheduleChange = true;
    return notice;
  }

  private UUID operationId;
  private UUID userId;
  private UUID organizationId;
  private Instant createdAt;

  @Column(columnDefinition = "text")
  private String details;

  @Column(length = 500)
  private String reason;

  protected CancellationNotice() {}

  public CancellationNotice(
      UUID operation, UUID user, UUID organization, Instant now, String details, String reason, boolean send) {
    super(UUID.randomUUID(), send);
    operationId = operation;
    userId = user;
    organizationId = organization;
    createdAt = now;
    this.details = details;
    this.reason = reason;
  }

  public UUID getUserId() {
    return userId;
  }

  public String getDetails() {
    return details;
  }

  public String getReason() {
    return reason;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
