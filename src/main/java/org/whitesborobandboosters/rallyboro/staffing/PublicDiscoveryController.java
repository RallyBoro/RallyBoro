package org.whitesborobandboosters.rallyboro.staffing;

import static org.whitesborobandboosters.rallyboro.staffing.Models.*;

import java.util.UUID;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;

@Controller
public class PublicDiscoveryController {
  private final PublicDiscovery discovery;

  public PublicDiscoveryController(PublicDiscovery discovery) {
    this.discovery = discovery;
  }

  @QueryMapping
  public AppInfo appInfo() {
    return new AppInfo("RallyBoro", "staffing-pilot", discovery.enabled());
  }

  @QueryMapping
  public PublicEventPage publicEvents(
      @Argument PublicSearchInput input, @Argument int first, @Argument int offset) {
    return discovery.search(input, first, offset);
  }

  @QueryMapping
  public PublicEventData publicEvent(@Argument UUID id) {
    return discovery.event(id);
  }
}
