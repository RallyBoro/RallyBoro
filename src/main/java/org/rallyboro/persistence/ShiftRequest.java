package org.rallyboro.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import java.time.Instant;
import java.util.UUID;
import org.rallyboro.domain.QueueStatus;

@Entity
public class ShiftRequest {
  @Id private UUID id;

  @ManyToOne(fetch = FetchType.LAZY)
  private ShiftEntity shift;

  @ManyToOne(fetch = FetchType.LAZY)
  private UserEntity user;

  @Enumerated(EnumType.STRING)
  @Column(length = 16)
  private QueueStatus status;

  private Instant appliedAt;

  @Column(columnDefinition = "text")
  private String answers;

  private byte[] recipient;
  private UUID reviewedBy;
  private Instant reviewedAt;
  private UUID promotedBy;
  private Instant resolvedAt;
  private UUID registrationId;

  protected ShiftRequest() {}

  public ShiftRequest(ShiftEntity shift, UserEntity user, boolean review, String answers) {
    id = UUID.randomUUID();
    this.shift = shift;
    this.user = user;
    status = review ? QueueStatus.PENDING : QueueStatus.WAITLISTED;
    appliedAt = Instant.now();
    this.answers = answers;
  }

  public void transfer(UserEntity account) {
    user = account;
    recipient = null;
  }

  public UUID getRegistrationId() {
    return registrationId;
  }

  public UUID getId() {
    return id;
  }

  public ShiftEntity getShift() {
    return shift;
  }

  public UserEntity getUser() {
    return user;
  }

  public QueueStatus getStatus() {
    return status;
  }

  public Instant getAppliedAt() {
    return appliedAt;
  }

  public String getAnswers() {
    return answers;
  }

  public byte[] getRecipient() {
    return recipient;
  }

  public void setRecipient(byte[] encrypted) {
    recipient = encrypted;
  }

  public void decide(UUID reviewer, boolean approve) {
    reviewedBy = reviewer;
    reviewedAt = Instant.now();
    status = approve ? QueueStatus.WAITLISTED : QueueStatus.DECLINED;
    if (!approve) {
      resolvedAt = reviewedAt;
      recipient = null;
    }
  }

  public void cancel(Instant now) {
    status = QueueStatus.CANCELLED;
    resolvedAt = now;
    recipient = null;
  }

  public void withdraw() {
    status = QueueStatus.WITHDRAWN;
    resolvedAt = Instant.now();
    recipient = null;
  }

  public void confirm(UUID registration, UUID manager) {
    registrationId = registration;
    promotedBy = manager;
    status = QueueStatus.CONFIRMED;
    resolvedAt = Instant.now();
    if (manager != null) {
      recipient = null;
    }
  }
}
