package org.rallyboro.staffing;

import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.persistence.RsvpEntity;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.staffing.EventInvitations.Invitation;
import org.rallyboro.staffing.Guests.GuestRegistration;
import org.rallyboro.staffing.Guests.Portal;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;

@Controller
public class GuestController {
  private final Guests guests;
  private final ManagedGuests managed;
  private final Access access;
  private final EventInvitations invitations;

  public GuestController(Guests guests, EventInvitations invitations, ManagedGuests managed, Access access) {
    this.managed = managed;
    this.access = access;
    this.guests = guests;
    this.invitations = invitations;
  }

  private void separateAgentCredentials(Principal principal) {
    if (principal instanceof Authentication auth && auth.getPrincipal() instanceof Actor actor && actor.agent()) {
      Access.denied();
    }
  }

  @QueryMapping
  public Invitation guestInvitation(Principal principal, @Argument String token) {
    separateAgentCredentials(principal);
    return invitations.guestPreview(token);
  }

  @MutationMapping
  public UUID addManagedRsvp(
      Principal principal,
      @Argument UUID eventId,
      @Argument int revision,
      @Argument String name,
      @Argument RsvpEntity.Answer answer,
      @Argument int guests,
      @Argument UUID requestId) {
    return managed.addRsvp(access.actor(principal), eventId, revision, name, answer, guests, requestId);
  }

  @MutationMapping
  public boolean beginGuestParticipation(
      Principal principal,
      @Argument String token,
      @Argument String displayName,
      @Argument String email,
      @Argument String verificationCode,
      @Argument String returnKey,
      @ContextValue("clientAddress") String address) {
    if (principal != null && !(principal instanceof AnonymousAuthenticationToken)) {
      throw new DomainException(
          DomainErrorCode.FORBIDDEN,
          "Use your signed-in account to accept this invitation, or sign out to continue as a" + " guest.");
    }
    return guests.begin(token, displayName, returnKey, email, verificationCode, address);
  }

  @MutationMapping
  public boolean requestGuestCode(
      Principal principal,
      @Argument String email,
      @Argument String invitation,
      @ContextValue("clientAddress") String address) {
    separateAgentCredentials(principal);
    if (invitation != null && invitation.startsWith(ManagedGuests.CLAIM_PREFIX)) {
      return managed.requestCode(invitation, email, address);
    }
    return guests.requestCode(email, invitation, address);
  }

  @MutationMapping
  public List<Guests.GuestChoice> guestChoices(
      Principal principal,
      @Argument String email,
      @Argument String verificationCode,
      @ContextValue("clientAddress") String address) {
    separateAgentCredentials(principal);
    return guests.choices(email, verificationCode, address);
  }

  @MutationMapping
  public boolean resumeGuest(
      Principal principal,
      @Argument String ticket,
      @Argument String returnKey,
      @ContextValue("clientAddress") String address) {
    separateAgentCredentials(principal);
    return guests.resume(ticket, returnKey, address);
  }

  @QueryMapping
  public String guestCalendar(Principal principal, @Argument String returnKey, @Argument UUID registrationId) {
    separateAgentCredentials(principal);
    return guests.calendar(returnKey, registrationId);
  }

  @QueryMapping
  public String guestEventCalendar(Principal principal, @Argument String returnKey, @Argument UUID eventId) {
    separateAgentCredentials(principal);
    return guests.eventCalendar(returnKey, eventId);
  }

  @QueryMapping
  public Portal guestPortal(
      Principal principal,
      @Argument String returnKey,
      @Argument UUID eventId,
      @Argument int first,
      @Argument int offset) {
    separateAgentCredentials(principal);
    return guests.portal(returnKey, eventId, first, offset);
  }

  @QueryMapping
  public List<Models.Answer> guestPreviousAnswers(
      Principal principal, @Argument String returnKey, @Argument UUID shiftId) {
    separateAgentCredentials(principal);
    return guests.previousAnswers(returnKey, shiftId);
  }

  @MutationMapping
  public GuestRegistration guestSignup(
      Principal principal,
      @Argument String returnKey,
      @Argument UUID shiftId,
      @Argument UUID requestId,
      @Argument List<Models.AnswerInput> answers) {
    separateAgentCredentials(principal);
    return guests.signup(returnKey, shiftId, requestId, answers);
  }

  @MutationMapping
  public GuestRegistration guestCancel(Principal principal, @Argument String returnKey, @Argument UUID id) {
    separateAgentCredentials(principal);
    return guests.cancel(returnKey, id);
  }

  @QueryMapping
  public List<Models.AssignmentCandidate> managedGuestCandidates(
      Principal principal, @Argument UUID eventId, @Argument String name, @Argument boolean managedOnly) {
    return managed.matches(access.actor(principal), eventId, name, managedOnly);
  }

  @MutationMapping
  public UUID assignManagedGuest(Principal principal, @Argument ManagedGuests.Assignment input) {
    return managed.assign(access.actor(principal), input);
  }

  @MutationMapping
  public String guestClaimLink(
      Principal principal, @Argument UUID eventId, @Argument UUID userId, @Argument boolean revoke) {
    return managed.issue(access.actor(principal), eventId, userId, revoke);
  }

  @QueryMapping
  public ManagedGuests.Claim guestClaim(Principal principal, @Argument String token) {
    separateAgentCredentials(principal);
    return managed.preview(token);
  }

  @MutationMapping
  public boolean claimGuest(
      Principal principal,
      @Argument String token,
      @Argument String returnKey,
      @Argument String email,
      @Argument String verificationCode,
      @ContextValue("clientAddress") String address) {
    separateAgentCredentials(principal);
    return managed.claim(token, returnKey, email, verificationCode, address);
  }
}
