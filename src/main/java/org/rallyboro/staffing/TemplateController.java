package org.rallyboro.staffing;

import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.rallyboro.security.Access;
import org.rallyboro.staffing.Templates.Template;
import org.rallyboro.staffing.Templates.TemplateInput;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;

@Controller
public class TemplateController {
  private final Templates templates;
  private final Access access;

  public TemplateController(Templates templates, Access access) {
    this.templates = templates;
    this.access = access;
  }

  @QueryMapping
  public List<Template> eventTemplates(Principal principal, @Argument UUID organizationId) {
    return templates.list(access.actor(principal), organizationId);
  }

  @MutationMapping
  public Template saveTemplate(Principal principal, @Argument TemplateInput input) {
    return templates.save(access.actor(principal), input);
  }

  @MutationMapping
  public boolean deleteTemplate(
      Principal principal, @Argument UUID organizationId, @Argument UUID id, @Argument int revision) {
    return templates.delete(access.actor(principal), organizationId, id, revision);
  }

  @MutationMapping
  public List<UUID> applyTemplate(
      Principal principal,
      @Argument UUID organizationId,
      @Argument UUID id,
      @Argument int revision,
      @Argument String startDate,
      @Argument List<Integer> offsets) {
    return templates.apply(access.actor(principal), organizationId, id, revision, startDate, offsets);
  }
}
