package org.rallyboro.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "job")
public class JobEntity {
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

  @Column(name = "event_id")
  private UUID eventId;

  @Column(name = "name", length = 120)
  private String name;

  @Column(name = "description", length = 1000)
  private String description = "";

  @Column(name = "eligibility", length = 1000)
  private String eligibility = "";

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "event_id", insertable = false, updatable = false)
  private EventEntity event;

  protected JobEntity() {}

  public JobEntity(UUID id) {
    this.id = id;
  }

  public UUID getId() {
    return id;
  }

  public UUID getEventId() {
    return eventId;
  }

  public void setEventId(UUID eventId) {
    this.eventId = eventId;
  }

  public String getName() {
    return name;
  }

  public void setName(String name) {
    this.name = name;
  }

  public String getDescription() {
    return description;
  }

  public void setDescription(String description) {
    this.description = description;
  }

  public String getEligibility() {
    return eligibility;
  }

  public void setEligibility(String eligibility) {
    this.eligibility = eligibility;
  }

  public EventEntity getEvent() {
    return event;
  }
}
