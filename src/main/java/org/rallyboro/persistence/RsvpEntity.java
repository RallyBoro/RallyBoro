package org.rallyboro.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "event_rsvp")
public class RsvpEntity {
  public enum Answer {
    ATTENDING,
    MAYBE,
    DECLINED
  }

  @Id private UUID id;

  @Column(name = "event_id")
  private UUID eventId;

  private UUID userId;

  @Enumerated(EnumType.STRING)
  @Column(length = 16)
  private Answer answer;

  private int guests;
  private boolean awaiting;
  private UUID version;
  private Instant updatedAt;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "event_id", insertable = false, updatable = false)
  private EventEntity event;

  protected RsvpEntity() {}

  public RsvpEntity(UUID eventId, UUID userId, Answer answer, int guests) {
    id = UUID.randomUUID();
    this.eventId = eventId;
    this.userId = userId;
    respond(answer, guests);
  }

  private void changed() {
    version = UUID.randomUUID();
    updatedAt = Instant.now();
  }

  public void respond(Answer answer, int guests) {
    this.answer = answer;
    this.guests = guests;
    awaiting = false;
    changed();
  }

  public void reconfirm() {
    awaiting = true;
    changed();
  }

  public void transfer(UUID account) {
    userId = account;
    changed();
  }

  public int attending() {
    return answer == Answer.ATTENDING ? 1 + guests : 0;
  }

  public UUID getId() {
    return id;
  }

  public UUID getUserId() {
    return userId;
  }

  public UUID getEventId() {
    return eventId;
  }

  public EventEntity getEvent() {
    return event;
  }

  public Answer getAnswer() {
    return answer;
  }

  public int getGuests() {
    return guests;
  }

  public UUID getVersion() {
    return version;
  }

  public boolean isAwaiting() {
    return awaiting;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }
}
