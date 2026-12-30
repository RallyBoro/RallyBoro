package org.rallyboro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.rallyboro.billing.BillingPolicy.Mode.ENABLED;
import static org.rallyboro.billing.BillingPolicy.Provider.PAYPAL;
import static org.rallyboro.billing.BillingPolicy.Provider.STRIPE;
import static org.rallyboro.billing.BillingPolicy.Status.ACTIVE;
import static org.rallyboro.billing.BillingPolicy.Status.DISABLED;
import static org.rallyboro.billing.BillingPolicy.Status.RETIRING;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.rallyboro.billing.BillingPolicy;
import org.rallyboro.staffing.DomainException;

class BillingPolicyTest {
  @Test
  void configure_EvaluationWithoutProcessors_ExposesOnlyPreviewPrices() {
    var policy =
        new BillingPolicy(BillingPolicy.Mode.EVALUATION, DISABLED, DISABLED, "1:100,5:475", "92:1399", List.of());
    assertThat(policy.enabled()).isFalse();
    assertThat(policy.evaluationPricing()).extracting(BillingPolicy.Offer::amountCents).containsExactly(100, 475, 1399);
    assertThatThrownBy(policy::catalog).isInstanceOf(DomainException.class);
    assertThatThrownBy(policy::activeProviders).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> policy.requireProvider(STRIPE, false)).isInstanceOf(DomainException.class);
    assertThatThrownBy(
            () -> new BillingPolicy(BillingPolicy.Mode.EVALUATION, DISABLED, DISABLED, "bad", "92:1399", List.of()))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void configure_Disabled_IgnoresCatalogAndHidesPreview() {
    var policy = new BillingPolicy(BillingPolicy.Mode.DISABLED, ACTIVE, DISABLED, "bad", "bad", List.of());
    assertThat(policy.enabled()).isFalse();
    assertThatThrownBy(policy::evaluationPricing).isInstanceOf(DomainException.class);
    assertThatThrownBy(policy::catalog).isInstanceOf(DomainException.class);
  }

  @Test
  void configure_MissingOrRetiringOnlyProvider_RejectsEnabledBilling() {
    var adapter = new TestPaymentProvider(STRIPE);
    assertThatThrownBy(() -> new BillingPolicy(ENABLED, RETIRING, DISABLED, "1:100", "32:499", List.of(adapter)))
        .hasMessageContaining("active provider");
    assertThatThrownBy(() -> new BillingPolicy(ENABLED, ACTIVE, DISABLED, "1:100", "32:499", List.of()))
        .hasMessageContaining("Missing payment adapter");
    for (String packs : List.of("0:3", "1:0", "1:100,1:200", "bad")) {
      assertThatThrownBy(() -> new BillingPolicy(ENABLED, ACTIVE, DISABLED, packs, "32:499", List.of(adapter)))
          .isInstanceOf(IllegalArgumentException.class);
    }
    var policy =
        new BillingPolicy(
            ENABLED, RETIRING, ACTIVE, "2:175", "40:600", List.of(adapter, new TestPaymentProvider(PAYPAL)));
    assertThat(policy.catalog().getFirst().amountCents()).isEqualTo(175);
    policy.requireProvider(STRIPE, false);
    assertThatThrownBy(() -> policy.requireProvider(STRIPE, true)).isInstanceOf(DomainException.class);
  }
}
