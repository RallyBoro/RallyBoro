package org.rallyboro.staffing;

import java.util.UUID;
import org.rallyboro.billing.BillingPolicy;
import org.rallyboro.security.Accounts;
import org.rallyboro.security.ApiKeyPolicy;
import org.rallyboro.staffing.Models.AppInfo;
import org.rallyboro.staffing.Models.PublicEventData;
import org.rallyboro.staffing.Models.PublicEventPage;
import org.rallyboro.staffing.Models.PublicSearchInput;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;

@Controller
public class PublicDiscoveryController {
  private final Rsvps rsvps;
  private final PublicDiscovery discovery;

  private final ShiftQueue queue;
  private final BillingPolicy billing;
  private final Templates templates;
  private final Accounts accounts;
  private final Guests guests;
  private final ManagedGuestPolicy managed;
  private final ApiKeyPolicy policy;

  public PublicDiscoveryController(
      Rsvps rsvps,
      PublicDiscovery discovery,
      Accounts accounts,
      Guests guests,
      ManagedGuestPolicy managed,
      ApiKeyPolicy policy,
      Templates templates,
      BillingPolicy billing,
      ShiftQueue queue) {
    this.rsvps = rsvps;
    this.queue = queue;
    this.billing = billing;
    this.templates = templates;
    this.policy = policy;
    this.accounts = accounts;
    this.guests = guests;
    this.managed = managed;
    this.discovery = discovery;
  }

  @QueryMapping
  public AppInfo appInfo() {
    return new AppInfo(
        "RallyBoro",
        "staffing-pilot",
        discovery.enabled(),
        templates.enabled(),
        rsvps.enabled(),
        managed.enabled(),
        billing.mode(),
        accounts.emailEnabled(),
        accounts.externalMessagingRequired(),
        policy.days(),
        policy.neverAllowed(),
        policy.defaultDays(),
        guests.emailEnabled(),
        accounts.minimumPasswordLength(),
        queue.approvals(),
        queue.waitlists());
  }

  @QueryMapping
  public PublicEventPage publicEvents(@Argument PublicSearchInput input, @Argument int first, @Argument int offset) {
    return discovery.search(input, first, offset);
  }

  @QueryMapping
  public PublicEventData publicEvent(@Argument UUID id) {
    return discovery.event(id);
  }
}
