package org.rallyboro.staffing;

import static org.rallyboro.staffing.Models.*;

import java.util.UUID;
import org.rallyboro.security.Accounts;
import org.rallyboro.security.AgentTokens;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;

@Controller
public class PublicDiscoveryController {
  private final PublicDiscovery discovery;

  private final Accounts accounts;
  private final AgentTokens tokens;

  public PublicDiscoveryController(
      PublicDiscovery discovery, Accounts accounts, AgentTokens tokens) {
    this.tokens = tokens;
    this.accounts = accounts;
    this.discovery = discovery;
  }

  @QueryMapping
  public AppInfo appInfo() {
    return new AppInfo(
        "RallyBoro",
        "staffing-pilot",
        discovery.enabled(),
        accounts.emailEnabled(),
        accounts.externalMessagingRequired(),
        tokens.lifetimes(),
        accounts.guestEmailEnabled(),
        accounts.minimumPasswordLength());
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
