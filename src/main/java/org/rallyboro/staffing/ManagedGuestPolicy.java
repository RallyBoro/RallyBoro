package org.rallyboro.staffing;

import java.util.UUID;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.persistence.GuestAccessEntity;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class ManagedGuestPolicy {
  private final Access access;
  private final boolean enabled;

  public ManagedGuestPolicy(Access access, @Value("${rallyboro.managed-guests-enabled:false}") boolean enabled) {
    this.access = access;
    this.enabled = enabled;
  }

  public boolean enabled() {
    return enabled;
  }

  void requireEnabled() {
    DomainException.require(enabled, DomainErrorCode.FEATURE_DISABLED, "Organizer-managed guests are disabled.");
  }

  boolean canIssue(Actor actor, GuestAccessEntity guest, UUID event, UUID organization) {
    return enabled
        && guest != null
        && guest.isManaged()
        && !actor.agent()
        && access.manageEvent(actor, event, organization)
        && (guest.isManagedSeries() ? access.organizer(actor, organization) : guest.getEventId().equals(event));
  }
}
