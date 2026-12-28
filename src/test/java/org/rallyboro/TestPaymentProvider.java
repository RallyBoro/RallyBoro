package org.rallyboro;

import org.rallyboro.billing.BillingPolicy.Provider;
import org.rallyboro.billing.BillingPolicy.ProviderRegistration;

/** Available only in disposable test hosts. No processor calls or credentials. */
record TestPaymentProvider(Provider provider) implements ProviderRegistration {
  @Override
  public void validateConfiguration() {}
}
