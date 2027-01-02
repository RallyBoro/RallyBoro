package org.rallyboro.billing;

import java.util.Optional;
import java.util.UUID;
import org.rallyboro.billing.BillingPolicy.Product;
import org.rallyboro.billing.BillingPolicy.Provider;
import org.rallyboro.billing.PaymentProvider.Attempt;
import org.rallyboro.billing.PaymentProvider.Reversed;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.domain.PaymentAttemptStatus;
import org.rallyboro.domain.PurchaseStatus;
import org.rallyboro.persistence.MutationReceiptEntity;
import org.rallyboro.persistence.MutationReceiptRepository;
import org.rallyboro.persistence.OrganizationRepository;
import org.rallyboro.persistence.PaymentAttemptEntity;
import org.rallyboro.persistence.PaymentAttemptRepository;
import org.rallyboro.persistence.PurchaseEntity;
import org.rallyboro.persistence.PurchaseRepository;
import org.rallyboro.persistence.ReceiptId;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.security.SecurityConfig;
import org.rallyboro.staffing.DomainException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Internal checkout operations. Only a verified provider callback may report settlement. */
@Service
@Transactional
public class Purchases {
  public record CheckoutInput(
      UUID organizationId,
      Product product,
      int quantity,
      int amountCents,
      Provider provider,
      UUID purchaseId,
      UUID requestId) {}

  public record CheckoutAttempt(UUID id, UUID organizationId) {}

  private final MutationReceiptRepository receipts;
  private final BillingPolicy policy;
  private final BillingService billing;
  private final Access access;
  private final OrganizationRepository organizations;
  private final PurchaseRepository purchases;
  private final PaymentAttemptRepository attempts;

  public Purchases(
      BillingPolicy policy,
      BillingService billing,
      Access access,
      OrganizationRepository organizations,
      PurchaseRepository purchases,
      MutationReceiptRepository receipts,
      PaymentAttemptRepository attempts) {
    this.receipts = receipts;
    this.policy = policy;
    this.billing = billing;
    this.access = access;
    this.organizations = organizations;
    this.purchases = purchases;
    this.attempts = attempts;
  }

  private static DomainException missing() {
    return new DomainException(DomainErrorCode.NOT_FOUND, "Purchase unavailable.");
  }

  public UUID create(Actor actor, UUID org, Product product, int quantity, Integer taxCents) {
    policy.requireEnabled();
    Access.requireSession(actor);
    access.requireOrganizer(actor, org);
    return newPurchase(actor, org, product, quantity, taxCents).getId();
  }

  private PurchaseEntity newPurchase(Actor actor, UUID org, Product product, int quantity, Integer taxCents) {
    var offer =
        policy.catalog().stream()
            .filter(o -> o.product() == product && o.quantity() == quantity)
            .findFirst()
            .orElseThrow(() -> new DomainException(DomainErrorCode.INVALID_INPUT, "Unknown offer."));
    if (taxCents != null && (taxCents < 0 || taxCents > offer.amountCents())) {
      throw new DomainException(DomainErrorCode.INVALID_INPUT, "Invalid included tax.");
    }
    return purchases.persist(
        new PurchaseEntity(
            org,
            actor.id(),
            product.name(),
            quantity,
            offer.amountCents(),
            offer.currency(),
            taxCents,
            BillingService.now()));
  }

  /** Serialize repeated submissions before contacting the processor. An explicit retry uses a fresh request ID. */
  public CheckoutAttempt begin(Actor actor, CheckoutInput input) {
    policy.requireProvider(input.provider(), true);
    Access.requireSession(actor);
    access.write(actor);
    UUID org = input.organizationId() == null ? access.personalWorkspace(actor) : input.organizationId();
    access.requireOrganizer(actor, org);
    var workspace = organizations.lockById(org).orElseThrow(Purchases::missing);
    access.lockActivePersonalOwner(actor, workspace);
    access.requireOrganizer(actor, org);
    var receiptId = new ReceiptId(actor.id(), input.requestId());
    if (receipts.existsById(receiptId)) {
      throw new DomainException(DomainErrorCode.CONFLICT, "Checkout already requested. Check purchase history.");
    }
    var purchase =
        input.purchaseId() == null
            ? newPurchase(actor, org, input.product(), input.quantity(), null)
            : purchases.lockById(input.purchaseId()).orElseThrow(Purchases::missing);
    if (!purchase.getOrganizationId().equals(org) || !purchase.getPurchaserId().equals(actor.id())) {
      throw missing();
    }
    if (purchase.getAmountCents() != input.amountCents()
        || purchase.getQuantity() != input.quantity()
        || !purchase.getProductType().equals(input.product().name())) {
      throw new DomainException(DomainErrorCode.CONFLICT, "Purchase details changed. Review the price again.");
    }
    UUID attemptId = recordAttempt(purchase, input.provider());
    var receipt = new MutationReceiptEntity(receiptId);
    receipt.setResultId(attemptId);
    receipt.setFingerprint(SecurityConfig.digest("checkout:" + input));
    receipts.persist(receipt);
    return new CheckoutAttempt(attemptId, org);
  }

