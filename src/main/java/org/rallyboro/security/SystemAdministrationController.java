package org.rallyboro.security;

import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.rallyboro.security.SystemAdministration.OrganizationSummary;
import org.rallyboro.security.SystemAdministration.Review;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;

@Controller
public class SystemAdministrationController {
  private final Access access;
  private final SystemAdministration administration;

  public SystemAdministrationController(Access access, SystemAdministration administration) {
    this.access = access;
    this.administration = administration;
  }

  @QueryMapping
  public List<OrganizationSummary> systemOrganizations(
      Principal principal, @Argument String query, @Argument int offset) {
    return administration.search(access.actor(principal), query, offset);
  }

  @MutationMapping
  public Review reviewSystemOrganization(Principal principal, @Argument UUID organizationId) {
    return administration.review(access.actor(principal), organizationId);
  }
}
