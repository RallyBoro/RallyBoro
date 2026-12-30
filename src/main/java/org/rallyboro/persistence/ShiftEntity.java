package org.rallyboro.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "shift")
public class ShiftEntity {
  private Instant cancelledAt;
  private UUID cancelledBy;

  @Column(length = 500)
  private String cancellationReason;

  public boolean isCancelled() {
    return cancelledAt != null;
  }

  public void cancel(UUID actor, Instant now, String reason) {
    cancelledAt = now;
    cancelledBy = actor;
    cancellationReason = reason;
    advanceRevision();
  }

  @Embedded private QueueRules queueRules;

  public QueueRules getQueueRules() {
    return QueueRules.of(queueRules);
  }

  public void setQueueRules(QueueRules rules) {
    queueRules = rules;
  }

  @Column(name = "removed")
  private boolean removed;

  public boolean isRemoved() {
    return removed;
  }

  public void remove() {
    removed = true;
    advanceRevision();
  }

  @Column(name = "revision")
  private int revision;

  public int getRevision() {
    return revision;
  }

  public void advanceRevision() {
    revision++;
  }

  @Column(columnDefinition = "text")
  private String questions = "[]";

  public String getQuestions() {
    return questions;
  }

  public void setQuestions(String value) {
    questions = value;
  }

  @Id
  @Column(name = "id")
  private UUID id;

  @Column(name = "job_id")
  private UUID jobId;

  @Column(name = "starts_at")
  private Instant startsAt;

  @Column(name = "ends_at")
  private Instant endsAt;

  @Column(name = "capacity")
  private int capacity;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "job_id", insertable = false, updatable = false)
  private JobEntity job;

  protected ShiftEntity() {}

  public ShiftEntity(UUID id) {
    this.id = id;
  }

  public UUID getId() {
    return id;
  }

  public UUID getJobId() {
    return jobId;
  }

  public void setJobId(UUID jobId) {
    this.jobId = jobId;
  }

  public Instant getStartsAt() {
    return startsAt;
  }

  public void setStartsAt(Instant startsAt) {
    this.startsAt = startsAt;
  }

  public Instant getEndsAt() {
    return endsAt;
  }

  public void setEndsAt(Instant endsAt) {
    this.endsAt = endsAt;
  }

  public int getCapacity() {
    return capacity;
  }

  public void setCapacity(int capacity) {
    this.capacity = capacity;
  }

  public JobEntity getJob() {
    return job;
  }
}
