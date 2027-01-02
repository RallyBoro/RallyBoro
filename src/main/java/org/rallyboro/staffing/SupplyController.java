package org.rallyboro.staffing;

import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.staffing.Supplies.Mine;
import org.rallyboro.staffing.Supplies.Request;
import org.rallyboro.staffing.Supplies.SupplyInput;
import org.rallyboro.staffing.Supplies.SupplySelection;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;

@Controller
public class SupplyController {
  private final Rsvps rsvps;
  private final Supplies supplies;
  private final Access access;
  private final Guests guests;

  public SupplyController(Rsvps rsvps, Supplies supplies, Access access, Guests guests) {
    this.rsvps = rsvps;
    this.supplies = supplies;
    this.access = access;
    this.guests = guests;
  }

  private Actor participant(Principal principal, String returnKey) {
    if (returnKey == null) {
      return access.actor(principal);
    }
    if (principal instanceof Authentication auth && auth.getPrincipal() instanceof Actor actor && actor.agent()) {
      Access.denied();
    }
    return guests.supplyActor(returnKey);
  }

  @QueryMapping
  public List<Rsvps.Upcoming> myRsvps(Principal principal) {
    return rsvps.mine(access.actor(principal));
  }

  @QueryMapping
  public Rsvps.Summary eventRsvps(Principal principal, @Argument UUID eventId, @Argument String returnKey) {
    return rsvps.summary(participant(principal, returnKey), eventId);
  }

  @MutationMapping
  public boolean respondRsvp(Principal principal, @Argument Rsvps.Input input, @Argument String returnKey) {
    if (returnKey != null && input.userId() != null) {
      Access.denied();
    }
    return rsvps.respond(participant(principal, returnKey), input);
  }

  @QueryMapping
  public List<Mine> mySupplies(Principal principal, @Argument String returnKey) {
    return supplies.mine(participant(principal, returnKey));
  }

  @QueryMapping
  public List<Request> supplies(Principal principal, @Argument UUID eventId, @Argument String returnKey) {
    return supplies.list(participant(principal, returnKey), eventId);
  }

  @MutationMapping
  public UUID saveSupply(Principal principal, @Argument SupplyInput input) {
    return supplies.save(access.actor(principal), input);
  }

  @MutationMapping
  public boolean removeSupply(Principal principal, @Argument UUID id, @Argument int revision) {
    return supplies.remove(access.actor(principal), id, revision);
  }

  @MutationMapping
  public boolean commitSupply(
      Principal principal, @Argument List<SupplySelection> dates, @Argument int quantity, @Argument String returnKey) {
    return supplies.commit(participant(principal, returnKey), dates, quantity);
  }
}
