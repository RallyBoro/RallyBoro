package org.rallyboro.billing;

import java.net.URI;
import java.util.Optional;
import java.util.UUID;
import org.rallyboro.billing.BillingPolicy.Provider;
import org.springframework.http.HttpHeaders;

/** Processor calls must use bounded timeouts and keep SDK errors and secrets inside the adapter. */
public interface PaymentProvider {
  Provider provider();

  void validateConfiguration();

  record Attempt(UUID id, UUID purchaseId, int cents, String currency, String checkoutId, String transactionId) {}

  record Checkout(String checkoutId, URI redirect) {
    public Checkout {
      if (checkoutId == null
          || checkoutId.isBlank()
          || checkoutId.length() > 255
          || redirect == null
          || !"https".equalsIgnoreCase(redirect.getScheme())
          || redirect.getHost() == null
          || redirect.getRawUserInfo() != null) {
        throw new IllegalArgumentException("Invalid hosted checkout.");
      }
    }
  }

  static String returnPath(UUID organizationId, UUID purchaseId) {
    return "/organizations/billing?organization=" + organizationId + "&purchase=" + purchaseId;
  }

  /** Use the attempt ID as the idempotency key and include it in processor metadata. */
  Checkout checkout(Attempt attempt, UUID organizationId);

  sealed interface Update permits CheckoutNotice, Pending, Failed, Paid, Reversed {
    UUID attemptId();
  }

  /** Authenticated checkout reference. Retrieve current state before fulfillment. */
  record CheckoutNotice(UUID attemptId, String checkoutId) implements Update {}

  record Pending(UUID attemptId) implements Update {}

  record Failed(UUID attemptId, String reason) implements Update {}

  record Paid(UUID attemptId, String transactionId, int cents, String currency) implements Update {}

  record Reversed(UUID attemptId, String transactionId, int cents, String currency, String reversalId)
      implements Update {}

  /** Recover by metadata if a timeout prevented saving the checkout ID. */
  Update lookup(Attempt attempt);

  /** Verify the original bytes before translation. Empty means authenticated but irrelevant. */
  Optional<Update> verify(HttpHeaders headers, byte[] body) throws InvalidWebhook;

  class InvalidWebhook extends Exception {}

  /** Full exceptional correction only. Use a stable reversal key derived from the attempt ID. */
  Update reverse(Attempt attempt);
}
