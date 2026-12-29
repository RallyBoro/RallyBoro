package org.rallyboro.billing;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.staffing.DomainException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public final class BillingPolicy {
  private static final String CURRENCY = "USD";
  static final Instant MAX_EXPIRATION = Instant.parse("9999-12-31T23:59:59Z");

  public enum Mode {
    DISABLED,
    EVALUATION,
    ENABLED
  }

  public enum Product {
    EVENT_CREDITS,
    PASS
  }

  public enum Provider {
    STRIPE,
    PAYPAL
  }

  public enum Status {
    ACTIVE,
    RETIRING,
    DISABLED
  }

  public record Offer(Product product, int quantity, int amountCents, String currency) {}

  private final Map<Provider, PaymentProvider> installed = new EnumMap<>(Provider.class);
  private final Mode mode;
  private final Map<Provider, Status> states;
  private final List<Offer> offers;

  public BillingPolicy(
      @Value("${rallyboro.billing-mode}") Mode mode,
      @Value("${rallyboro.stripe-status}") Status stripe,
      @Value("${rallyboro.paypal-status}") Status paypal,
      @Value("${rallyboro.credit-packs}") String packs,
      @Value("${rallyboro.pass-plans}") String passes,
      List<PaymentProvider> registrations) {
    this.mode = mode;
    states = Map.of(Provider.STRIPE, stripe, Provider.PAYPAL, paypal);
    if (mode == Mode.DISABLED) {
      offers = List.of();
      return;
    }
    if (mode == Mode.ENABLED) {
      validateProviders(registrations);
    }
    var catalog = new ArrayList<Offer>();
    parse(catalog, Product.EVENT_CREDITS, packs);
    parse(catalog, Product.PASS, passes);
    offers = List.copyOf(catalog);
  }

  private void validateProviders(List<PaymentProvider> registrations) {
    if (!states.containsValue(Status.ACTIVE)) {
      throw new IllegalArgumentException("Billing requires at least one active provider.");
    }
    for (var registration : registrations) {
      if (installed.put(registration.provider(), registration) != null) {
        throw new IllegalArgumentException("Duplicate provider registration.");
      }
    }
    states.forEach((provider, status) -> {
      if (status == Status.DISABLED) {
        return;
      }
      var adapter = installed.get(provider);
      if (adapter == null) {
        throw new IllegalArgumentException("Missing payment adapter for " + provider);
      }
      adapter.validateConfiguration();
    });
  }

  private static void parse(List<Offer> catalog, Product product, String setting) {
    for (String entry : setting.split(",", -1)) {
      String[] pair = entry.strip().split(":", -1);
      if (pair.length != 2) {
        throw invalidOffer(product);
      }
      int quantity;
      int cents;
      try {
        quantity = Integer.parseInt(pair[0].strip());
        cents = Integer.parseInt(pair[1].strip());
      } catch (NumberFormatException invalid) {
        throw invalidOffer(product);
      }
      if (quantity <= 0
          || cents <= 0
          || (product == Product.PASS && Instant.now().plusSeconds(86400L * quantity).isAfter(MAX_EXPIRATION))
          || catalog.stream().anyMatch(o -> o.product() == product && o.quantity() == quantity)) {
        throw invalidOffer(product);
      }
      catalog.add(new Offer(product, quantity, cents, CURRENCY));
    }
  }

  private static IllegalArgumentException invalidOffer(Product product) {
    return new IllegalArgumentException("Use unique positive quantity:price-in-cents pairs for " + product);
  }

  public boolean enabled() {
    return mode == Mode.ENABLED;
  }

  public Mode mode() {
    return mode;
  }

  public List<Offer> evaluationPricing() {
    if (mode != Mode.EVALUATION) {
      throw new DomainException(DomainErrorCode.FEATURE_DISABLED, "Evaluation pricing is unavailable.");
    }
    return offers;
  }

  public void requireEnabled() {
    if (!enabled()) {
      throw new DomainException(DomainErrorCode.FEATURE_DISABLED, "Billing is disabled.");
    }
  }

  public List<Offer> catalog() {
    requireEnabled();
    return offers;
  }

  public List<Provider> activeProviders() {
    requireEnabled();
    return Arrays.stream(Provider.values()).filter(provider -> states.get(provider) == Status.ACTIVE).toList();
  }

  public PaymentProvider requireProvider(Provider provider, boolean newAttempt) {
    requireEnabled();
    var state = states.get(provider);
    if (state == Status.DISABLED || (newAttempt && state != Status.ACTIVE)) {
      throw new DomainException(DomainErrorCode.FEATURE_DISABLED, "Payment method unavailable.");
    }
    return installed.get(provider);
  }
}
