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
public class QueueController {
  private final ShiftQueue queue;
  private final Access access;
  private final Guests guests;

  public QueueController(ShiftQueue queue, Access access, Guests guests) {
    this.queue = queue;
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
  public List<ShiftQueue.Entry> shiftRequests(Principal principal, @Argument UUID shiftId, @Argument int page) {
    return queue.list(access.actor(principal), shiftId, page);
  }

  @QueryMapping
  public List<ShiftQueue.Entry> myShiftRequests(Principal principal, @Argument String returnKey, @Argument int page) {
    return queue.list(participant(principal, returnKey), null, page);
  }

  @MutationMapping
  public UUID joinShiftQueue(
      Principal principal,
      @Argument UUID shiftId,
      @Argument UUID requestId,
      @Argument List<Models.AnswerInput> answers,
      @Argument boolean automatic,
      @Argument String guestEmail,
      @Argument String returnKey) {
    return queue.join(participant(principal, returnKey), shiftId, requestId, answers, automatic, guestEmail);
  }

  @MutationMapping
  public boolean updateShiftRequest(
      Principal principal,
      @Argument UUID id,
      @Argument ShiftQueue.Action action,
      @Argument boolean contacted,
      @Argument String guestEmail,
      @Argument String returnKey) {
    return queue.update(participant(principal, returnKey), id, action, contacted, guestEmail);
  }
}
