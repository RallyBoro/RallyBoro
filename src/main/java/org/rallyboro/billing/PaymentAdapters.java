package org.rallyboro.billing;

import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "rallyboro.billing-mode", havingValue = "ENABLED")
@Profile("!synthetic-payments")
class PaymentAdapters {
  @Bean
  StripeProvider stripeProvider(
      @Value("${RALLYBORO_PUBLIC_URL:}") String origin,
      @Value("${RALLYBORO_STRIPE_SECRET_KEY:}") String key,
      @Value("${RALLYBORO_STRIPE_WEBHOOK_SECRET:}") String secret) {
    return new StripeProvider(URI.create("https://api.stripe.com"), origin, key, secret);
  }

  @Bean
  PayPalProvider payPalProvider(
      @Value("${RALLYBORO_PUBLIC_URL:}") String origin,
      @Value("${RALLYBORO_PAYPAL_CLIENT_ID:}") String clientId,
      @Value("${RALLYBORO_PAYPAL_CLIENT_SECRET:}") String secret,
      @Value("${RALLYBORO_PAYPAL_WEBHOOK_ID:}") String webhookId,
      @Value("${RALLYBORO_PAYPAL_ENVIRONMENT:SANDBOX}") String environment) {
    boolean live = "LIVE".equals(environment);
    URI api = URI.create(live ? "https://api-m.paypal.com" : "https://api-m.sandbox.paypal.com");
    return new PayPalProvider(api, origin, clientId, secret, webhookId, environment);
  }
}
