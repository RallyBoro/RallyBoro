package org.rallyboro.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

@Embeddable
public record RsvpRules(
    @Column(name = "rsvp_enabled") boolean enabled,
    @Column(name = "rsvp_guests") boolean allowGuests,
    @Column(name = "rsvp_guest_limit") Integer guestLimit,
    @Column(name = "rsvp_capacity") Integer capacity) {
  public static final RsvpRules OFF = new RsvpRules(false, false, null, null);
}
