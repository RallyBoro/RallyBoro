package org.rallyboro.staffing;

import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;

@Controller
public class CancellationController {
  private final Reconfirmations responses;
  private final Cancellations cancellations;
  private final Access access;
  private final Guests guests;
  private final CancellationInbox inbox;

  public CancellationController(
      Cancellations cancellations, CancellationInbox inbox, Access access, Guests guests, Reconfirmations responses) {
    this.responses = responses;
    this.cancellations = cancellations;
    this.inbox = inbox;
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
  public List<Cancellations.DateOption> cancellationDates(Principal principal, @Argument UUID eventId) {
    return cancellations.dates(access.actor(principal), eventId);
  }

  @QueryMapping
  public Cancellations.Impact cancellationPreview(Principal principal, @Argument Cancellations.Selection selection) {
    return cancellations.preview(access.actor(principal), selection);
  }

  @MutationMapping
  public Cancellations.Impact cancelSchedule(
      Principal principal,
      @Argument Cancellations.Selection selection,
      @Argument String version,
      @Argument String reason) {
    return cancellations.cancel(access.actor(principal), selection, version, reason);
  }

  @QueryMapping
  public CancellationInbox.Inbox cancellationInbox(
      Principal principal, @Argument String returnKey, @Argument int page) {
    return inbox.read(participant(principal, returnKey), page);
  }

  @MutationMapping
  public boolean setCancellationEmail(
      Principal principal, @Argument String returnKey, @Argument boolean subscribed, @Argument String guestEmail) {
    return inbox.subscribe(participant(principal, returnKey), subscribed, guestEmail);
  }

  @QueryMapping
  public List<Reconfirmations.Pending> reconfirmations(
      Principal principal, @Argument String returnKey, @Argument UUID managedEvent) {
    return responses.pending(participant(principal, returnKey), managedEvent);
  }

  @MutationMapping
  public boolean respondToSchedule(
      Principal principal,
      @Argument String returnKey,
      @Argument UUID eventId,
      @Argument List<UUID> ids,
      @Argument boolean confirm,
      @Argument boolean agreed) {
    return responses.respond(participant(principal, returnKey), eventId, ids, confirm, agreed);
  }
}
