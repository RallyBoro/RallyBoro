package org.rallyboro.persistence;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "event_attendee")
public class EventAttendeeEntity {
  @EmbeddedId private EventAttendeeId id;
  private boolean seriesSource;

  public boolean isSeriesSource() {
    return seriesSource;
  }

  public void enableSeries() {
    seriesSource = true;
  }

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "user_id", insertable = false, updatable = false)
  private UserEntity user;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "event_id", insertable = false, updatable = false)
  private EventEntity event;

  protected EventAttendeeEntity() {}

  public EventAttendeeEntity(EventAttendeeId id) {
    this.id = id;
  }

  public EventAttendeeId getId() {
    return id;
  }

  public UserEntity getUser() {
    return user;
  }

  public EventEntity getEvent() {
    return event;
  }
}
