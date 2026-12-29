package org.rallyboro;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.rallyboro.billing.BillingPolicy.Provider;
import org.rallyboro.billing.PaymentProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Synthetic processor for disposable hosts only. A registered event token identifies exact bytes. */
final class TestPaymentProvider implements PaymentProvider {
  private final Provider provider;
  final Map<UUID, Update> results = new ConcurrentHashMap<>();
  final Map<String, Update> events = new ConcurrentHashMap<>();

  TestPaymentProvider(Provider provider) {
    this.provider = provider;
  }

  @Override
  public Provider provider() {
    return provider;
  }

  @Override
  public void validateConfiguration() {}

  @Override
  public Checkout checkout(Attempt attempt, UUID organizationId) {
    if (TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new AssertionError("Processor called inside a transaction");
    }
    results.putIfAbsent(attempt.id(), new Pending(attempt.id()));
    return new Checkout(
        "session-" + attempt.id(),
        URI.create("https://checkout.invalid" + PaymentProvider.returnPath(organizationId, attempt.purchaseId())));
  }

  @Override
  public Update lookup(Attempt attempt) {
    if (attempt.checkoutId() != null && !("session-" + attempt.id()).equals(attempt.checkoutId())) {
      throw new AssertionError("Incorrect session");
    }
    return results.get(attempt.id());
  }

  @Override
  public Optional<Update> verify(HttpHeaders headers, byte[] body) throws InvalidWebhook {
    String token = new String(body, StandardCharsets.UTF_8);
    if (!token.equals(headers.getFirst("X-Test-Signature")) || !events.containsKey(token)) {
      throw new InvalidWebhook();
    }
    return Optional.of(events.get(token));
  }

  @Override
  public Update reverse(Attempt attempt) {
    return new Reversed(
        attempt.id(), attempt.transactionId(), attempt.cents(), attempt.currency(), "reversal-" + attempt.id());
  }
}
