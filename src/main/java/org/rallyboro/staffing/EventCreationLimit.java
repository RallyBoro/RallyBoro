package org.rallyboro.staffing;

import java.util.UUID;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.security.MinuteLimit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
final class EventCreationLimit {
  private final int eventsPerMinute;
  private final MinuteLimit attempts = new MinuteLimit();

  EventCreationLimit(@Value("${rallyboro.event-creations-per-minute:60}") int eventsPerMinute) {
    if (eventsPerMinute < 1) {
      throw new IllegalArgumentException("Event creations per minute must be positive.");
    }
    this.eventsPerMinute = eventsPerMinute;
  }

  void reserve(UUID organizer, int occurrences) {
    // A single valid annual template can exceed the entire allowance. Admit it only in an unused window.
    int cost = Math.min(occurrences, eventsPerMinute);
    if (!attempts.allow(organizer.toString(), eventsPerMinute, cost)) {
      throw new DomainException(DomainErrorCode.LIMIT_EXCEEDED, "Too many new events. Try again in a minute.");
    }
  }
}
