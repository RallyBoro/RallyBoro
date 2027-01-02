package org.rallyboro.staffing;

import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.rallyboro.security.Access;
import org.rallyboro.staffing.EventInvitations.Invitation;
import org.rallyboro.staffing.EventInvitations.InvitationGrant;
import org.rallyboro.staffing.Models.AssignmentCandidate;
import org.rallyboro.staffing.Models.EventData;
import org.rallyboro.staffing.Models.EventPage;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;

@Controller
public class EventInvitationController {
  private final EventInvitations invitations;
  private final StaffingService staffing;
  private final Access access;

  public EventInvitationController(EventInvitations invitations, StaffingService staffing, Access access) {
    this.invitations = invitations;
    this.staffing = staffing;
    this.access = access;
  }

  @MutationMapping
  public InvitationGrant createEventInvitation(
      Principal principal, @Argument UUID eventId, @Argument boolean allowGuests) {
    return invitations.create(access.actor(principal), eventId, allowGuests);
  }

  @QueryMapping
  public Invitation eventShareLink(Principal principal, @Argument UUID eventId) {
    return invitations.shareLink(access.actor(principal), eventId);
  }

  @MutationMapping
  public InvitationGrant createEventShareLink(
      Principal principal,
      @Argument UUID eventId,
      @Argument boolean allowGuests,
      @Argument Integer expiresInDays,
      @Argument UUID replaceId) {
    return invitations.share(access.actor(principal), eventId, allowGuests, expiresInDays, replaceId);
  }

  @QueryMapping
  public Invitation eventInvitation(Principal principal, @Argument String token) {
    return invitations.preview(access.actor(principal), token);
  }

  @MutationMapping
  public EventData acceptEventInvitation(Principal principal, @Argument String token) {
    return invitations.accept(access.actor(principal), token);
  }

  @QueryMapping
  public List<Invitation> eventInvitations(
      Principal principal, @Argument UUID eventId, @Argument int first, @Argument int offset) {
    return invitations.list(access.actor(principal), eventId, first, offset);
  }

  @MutationMapping
  public boolean revokeEventInvitation(Principal principal, @Argument UUID eventId, @Argument UUID id) {
    return invitations.revoke(access.actor(principal), eventId, id);
  }

  @QueryMapping
  public List<AssignmentCandidate> eventAttendees(
      Principal principal, @Argument UUID eventId, @Argument int first, @Argument int offset) {
    return invitations.attendees(access.actor(principal), eventId, first, offset);
  }

  @MutationMapping
  public boolean setPersonalCohost(
      Principal principal, @Argument UUID eventId, @Argument UUID userId, @Argument boolean enabled) {
    return invitations.cohost(access.actor(principal), eventId, userId, enabled);
  }

  @MutationMapping
  public boolean removeEventAttendee(Principal principal, @Argument UUID eventId, @Argument UUID userId) {
    return invitations.remove(access.actor(principal), eventId, userId);
  }

  @QueryMapping
  public EventPage invitedEvents(
      Principal principal,
      @Argument int first,
      @Argument int offset,
      @Argument Boolean past,
      @Argument boolean groupSeries,
      @Argument UUID seriesId) {
    return staffing.invitedEvents(access.actor(principal), first, offset, past, groupSeries, seriesId);
  }

  @QueryMapping
  public List<AssignmentCandidate> assignmentCandidates(
      Principal principal, @Argument UUID eventId, @Argument int first, @Argument int offset) {
    return staffing.assignmentCandidates(access.actor(principal), eventId, first, offset);
  }
}