  public UUID attempt(Actor actor, UUID purchaseId, Provider provider) {
    policy.requireProvider(provider, true);
    Access.requireSession(actor);
    var purchase = purchases.lockById(purchaseId).orElseThrow(Purchases::missing);
    if (!actor.id().equals(purchase.getPurchaserId())) {
      throw missing();
    }
    access.requireOrganizer(actor, purchase.getOrganizationId());
    return recordAttempt(purchase, provider);
  }

  private UUID recordAttempt(PurchaseEntity purchase, Provider provider) {
    if (purchase.getStatus() != PurchaseStatus.PENDING) {
      throw new DomainException(DomainErrorCode.CONFLICT, "Purchase already completed.");
    }
    return attempts
        .persist(
            new PaymentAttemptEntity(
                purchase.getId(),
                provider.name(),
                purchase.getAmountCents(),
                purchase.getCurrency(),
                BillingService.now()))
        .getId();
  }

  private PaymentAttemptEntity findAttempt(Provider provider, UUID id) {
    return forProvider(provider, attempts.findById(id));
  }

  private PaymentAttemptEntity lockAttempt(Provider provider, UUID id) {
    return forProvider(provider, attempts.lockById(id));
  }

  private static PaymentAttemptEntity forProvider(Provider provider, Optional<PaymentAttemptEntity> attempt) {
    return attempt.filter(payment -> payment.getProvider().equals(provider.name())).orElseThrow(Purchases::missing);
  }

  Attempt snapshot(Provider provider, UUID id) {
    var row = findAttempt(provider, id);
    return new Attempt(
        id,
        row.getPurchaseId(),
        row.getExpectedCents(),
        row.getCurrency(),
        row.getCheckoutId(),
        row.getTransactionId());
  }

  boolean needsDuplicateCorrection(Provider provider, UUID id) {
    var row = findAttempt(provider, id);
    if (row.getStatus() != PaymentAttemptStatus.DUPLICATE) {
      throw new DomainException(DomainErrorCode.CONFLICT, "Only duplicate charges can be corrected here.");
    }
    return row.getReversalId() == null;
  }

  void attach(Provider provider, UUID id, String checkoutId) {
    var row = lockAttempt(provider, id);
    if (row.getCheckoutId() != null && !checkoutId.equals(row.getCheckoutId())) {
      throw new DomainException(DomainErrorCode.CONFLICT, "Checkout already attached.");
    }
    row.attachCheckout(checkoutId);
  }

  void reversed(Provider provider, Reversed update) {
    var row = lockAttempt(provider, update.attemptId());
    if (row.getSettledAt() == null) {
      throw new DomainException(DomainErrorCode.CONFLICT, "Original payment has not been recorded.");
    }
    if (!row.getTransactionId().equals(update.transactionId())
        || row.getCollectedCents() != update.cents()
        || !row.getCurrency().equals(update.currency())
        || update.reversalId() == null
        || update.reversalId().isBlank()
        || update.reversalId().length() > 255) {
      throw new DomainException(DomainErrorCode.INVALID_INPUT, "Correction does not match the payment.");
    }
    if (row.getReversalId() == null) {
      row.reverse(update.reversalId(), BillingService.now());
    } else if (!row.getReversalId().equals(update.reversalId())) {
      throw new DomainException(DomainErrorCode.CONFLICT, "Payment already reversed.");
    }
  }

  public void failed(Provider provider, UUID id, String reason) {
    policy.requireProvider(provider, false);
    var attempt = lockAttempt(provider, id);
    if (attempt.getStatus() == PaymentAttemptStatus.PENDING) {
      attempt.fail(reason);
    }
  }

  public String settled(Provider provider, UUID id, String reference, int cents, String currency) {
    policy.requireProvider(provider, false);
    var initial = findAttempt(provider, id);
    UUID purchaseId = initial.getPurchaseId();
    UUID orgId = purchases.findById(purchaseId).orElseThrow(Purchases::missing).getOrganizationId();
    var org = organizations.lockById(orgId).orElseThrow(Purchases::missing);
    var purchase = purchases.lockById(purchaseId).orElseThrow(Purchases::missing);
    var attempt = lockAttempt(provider, id);
    if (reference == null
        || reference.isBlank()
        || reference.length() > 255
        || !attempt.getCurrency().equals(currency)
        || cents != attempt.getExpectedCents()
        || cents != purchase.getAmountCents()
        || !purchase.getCurrency().equals(currency)) {
      throw new DomainException(DomainErrorCode.INVALID_INPUT, "Payment does not match the purchase.");
    }
    if (attempt.getSettledAt() != null) {
      if (!reference.equals(attempt.getTransactionId())) {
        throw new DomainException(DomainErrorCode.CONFLICT, "Attempt already settled with a different payment.");
      }
      return attempt.getStatus().name();
    }
    var time = BillingService.now();
    boolean duplicate = purchase.getCompletedAt() != null;
    attempt.settle(reference, cents, time, duplicate);
    if (!duplicate) {
      billing.fulfill(org, purchase, time);
    }
    return attempt.getStatus().name();
  }
}
