package org.rallyboro.billing;

import java.net.URI;
import java.util.UUID;
import org.rallyboro.billing.BillingPolicy.Provider;
import org.rallyboro.billing.PaymentProvider.CheckoutNotice;
import org.rallyboro.billing.PaymentProvider.Failed;
import org.rallyboro.billing.PaymentProvider.InvalidWebhook;
import org.rallyboro.billing.PaymentProvider.Paid;
import org.rallyboro.billing.PaymentProvider.Pending;
import org.rallyboro.billing.PaymentProvider.Reversed;
import org.rallyboro.billing.PaymentProvider.Update;
import org.rallyboro.billing.Purchases.CheckoutInput;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.staffing.DomainException;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Commit the attempt before calling the processor. Each confirmation owns a short transaction. */
@Service
@Transactional(propagation = Propagation.NEVER)
public class Payments {
  private final BillingPolicy policy;
  private final Purchases purchases;

  public Payments(BillingPolicy policy, Purchases purchases) {
    this.policy = policy;
    this.purchases = purchases;
  }

  public record HostedCheckout(UUID purchaseId, UUID attemptId, URI redirect) {}

  public HostedCheckout checkout(Actor actor, CheckoutInput input) {
    Provider provider = input.provider();
    var adapter = policy.requireProvider(provider, true);
    var checkout = purchases.begin(actor, input);
    UUID id = checkout.id();
    var attempt = purchases.snapshot(provider, id);
    var session = adapter.checkout(attempt, checkout.organizationId());
    purchases.attach(provider, id, session.checkoutId());
    return new HostedCheckout(attempt.purchaseId(), id, session.redirect());
  }

  public void webhook(Provider provider, HttpHeaders headers, byte[] body) throws InvalidWebhook {
    policy.requireProvider(provider, false).verify(headers, body).ifPresent(update -> apply(provider, update));
  }

  public void reconcile(Provider provider, UUID id) {
    var adapter = policy.requireProvider(provider, false);
    var update = adapter.lookup(purchases.snapshot(provider, id));
    requireAttempt(id, update);
    apply(provider, update);
  }

  /** Internal reconciliation only. No organizer refund operation. */
  public void correctDuplicate(Provider provider, UUID id) {
    var adapter = policy.requireProvider(provider, false);
    if (!purchases.needsDuplicateCorrection(provider, id)) {
      return;
    }
    var update = adapter.reverse(purchases.snapshot(provider, id));
    requireAttempt(id, update);
    if (!(update instanceof Reversed || update instanceof Pending)) {
      throw new DomainException(DomainErrorCode.CONFLICT, "Correction was not accepted.");
    }
    apply(provider, update);
  }

  private static void requireAttempt(UUID id, Update update) {
    if (!id.equals(update.attemptId())) {
      throw new DomainException(DomainErrorCode.INVALID_INPUT, "Unexpected payment attempt.");
    }
  }

  private void apply(Provider provider, Update update) {
    switch (update) {
      case CheckoutNotice notice -> {
        purchases.attach(provider, notice.attemptId(), notice.checkoutId());
        reconcile(provider, notice.attemptId());
      }
      case Pending ignored -> {}
      case Failed failed -> purchases.failed(provider, failed.attemptId(), failed.reason());
      case Paid paid ->
          purchases.settled(provider, paid.attemptId(), paid.transactionId(), paid.cents(), paid.currency());
      case Reversed reversed -> purchases.reversed(provider, reversed);
    }
  }
}
