package org.rallyboro.billing;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.rallyboro.RequestPages;
import org.rallyboro.billing.BillingPolicy.Offer;
import org.rallyboro.billing.BillingPolicy.Product;
import org.rallyboro.billing.BillingPolicy.Provider;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.domain.PurchaseStatus;
import org.rallyboro.domain.SystemAdminAuditAction;
import org.rallyboro.persistence.BillingJournal;
import org.rallyboro.persistence.CreditLedgerEntity;
import org.rallyboro.persistence.EventEntity;
import org.rallyboro.persistence.MutationReceiptEntity;
import org.rallyboro.persistence.OffsetPage;
import org.rallyboro.persistence.OrganizationEntity;
import org.rallyboro.persistence.PassLedgerEntity;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.PurchaseEntity;
import org.rallyboro.persistence.PurchaseRepository;
import org.rallyboro.persistence.ReceiptId;
import org.rallyboro.persistence.SystemAdminAuditEntity;
import org.rallyboro.persistence.SystemAdminAuditRepository;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.security.SecurityConfig;
import org.rallyboro.security.SystemAdministrators;
import org.rallyboro.staffing.DomainException;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class BillingService {
  public record Balance(int credits, String passExpiresAt) {}

  public record GrantInput(UUID organizationId, Product product, int quantity, String reason, UUID requestId) {}

  public record Sale(
      UUID id,
      Product product,
      int quantity,
      int amountCents,
      String currency,
      Integer taxCents,
      String status,
      String createdAt,
      String completedAt,
      boolean canResume) {}

  public record Account(Balance balance, List<Offer> catalog, List<Provider> providers, List<Sale> purchases) {}

  public enum Funding {
    FREE,
    REDEEMED,
    PASS,
    CREDIT_REQUIRED,
    UNCOVERED
  }

  private final BillingPolicy policy;
  private final SystemAdministrators admins;
  private final Access access;
  private final PersistenceRepositories data;
  private final PurchaseRepository purchases;
  private final BillingJournal journal;
  private final SystemAdminAuditRepository audit;

  public BillingService(
      BillingPolicy policy,
      SystemAdministrators admins,
      Access access,
      PersistenceRepositories data,
      PurchaseRepository purchases,
      BillingJournal journal,
      SystemAdminAuditRepository audit) {
    this.policy = policy;
    this.admins = admins;
    this.access = access;
    this.data = data;
    this.purchases = purchases;
    this.journal = journal;
    this.audit = audit;
  }

  static Instant now() {
    return Instant.now().truncatedTo(ChronoUnit.MICROS);
  }

  private static String timestamp(Instant instant) {
    return instant == null ? null : instant.toString();
  }

  private static Balance balance(OrganizationEntity org) {
    return new Balance(org.getEventCredits(), timestamp(org.getPassExpiresAt()));
  }

  private static DomainException missing() {
    return new DomainException(DomainErrorCode.NOT_FOUND, "Billing record unavailable.");
  }

  public List<Offer> evaluationPricing() {
    return policy.mode() == BillingPolicy.Mode.EVALUATION ? policy.evaluationPricing() : List.of();
  }

  public Account account(Actor actor, UUID organizationId, int offset) {
    policy.requireEnabled();
    Access.requireSession(actor);
    if (!RequestPages.validOffset(offset)) {
      throw new DomainException(DomainErrorCode.INVALID_INPUT, "Invalid purchase history offset.");
    }
    if (organizationId == null) {
      if (!access.personalHosting(actor)) {
        Access.denied();
      }
      var workspace = data.organizations().findByPersonalOwnerId(actor.id());
      if (workspace.isEmpty()) {
        return new Account(new Balance(0, null), policy.catalog(), policy.activeProviders(), List.of());
      }
      organizationId = workspace.get().getId();
    }
    var org = data.organizations().findById(organizationId).orElseThrow(BillingService::missing);
    if (org.getPersonalOwnerId() != null || !admins.allows(actor)) {
      access.requireOrganizer(actor, organizationId);
    }
    var history =
        purchases
            .findByOrganizationIdOrderByCreatedAtDescIdDesc(organizationId, new OffsetPage(21, offset, Sort.unsorted()))
            .stream()
            .map(p ->
                new Sale(
                    p.getId(),
                    Product.valueOf(p.getProductType()),
                    p.getQuantity(),
                    p.getAmountCents(),
                    p.getCurrency(),
                    p.getTaxCents(),
                    p.getStatus().name(),
                    timestamp(p.getCreatedAt()),
                    timestamp(p.getCompletedAt()),
                    p.getStatus() == PurchaseStatus.PENDING && p.getPurchaserId().equals(actor.id())))
            .toList();
    return new Account(balance(org), policy.catalog(), policy.activeProviders(), history);
  }

  @Transactional
  public Balance grant(Actor actor, GrantInput input) {
    policy.requireEnabled();
    admins.require(actor);
    access.write(actor);
    String reason = input.reason().strip();
    if (input.quantity() < 1 || reason.isEmpty() || reason.length() > 500) {
      throw new DomainException(
          DomainErrorCode.INVALID_INPUT, "Enter a positive quantity and a reason up to 500 characters.");
    }
    var org =
        data.organizations()
            .lockById(input.organizationId())
            .filter(orgRow -> orgRow.getPersonalOwnerId() == null)
            .orElseThrow(BillingService::missing);
    var receiptId = new ReceiptId(actor.id(), input.requestId());
    var fingerprint =
        SecurityConfig.digest("grant:" + org.getId() + ":" + input.product() + ":" + input.quantity() + ":" + reason);
    var previous = data.receipts().findById(receiptId);
    if (previous.isPresent()) {
      if (!previous.get().getFingerprint().equals(fingerprint)) {
        throw new DomainException(DomainErrorCode.CONFLICT, "Request ID already used for another action.");
      }
      return balance(org);
    }
    SystemAdminAuditAction action =
        input.product() == Product.PASS ? SystemAdminAuditAction.PASS_EXTENDED : SystemAdminAuditAction.CREDITS_GRANTED;
    var entry = audit.save(new SystemAdminAuditEntity(org.getId(), actor.id(), action, input.quantity(), reason));
    apply(org, actor.id(), input.product(), input.quantity(), null, entry.getId(), now());
    var receipt = new MutationReceiptEntity(receiptId);
    receipt.setFingerprint(fingerprint);
    receipt.setResultId(entry.getId());
    data.receipts().persist(receipt);
    return balance(org);
  }

  // Called only after the provider payment is verified and the organization and purchase locked.
  @Transactional(propagation = Propagation.MANDATORY)
  void fulfill(OrganizationEntity org, PurchaseEntity purchase, Instant time) {
    policy.requireEnabled();
    if (!org.getId().equals(purchase.getOrganizationId()) || purchase.getStatus() != PurchaseStatus.PENDING) {
      throw new DomainException(DomainErrorCode.CONFLICT, "Purchase unavailable for fulfillment.");
    }
    apply(
        org,
        purchase.getPurchaserId(),
        Product.valueOf(purchase.getProductType()),
        purchase.getQuantity(),
        purchase.getId(),
        null,
        time);
    purchase.complete(time);
  }

  private void apply(
      OrganizationEntity org, UUID actor, Product product, int quantity, UUID purchaseId, UUID grantId, Instant time) {
    if (product == Product.EVENT_CREDITS) {
      if (quantity > Integer.MAX_VALUE - org.getEventCredits()) {
        throw new DomainException(DomainErrorCode.INVALID_INPUT, "Credit balance exceeds the supported range.");
      }
      org.setEventCredits(org.getEventCredits() + quantity);
      journal.append(new CreditLedgerEntity(org.getId(), actor, time, quantity, purchaseId, grantId, null));
    } else {
      var before = org.getPassExpiresAt();
      var after = extend(before, time, quantity);
      org.setPassExpiresAt(after);
      journal.append(new PassLedgerEntity(org.getId(), actor, time, quantity, before, after, purchaseId, grantId));
    }
  }

  static Instant extend(Instant expiration, Instant time, int days) {
    var base = expiration != null && expiration.isAfter(time) ? expiration : time;
    var result = base.plus(days, ChronoUnit.DAYS);
    if (result.isAfter(BillingPolicy.MAX_EXPIRATION)) {
      throw new DomainException(DomainErrorCode.INVALID_INPUT, "Pass expiration exceeds the supported range.");
    }
    return result;
  }

  public static boolean restorable(EventEntity event, Instant now) {
    Instant cutoff = now.plus(1, ChronoUnit.DAYS);
    return event.isCreditRedeemed()
        && !event.isCancelled()
        && event.getOriginalPublishedStart() != null
        && !event.getOriginalPublishedStart().isBefore(cutoff)
        && !event.getStartsAt().isBefore(cutoff);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void restore(Actor actor, OrganizationEntity org, EventEntity event, Instant now) {
    if (!org.getId().equals(event.getOrganizationId()) || !restorable(event, now)) {
      throw missing();
    }
    org.setEventCredits(Math.incrementExact(org.getEventCredits()));
    event.markRestored();
    journal.append(new CreditLedgerEntity(org.getId(), actor.id(), now, 1, null, null, event.getId()));
  }

  // Check a proposed interval using only the already loaded operational state.
  public Funding funding(OrganizationEntity org, boolean redeemed, Instant start, Instant end) {
    if (!policy.enabled()) {
      return Funding.FREE;
    }
    if (!end.isAfter(start) || end.isAfter(start.plus(1, ChronoUnit.DAYS))) {
      throw new DomainException(DomainErrorCode.INVALID_INPUT, "Invalid event interval.");
    }
    if (redeemed) {
      return Funding.REDEEMED;
    }
    var expiration = org.getPassExpiresAt();
    if (expiration != null && expiration.isAfter(now()) && !end.isAfter(expiration)) {
      return Funding.PASS;
    }
    return org.getEventCredits() > 0 ? Funding.CREDIT_REQUIRED : Funding.UNCOVERED;
  }

  public boolean enabled() {
    return policy.enabled();
  }

  /** Caller locks the organization before the existing occurrence, or creates a new occurrence in this transaction. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void fundOccurrence(Actor actor, OrganizationEntity org, EventEntity event, boolean confirmCredit) {
    if (!policy.enabled()) {
      return;
    }
    if (!event.getOrganizationId().equals(org.getId())) {
      throw missing();
    }
    var result = funding(org, event.isCreditRedeemed(), event.getStartsAt(), event.getEndsAt());
    if (result == Funding.UNCOVERED) {
      throw new DomainException(
          DomainErrorCode.COVERAGE_REQUIRED,
          "This event needs one event credit or a pass covering its entire schedule.");
    }
    if (result != Funding.CREDIT_REQUIRED) {
      return;
    }
    if (!confirmCredit) {
      throw new DomainException(
          DomainErrorCode.CREDIT_CONFIRMATION_REQUIRED,
          "Use one credit for this event? "
              + "Cancel at least 24 hours before both the original and current starts to recover this credit.");
    }
    org.setEventCredits(org.getEventCredits() - 1);
    event.markCreditRedeemed();
    journal.append(new CreditLedgerEntity(org.getId(), actor.id(), now(), -1, null, null, event.getId()));
  }
}
