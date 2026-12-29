package org.rallyboro.billing;

import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.rallyboro.billing.BillingService.Account;
import org.rallyboro.billing.BillingService.Balance;
import org.rallyboro.billing.BillingService.GrantInput;
import org.rallyboro.billing.Purchases.CheckoutInput;
import org.rallyboro.security.Access;
import org.rallyboro.security.SystemAdministration;
import org.rallyboro.security.SystemAdministration.Activity;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;

@Controller
public class BillingController {
  public record Grant(Balance balance, List<Activity> activity) {}

  private final Payments payments;
  private final Access access;
  private final BillingService billing;
  private final SystemAdministration administration;

  public BillingController(
      Payments payments, Access access, BillingService billing, SystemAdministration administration) {
    this.payments = payments;
    this.access = access;
    this.billing = billing;
    this.administration = administration;
  }

  @QueryMapping
  public Account billingAccount(Principal principal, @Argument UUID organizationId, @Argument int offset) {
    return billing.account(access.actor(principal), organizationId, offset);
  }

  @MutationMapping
  public Payments.HostedCheckout startCheckout(Principal principal, @Argument CheckoutInput input) {
    return payments.checkout(access.actor(principal), input);
  }

  @MutationMapping
  public Grant grantBilling(Principal principal, @Argument GrantInput input) {
    var actor = access.actor(principal);
    return new Grant(billing.grant(actor, input), administration.recent(actor, input.organizationId()));
  }
}
