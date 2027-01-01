package org.rallyboro.staffing;

import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.rallyboro.security.Access;
import org.rallyboro.staffing.MemberInvitations.InvitationScope;
import org.rallyboro.staffing.MemberInvitations.Preferences;
import org.rallyboro.staffing.MemberInvitations.Preview;
import org.rallyboro.staffing.Models.AppInfo;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.stereotype.Controller;

@Controller
public class MemberInvitationController {
  private final MemberInvitations invitations;
  private final Access access;

  public MemberInvitationController(MemberInvitations invitations, Access access) {
    this.invitations = invitations;
    this.access = access;
  }

  @SchemaMapping
  public boolean memberInvitationsEnabled(AppInfo info) {
    return invitations.enabled();
  }

  @QueryMapping
  public Preferences memberInvitationPreferences(Principal principal) {
    return invitations.preferences(access.actor(principal));
  }

  @MutationMapping
  public boolean setMemberInvitations(
      Principal principal, @Argument UUID organizationId, @Argument boolean subscribed) {
    return invitations.subscribe(access.actor(principal), organizationId, subscribed);
  }

  @MutationMapping
  public boolean unsubscribeMemberInvitations(@Argument UUID consent, @Argument String token) {
    return invitations.unsubscribe(consent, token);
  }

  @QueryMapping
  public Preview memberInvitationPreview(Principal principal, @Argument UUID eventId, @Argument InvitationScope scope) {
    return invitations.preview(access.actor(principal), eventId, scope);
  }

  @MutationMapping
  public int sendMemberInvitations(
      Principal principal,
      @Argument UUID eventId,
      @Argument InvitationScope scope,
      @Argument boolean allEligible,
      @Argument List<UUID> members,
      @Argument String revision) {
    return invitations.queue(access.actor(principal), eventId, scope, allEligible, members, revision);
  }
}
