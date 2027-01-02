package org.rallyboro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.rallyboro.ConcurrentRequests.attempt;
import static org.rallyboro.ConcurrentRequests.race;
import static org.rallyboro.billing.BillingPolicy.Product.EVENT_CREDITS;
import static org.rallyboro.billing.BillingPolicy.Product.PASS;
import static org.rallyboro.billing.BillingPolicy.Provider.PAYPAL;
import static org.rallyboro.billing.BillingPolicy.Provider.STRIPE;

import jakarta.persistence.EntityManagerFactory;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.rallyboro.billing.BillingPolicy.Provider;
import org.rallyboro.billing.BillingService;
import org.rallyboro.billing.BillingService.Funding;
import org.rallyboro.billing.BillingService.GrantInput;
import org.rallyboro.billing.PaymentProvider.CheckoutNotice;
import org.rallyboro.billing.PaymentProvider.Paid;
import org.rallyboro.billing.PaymentProvider.Reversed;
import org.rallyboro.billing.Payments;
import org.rallyboro.billing.PersonalTransfers;
import org.rallyboro.billing.PersonalTransfers.Selection;
import org.rallyboro.billing.Purchases;
import org.rallyboro.billing.Purchases.CheckoutInput;
import org.rallyboro.persistence.EventEntity;
import org.rallyboro.persistence.OrganizationRepository;
import org.rallyboro.persistence.WorkspaceTransferEntity.Kind;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.staffing.Cancellations;
import org.rallyboro.staffing.DomainException;
import org.rallyboro.staffing.Models.EventData;
import org.rallyboro.staffing.Models.EventInput;
import org.rallyboro.staffing.StaffingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@ActiveProfiles("synthetic-payments")
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "rallyboro.personal-hosting-enabled=true",
      "rallyboro.billing-mode=ENABLED",
      "rallyboro.stripe-status=ACTIVE",
      "rallyboro.paypal-status=ACTIVE",
      "rallyboro.system-administrators=7563ace3-218b-4931-8ad5-661f36b08116"
    })
class BillingTest extends PostgresIntegrationTest {
  @TestConfiguration
  static class Providers {
    @Bean
    TestPaymentProvider stripe() {
      return new TestPaymentProvider(STRIPE);
    }

    @Bean
    TestPaymentProvider paypal() {
      return new TestPaymentProvider(PAYPAL);
    }
  }

  @LocalServerPort int port;
  @Autowired Payments payments;
  @Autowired TestPaymentProvider stripe;
  @Autowired BillingService billing;
  @Autowired Purchases purchases;
  @Autowired OrganizationRepository organizations;
  @Autowired Cancellations cancellations;

  @Autowired StaffingService staffing;

  @Autowired JdbcTemplate db;
  private static final Actor ADMIN =
      new Actor(UUID.fromString("7563ace3-218b-4931-8ad5-661f36b08116"), null, false, true);
  private final Actor owner = new Actor(UUID.randomUUID(), null, false, true);
  private final UUID org = UUID.randomUUID();

  @BeforeAll
  static void admin(@Autowired JdbcTemplate db) {
    new TestAccounts(db, UUID.randomUUID()).add(ADMIN.id(), "admin", "Administrator", "test-only", false);
  }

  @BeforeEach
  void organization() {
    new TestAccounts(db, org).add(owner.id(), "u" + owner.id().toString().substring(0, 12), "Owner", "test-only", true);
  }

  @Test
  void funding_LoadedOrganization_UsesNoLedgerOrOtherQueries(@Autowired EntityManagerFactory factory) {
    billing.grant(ADMIN, new GrantInput(org, EVENT_CREDITS, 10, "Test", UUID.randomUUID()));
    var row = organizations.findById(org).orElseThrow();
    var stats = factory.unwrap(SessionFactory.class).getStatistics();
    boolean previous = stats.isStatisticsEnabled();
    stats.setStatisticsEnabled(true);
    try {
      stats.clear();
      var start = Instant.now().plusSeconds(3600);
      assertThat(billing.funding(row, false, start, start.plusSeconds(3600))).isEqualTo(Funding.CREDIT_REQUIRED);
      assertThat(stats.getPrepareStatementCount()).isZero();
    } finally {
      stats.setStatisticsEnabled(previous);
    }
  }

  @Test
  void grant_AdministratorRetry_UpdatesOnceWithoutPurchase() {
    var input = new GrantInput(org, EVENT_CREDITS, 5, "Community outreach", UUID.randomUUID());
    assertThatThrownBy(() -> billing.grant(owner, input)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> billing.grant(new Actor(ADMIN.id(), null, true, true), input))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> billing.grant(ADMIN, new GrantInput(org, PASS, 1, " ", UUID.randomUUID())))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> billing.grant(ADMIN, new GrantInput(org, PASS, -1, "x", UUID.randomUUID())))
        .isInstanceOf(DomainException.class);
    assertThat(billing.grant(ADMIN, input).credits()).isEqualTo(5);
    assertThat(billing.grant(ADMIN, input).credits()).isEqualTo(5);
    assertThatThrownBy(() -> billing.grant(ADMIN, new GrantInput(org, PASS, 5, "x", input.requestId())))
        .isInstanceOf(DomainException.class);
    var account = billing.account(owner, org, 0);
    assertThat(account.purchases()).isEmpty();
    assertThat(account.catalog()).hasSize(7);
    assertThatThrownBy(() -> purchases.create(ADMIN, org, PASS, 32, null)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> purchases.create(owner, org, PASS, 31, null)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> purchases.create(owner, org, EVENT_CREDITS, 1, 101)).isInstanceOf(DomainException.class);
    assertThat(
            db.queryForObject(
                """
                SELECT a.reason FROM credit_ledger l JOIN system_admin_audit a ON a.id=l.grant_id
                WHERE l.organization_id=? AND a.actor_id=? AND l.delta=5
                """,
                String.class,
                org,
                ADMIN.id()))
        .isEqualTo("Community outreach");
    assertThatThrownBy(() -> billing.account(owner, UUID.randomUUID(), 0)).isInstanceOf(DomainException.class);
  }

  @Test
  void grant_ConcurrentExtensions_AddsElapsedDaysFromActiveOrExpiredCoverage() throws Exception {
    db.update("UPDATE organization SET pass_expires_at='2020-01-01' WHERE id=?", org);
    Instant start = Instant.now().minusSeconds(1);
    var expiration =
        Instant.parse(billing.grant(ADMIN, new GrantInput(org, PASS, 32, "Pilot", UUID.randomUUID())).passExpiresAt());
    assertThat(expiration).isBetween(start.plus(Duration.ofDays(32)), Instant.now().plus(Duration.ofDays(32)));
    race(
        () -> billing.grant(ADMIN, new GrantInput(org, PASS, 92, "Quarter", UUID.randomUUID())),
        () -> billing.grant(ADMIN, new GrantInput(org, PASS, 366, "Year", UUID.randomUUID())));
    var row = organizations.findById(org).orElseThrow();
    var end = expiration.plus(Duration.ofDays(458));
    assertThat(row.getPassExpiresAt()).isEqualTo(end);
    assertThat(billing.funding(row, false, end.minusSeconds(3600), end)).isEqualTo(Funding.PASS);
    assertThat(billing.funding(row, false, end.minusSeconds(3600), end.plusSeconds(1))).isEqualTo(Funding.UNCOVERED);
    assertThat(billing.funding(row, true, end, end.plusSeconds(1))).isEqualTo(Funding.REDEEMED);
  }

  @Test
  void settled_TwoSuccessfulAttempts_RecordsBothButFulfillsExactlyOnce() throws Exception {
    var purchase = purchases.create(owner, org, EVENT_CREDITS, 10, 45);
    var card = purchases.attempt(owner, purchase, STRIPE);
    var wallet = purchases.attempt(owner, purchase, PAYPAL);
    assertThatThrownBy(() -> purchases.settled(STRIPE, card, "a", 899, "USD")).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> purchases.settled(STRIPE, card, "a", 900, "EUR")).isInstanceOf(DomainException.class);
    purchases.failed(STRIPE, card, "Timeout");
    var results =
        race(
            () -> purchases.settled(STRIPE, card, "a", 900, "USD"),
            () -> purchases.settled(PAYPAL, wallet, "a", 900, "USD"));
    assertThat(results).containsExactlyInAnyOrder("SETTLED", "DUPLICATE");
    assertThat(purchases.settled(STRIPE, card, "a", 900, "USD")).isEqualTo(results.getFirst());
    var account = billing.account(ADMIN, org, 0);
    assertThat(account.balance().credits()).isEqualTo(10);
    assertThat(account.purchases()).hasSize(1);
    assertThat(account.purchases().getFirst().taxCents()).isEqualTo(45);
    assertThat(account.purchases().getFirst().amountCents()).isEqualTo(900);
    assertThat(account.purchases().getFirst().status()).isEqualTo("COMPLETED");
    var pass = purchases.create(owner, org, PASS, 32, null);
    var attempt = purchases.attempt(owner, pass, STRIPE);
    assertThatThrownBy(() -> purchases.settled(STRIPE, attempt, "a", 499, "USD"))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThat(billing.account(owner, org, 0).balance().passExpiresAt()).isNull();
    purchases.settled(STRIPE, attempt, "b", 499, "USD");
    assertThat(billing.account(owner, org, 0).balance().passExpiresAt()).isNotNull();
  }

  private int notifyStripe(String token, String signature) throws Exception {
    var request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/billing/webhooks/stripe"))
            .header("X-Test-Signature", signature)
            .POST(HttpRequest.BodyPublishers.ofString(token))
            .build();
    try (var client = HttpClient.newHttpClient()) {
      return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }
  }

  @Test
  void checkout_FirstPersonalPurchase_SeparatesBalancesHistoryAndProviderReturn() {
    var empty = billing.account(owner, null, 0);
    assertThat(empty.balance().credits()).isZero();
    assertThat(empty.catalog()).isEqualTo(billing.account(owner, org, 0).catalog());
    assertThat(organizations.findByPersonalOwnerId(owner.id())).isEmpty();
    var badPrice = new CheckoutInput(null, EVENT_CREDITS, 10, 1, STRIPE, null, UUID.randomUUID());
    assertThatThrownBy(() -> payments.checkout(owner, badPrice)).isInstanceOf(DomainException.class);
    assertThat(organizations.findByPersonalOwnerId(owner.id())).isEmpty();
    var input = new CheckoutInput(null, EVENT_CREDITS, 10, 900, STRIPE, null, UUID.randomUUID());
    var key = new Actor(owner.id(), null, true, true);
    assertThatThrownBy(() -> payments.checkout(key, input)).isInstanceOf(DomainException.class);
    var card = payments.checkout(owner, input);
    var personal = staffing.viewer(owner).personalWorkspaceId();
    assertThat(card.redirect().getQuery()).contains("organization=" + personal);
    assertThatThrownBy(() -> payments.checkout(owner, input)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> payments.checkout(owner, checkout(card.purchaseId(), PAYPAL)))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> billing.account(ADMIN, personal, 0)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> billing.account(key, personal, 0)).isInstanceOf(DomainException.class);
    var retry =
        payments.checkout(
            owner, new CheckoutInput(null, EVENT_CREDITS, 10, 900, PAYPAL, card.purchaseId(), UUID.randomUUID()));
    var reference = retry.attemptId().toString();
    purchases.settled(PAYPAL, retry.attemptId(), reference, 900, "USD");
    purchases.settled(PAYPAL, retry.attemptId(), reference, 900, "USD");
    assertThat(billing.account(owner, null, 0).purchases()).hasSize(1);
    assertThat(billing.account(owner, personal, 0).balance().credits()).isEqualTo(10);
    assertThat(billing.account(owner, org, 0).purchases()).isEmpty();
    assertThat(billing.account(owner, org, 0).balance().credits()).isZero();
    String date = LocalDate.now(ZoneOffset.UTC).plusDays(10).toString();
    var draft =
        staffing.saveEvent(owner, new EventInput(null, null, "Party", "", "", date, "UTC", "HIDDEN", false, null));
    var publish = new EventInput(draft.id(), personal, "Party", "", "", date, "UTC", "PRIVATE", true, draft.revision());
    assertThatThrownBy(() -> staffing.saveEvent(owner, publish)).isInstanceOf(DomainException.class);
    staffing.saveEvent(owner, publish, true);
    assertThat(billing.account(owner, null, 0).balance().credits()).isEqualTo(9);
    var selection = new Cancellations.Selection(List.of(draft.id()), null);
    cancellations.cancel(owner, selection, cancellations.preview(owner, selection).version(), null);
    assertThat(billing.account(owner, null, 0).balance().credits()).isEqualTo(10);
  }

  @Test
  void checkout_ConcurrentFirstPassAndDraft_ReusesWorkspaceAndExtendsOnlyPersonalCoverage() throws Exception {
    String date = LocalDate.now(ZoneOffset.UTC).plusDays(10).toString();
    var input = new CheckoutInput(null, PASS, 32, 499, STRIPE, null, UUID.randomUUID());
    var ids =
        race(
            () -> payments.checkout(owner, input).attemptId(),
            () ->
                staffing
                    .saveEvent(owner, new EventInput(null, null, "Party", "", "", date, "UTC", "HIDDEN", false, null))
                    .id());
    var draft = staffing.event(owner, ids.getLast());
    assertThat(draft.organizationId()).isEqualTo(staffing.viewer(owner).personalWorkspaceId());
    purchases.settled(STRIPE, ids.getFirst(), ids.getFirst().toString(), 499, "USD");
    var before = Instant.parse(billing.account(owner, null, 0).balance().passExpiresAt());
    var next = payments.checkout(owner, new CheckoutInput(null, PASS, 32, 499, PAYPAL, null, UUID.randomUUID()));
    purchases.settled(PAYPAL, next.attemptId(), next.attemptId().toString(), 499, "USD");
    assertThat(Instant.parse(billing.account(owner, null, 0).balance().passExpiresAt()))
        .isEqualTo(before.plus(Duration.ofDays(32)));
    assertThat(billing.account(owner, org, 0).balance().passExpiresAt()).isNull();
    staffing.saveEvent(
        owner,
        new EventInput(
            draft.id(), draft.organizationId(), "Party", "", "", date, "UTC", "PRIVATE", true, draft.revision()));
  }

  @Autowired PersonalTransfers transfers;

  private EventData personalDraft(int days) {
    return staffing.saveEvent(
        owner,
        new EventInput(
            null,
            null,
            "Dinner",
            "",
            "",
            LocalDate.now(ZoneOffset.UTC).plusDays(days).toString(),
            "UTC",
            "HIDDEN",
            false,
            null));
  }

  private EventData publishPersonal(EventData event) {
    return staffing.saveEvent(
        owner,
        new EventInput(
            event.id(),
            event.organizationId(),
            event.title(),
            "",
            "",
            event.eventDate(),
            "UTC",
            "PRIVATE",
            true,
            event.revision()),
        true);
  }

  private void payPersonal(CheckoutInput input) {
    var attempt = payments.checkout(owner, input).attemptId();
    purchases.settled(input.provider(), attempt, attempt.toString(), input.amountCents(), "USD");
  }

  @Test
  void confirm_CreditMove_RejectsOverdraftDuplicateAndPartialLedgerWrites() throws Exception {
    payPersonal(new CheckoutInput(null, EVENT_CREDITS, 10, 900, STRIPE, null, UUID.randomUUID()));
    var request = new Selection(Kind.CREDITS, org, null, null, 4);
    var preview = transfers.preview(owner, request);
    var id = UUID.randomUUID();
    db.execute("ALTER TABLE credit_ledger ADD CONSTRAINT fail_transfer CHECK(transfer_id IS NULL OR delta<>4)");
    try {
      assertThatThrownBy(() -> transfers.confirm(owner, request, preview.version(), id))
          .isInstanceOf(DataIntegrityViolationException.class);
    } finally {
      db.execute("ALTER TABLE credit_ledger DROP CONSTRAINT fail_transfer");
    }
    assertThat(billing.account(owner, null, 0).balance().credits()).isEqualTo(10);
    assertThat(billing.account(owner, org, 0).balance().credits()).isZero();
    var results =
        race(
            () -> attempt("CONFLICT", () -> transfers.confirm(owner, request, preview.version(), id)),
            () -> attempt("CONFLICT", () -> transfers.confirm(owner, request, preview.version(), id)));
    assertThat(results).containsExactlyInAnyOrder(true, false);
    assertThat(billing.account(owner, null, 0).balance().credits()).isEqualTo(6);
    assertThat(billing.account(owner, org, 0).balance().credits()).isEqualTo(4);
    assertThat(billing.account(owner, org, 0).purchases()).isEmpty();
    assertThat(billing.account(owner, null, 0).purchases()).hasSize(1);
    assertThat(db.queryForList("SELECT delta FROM credit_ledger WHERE transfer_id=?", Integer.class, id))
        .containsExactlyInAnyOrder(-4, 4);
    assertThatThrownBy(() -> transfers.preview(owner, new Selection(Kind.CREDITS, org, null, null, 7)))
        .isInstanceOf(DomainException.class);
  }

  @Test
  void confirm_TransferredRedemption_RestoresOnlyAtDestination() {
    payPersonal(new CheckoutInput(null, EVENT_CREDITS, 10, 900, STRIPE, null, UUID.randomUUID()));
    var event = publishPersonal(personalDraft(10));
    var move = new Selection(Kind.EVENT, org, event.id(), null, 0);
    transfers.confirm(owner, move, transfers.preview(owner, move).version(), UUID.randomUUID());
    var cancel = new Cancellations.Selection(List.of(event.id()), null);
    cancellations.cancel(owner, cancel, cancellations.preview(owner, cancel).version(), null);
    assertThat(billing.account(owner, null, 0).balance().credits()).isEqualTo(9);
    assertThat(billing.account(owner, org, 0).balance().credits()).isEqualTo(1);
  }

  @Test
  void confirm_PassWithMixedSeries_MovesExactTimeAndRequiredDatesOnly() {
    payPersonal(new CheckoutInput(null, EVENT_CREDITS, 10, 900, STRIPE, null, UUID.randomUUID()));
    var credit = publishPersonal(personalDraft(5));
    var next =
        staffing
            .addEventDates(
                owner,
                credit.id(),
                credit.revision(),
                List.of(LocalDate.parse(credit.eventDate()).plusDays(4).toString()))
            .getFirst();
    var other = personalDraft(6);
    payPersonal(new CheckoutInput(null, PASS, 32, 499, STRIPE, null, UUID.randomUUID()));
    var pass = publishPersonal(next);
    var end = Instant.parse(pass.endsAt());
    db.update(
        "UPDATE organization SET event_credits=3, pass_expires_at=? WHERE id=?",
        Timestamp.from(end.minusSeconds(60)),
        org);
    var move = new Selection(Kind.EVENT, org, credit.id(), null, 0);
    var failed = transfers.preview(owner, move);
    assertThatThrownBy(() -> transfers.confirm(owner, move, failed.version(), UUID.randomUUID()))
        .isInstanceOf(DomainException.class);
    assertThat(billing.account(owner, org, 0).balance().credits()).isEqualTo(3);
    db.update("UPDATE organization SET pass_expires_at=? WHERE id=?", Timestamp.from(end), org);
    assertThat(transfers.preview(owner, move).events().getLast().coverage()).isEqualTo(PersonalTransfers.Coverage.PASS);
    var input = new Selection(Kind.PASS, org, null, null, 0);
    var review = transfers.preview(owner, input);
    var id = transfers.confirm(owner, input, review.version(), UUID.randomUUID());
    assertThat(db.queryForObject("SELECT count(*) FROM pass_ledger WHERE transfer_id=?", Integer.class, id))
        .isEqualTo(2);
    assertThat(
            db.queryForObject(
                """
                SELECT new_expiration = previous_expiration + (CAST(? AS timestamptz) - created_at)
                FROM pass_ledger WHERE transfer_id=? AND organization_id=?
                """,
                Boolean.class,
                review.personalExpiry(),
                id,
                org))
        .isTrue();
    assertThat(billing.account(owner, null, 0).balance().passExpiresAt()).isNull();
    assertThat(staffing.event(owner, credit.id()).organizationId()).isEqualTo(org);
    assertThat(staffing.event(owner, pass.id()).organizationId()).isEqualTo(org);
    assertThat(staffing.event(owner, other.id()).organizationId()).isEqualTo(other.organizationId());
    assertThatThrownBy(() -> transfers.preview(owner, input)).isInstanceOf(DomainException.class);
  }

  private CheckoutInput checkout(UUID purchase, Provider provider) {
    return new CheckoutInput(org, EVENT_CREDITS, 10, 900, provider, purchase, UUID.randomUUID());
  }

  @Test
  void checkout_InvalidPriceOrUnauthorizedSession_NoPurchaseCreated() {
    var invalid = new CheckoutInput(org, EVENT_CREDITS, 10, 1, STRIPE, null, UUID.randomUUID());
    assertThatThrownBy(() -> payments.checkout(owner, invalid)).isInstanceOf(DomainException.class);
    var input = checkout(null, STRIPE);
    assertThatThrownBy(() -> payments.checkout(ADMIN, input)).isInstanceOf(DomainException.class);
    var agent = new Actor(owner.id(), org, true, true);
    assertThatThrownBy(() -> payments.checkout(agent, input)).isInstanceOf(DomainException.class);
    assertThat(billing.account(owner, org, 0).purchases()).isEmpty();
  }

  @Test
  void checkout_OrganizerSwitchesMethods_ReusesPendingPurchaseAndGuardsReplay() {
    db.update("UPDATE membership SET can_manage = false WHERE user_id = ?", owner.id());
    var input = checkout(null, STRIPE);
    var card = payments.checkout(owner, input);
    assertThatThrownBy(() -> payments.checkout(owner, input)).isInstanceOf(DomainException.class);
    var account = billing.account(owner, org, 0);
    assertThat(account.providers()).containsExactly(STRIPE, PAYPAL);
    assertThat(account.balance().credits()).isZero();
    assertThat(account.purchases()).singleElement().satisfies(sale -> assertThat(sale.canResume()).isTrue());
    assertThat(billing.account(ADMIN, org, 0).purchases().getFirst().canResume()).isFalse();
    var paypal = payments.checkout(owner, checkout(card.purchaseId(), PAYPAL));
    assertThat(paypal.purchaseId()).isEqualTo(card.purchaseId());
    assertThat(paypal.attemptId()).isNotEqualTo(card.attemptId());
    purchases.settled(PAYPAL, paypal.attemptId(), paypal.attemptId().toString(), 900, "USD");
    assertThatThrownBy(() -> payments.checkout(owner, checkout(card.purchaseId(), STRIPE)))
        .isInstanceOf(DomainException.class);
    var paid = billing.account(owner, org, 0);
    assertThat(paid.purchases()).singleElement().satisfies(sale -> assertThat(sale.canResume()).isFalse());
    assertThat(paid.balance().credits()).isEqualTo(10);
  }

  @Test
  void webhook_ConcurrentLookupAndReplay_FulfillsExactlyOnce() throws Exception {
    var purchase = purchases.create(owner, org, EVENT_CREDITS, 10, null);
    var session = payments.checkout(owner, checkout(purchase, STRIPE));
    var id = session.attemptId();
    assertThat(session.redirect().getHost()).isEqualTo("checkout.invalid");
    payments.reconcile(STRIPE, id);
    String token = id.toString();
    var paid = new Paid(id, token, 900, "USD");
    stripe.events.put(token, paid);
    assertThat(notifyStripe(token, "invalid")).isEqualTo(400);
    assertThat(notifyStripe(token + " ", token)).isEqualTo(400);
    stripe.events.put(token, new Paid(id, token, 899, "USD"));
    assertThat(notifyStripe(token, token)).isEqualTo(400);
    stripe.results.put(id, new Paid(UUID.randomUUID(), token, 900, "USD"));
    assertThatThrownBy(() -> payments.reconcile(STRIPE, id)).isInstanceOf(DomainException.class);
    assertThat(billing.account(owner, org, 0).balance().credits()).isZero();
    stripe.events.put(token, paid);
    stripe.results.put(id, paid);
    assertThat(
            race(
                () -> notifyStripe(token, token),
                () -> {
                  payments.reconcile(STRIPE, id);
                  return 204;
                }))
        .containsOnly(204);
    assertThat(notifyStripe(token, token)).isEqualTo(204);
    assertThat(billing.account(owner, org, 0).balance().credits()).isEqualTo(10);
  }

  @Test
  void webhook_MissingCheckoutId_AttachesOnceAndReconciles() throws Exception {
    var purchase = purchases.create(owner, org, EVENT_CREDITS, 10, null);
    var id = purchases.attempt(owner, purchase, STRIPE);
    String token = id.toString();
    stripe.events.put(token, new CheckoutNotice(id, "session-" + id));
    stripe.results.put(id, new Paid(id, token, 900, "USD"));
    assertThat(notifyStripe(token, token)).isEqualTo(204);
    assertThat(notifyStripe(token, token)).isEqualTo(204);
    stripe.events.put(token, new CheckoutNotice(id, "different"));
    assertThat(notifyStripe(token, token)).isEqualTo(503);
    assertThat(billing.account(owner, org, 0).balance().credits()).isEqualTo(10);
  }

  @Test
  void reconcile_CheckoutResponseLost_RecoversByAttemptWithoutSessionReference() {
    var purchase = purchases.create(owner, org, EVENT_CREDITS, 10, null);
    var id = purchases.attempt(owner, purchase, STRIPE);
    stripe.results.put(id, new Paid(id, id.toString(), 900, "USD"));
    payments.reconcile(STRIPE, id);
    payments.reconcile(STRIPE, id);
    assertThat(billing.account(owner, org, 0).balance().credits()).isEqualTo(10);
  }

  @Test
  void correctDuplicate_ReplayedCorrection_PreservesPaymentAndOriginalGrant() {
    var purchase = purchases.create(owner, org, EVENT_CREDITS, 10, null);
    var first = payments.checkout(owner, checkout(purchase, PAYPAL)).attemptId();
    var second = payments.checkout(owner, checkout(purchase, STRIPE)).attemptId();
    purchases.settled(PAYPAL, first, first.toString(), 900, "USD");
    stripe.results.put(second, new Paid(second, second.toString(), 900, "USD"));
    payments.reconcile(STRIPE, second);
    assertThatThrownBy(() -> payments.correctDuplicate(PAYPAL, first)).isInstanceOf(DomainException.class);
    stripe.results.put(second, new Reversed(second, "wrong", 900, "USD", "bad"));
    assertThatThrownBy(() -> payments.reconcile(STRIPE, second)).isInstanceOf(DomainException.class);
    payments.correctDuplicate(STRIPE, second);
    payments.correctDuplicate(STRIPE, second);
    assertThat(
            db.queryForObject(
                """
                SELECT reversal_id FROM payment_attempt WHERE id=? AND status='DUPLICATE'
                AND transaction_id=? AND reversed_at IS NOT NULL
                """,
                String.class,
                second,
                second.toString()))
        .isEqualTo("reversal-" + second);
    assertThat(billing.account(owner, org, 0).balance().credits()).isEqualTo(10);
  }

  private EventInput eventInput(EventData event, int days, String visibility, boolean open) {
    return new EventInput(
        event == null ? null : event.id(),
        org,
        "Event",
        "",
        "",
        LocalDate.now(ZoneOffset.UTC).plusDays(days).toString(),
        "UTC",
        visibility,
        open,
        event == null ? null : event.revision());
  }

  private boolean publish(EventData draft) {
    try {
      staffing.saveEvent(owner, eventInput(draft, 10, "PRIVATE", true), true);
      return true;
    } catch (DomainException e) {
      assertThat(e.code()).isEqualTo("COVERAGE_REQUIRED");
      return false;
    }
  }

  @Test
  void saveEvent_LastCredit_OnlyOneConcurrentPublicationSucceeds() throws Exception {
    var a = staffing.saveEvent(owner, eventInput(null, 10, "HIDDEN", false));
    var b = staffing.saveEvent(owner, eventInput(null, 10, "HIDDEN", false));
    billing.grant(ADMIN, new GrantInput(org, EVENT_CREDITS, 1, "Test", UUID.randomUUID()));
    var result = race(() -> publish(a), () -> publish(b));
    assertThat(result).containsExactlyInAnyOrder(true, false);
    var winner = result.getFirst() ? a : b;
    assertThat(staffing.event(owner, winner.id()).published()).isTrue();
    assertThat(staffing.event(owner, result.getFirst() ? b.id() : a.id()).published()).isFalse();
    assertThatThrownBy(() -> staffing.saveEvent(owner, eventInput(winner, 10, "PRIVATE", true), true))
        .isInstanceOfSatisfying(DomainException.class, error -> assertThat(error.code()).isEqualTo("CONFLICT"));
    assertThat(billing.account(owner, org, 0).balance().credits()).isZero();
    assertThat(
            db.queryForObject(
                "SELECT count(*) FROM credit_ledger WHERE organization_id=? AND delta=-1", Integer.class, org))
        .isOne();
  }

  @Test
  void saveEvent_CreditRequiresConfirmation_RedemptionSurvivesMovingAndCannotUnpublish() {
    billing.grant(ADMIN, new GrantInput(org, EVENT_CREDITS, 2, "Test", UUID.randomUUID()));
    var input = eventInput(null, 5, "PUBLIC", false);
    assertThatThrownBy(() -> staffing.saveEvent(owner, input))
        .isInstanceOfSatisfying(
            DomainException.class, error -> assertThat(error.code()).isEqualTo("CREDIT_CONFIRMATION_REQUIRED"));
    assertThat(billing.account(owner, org, 0).balance().credits()).isEqualTo(2);
    var published = staffing.saveEvent(owner, input, true);
    var moved = staffing.saveEvent(owner, eventInput(published, 6, "PRIVATE", true));
    assertThatThrownBy(() -> staffing.saveEvent(owner, eventInput(moved, 6, "HIDDEN", false)))
        .isInstanceOf(DomainException.class);
    var again = staffing.saveEvent(owner, eventInput(moved, 7, "PRIVATE", false));
    assertThat(again.published()).isTrue();
    assertThat(billing.account(owner, org, 0).balance().credits()).isOne();
  }

  @Test
  void saveEvent_PassPrecedesCredit_UnconfirmedMovePreservesSchedule() {
    billing.grant(ADMIN, new GrantInput(org, PASS, 32, "Test", UUID.randomUUID()));
    billing.grant(ADMIN, new GrantInput(org, EVENT_CREDITS, 1, "Test", UUID.randomUUID()));
    var covered = staffing.saveEvent(owner, eventInput(null, 5, "PRIVATE", false), true);
    var move = eventInput(covered, 60, "PRIVATE", false);
    assertThatThrownBy(() -> staffing.saveEvent(owner, move)).isInstanceOf(DomainException.class);
    assertThat(staffing.event(owner, covered.id()).startsAt()).isEqualTo(covered.startsAt());
    assertThat(billing.account(owner, org, 0).balance().credits()).isOne();
    staffing.saveEvent(owner, move, true);
    assertThat(billing.account(owner, org, 0).balance().credits()).isZero();
  }

  @Test
  void saveEvent_PassExpired_SignupToggleStaysFreeButMovingRequiresCoverage() {
    billing.grant(ADMIN, new GrantInput(org, PASS, 32, "Test", UUID.randomUUID()));
    var published = staffing.saveEvent(owner, eventInput(null, 5, "PRIVATE", false));
    db.update("UPDATE organization SET pass_expires_at = null WHERE id = ?", org);
    var open = staffing.saveEvent(owner, eventInput(published, 5, "PRIVATE", true));
    assertThatThrownBy(() -> staffing.saveEvent(owner, eventInput(open, 8, "PRIVATE", true), true))
        .isInstanceOfSatisfying(
            DomainException.class, error -> assertThat(error.code()).isEqualTo("COVERAGE_REQUIRED"));
    assertThat(staffing.event(owner, open.id()).published()).isTrue();
  }

  @Test
  void saveEvent_RedemptionAuditRejected_RollsBackPublicationAndCredit() {
    var draft = staffing.saveEvent(owner, eventInput(null, 5, "HIDDEN", false));
    billing.grant(ADMIN, new GrantInput(org, EVENT_CREDITS, 1, "Test", UUID.randomUUID()));
    // Simulate an inconsistent legacy entry to exercise the unique redemption constraint.
    db.update(
        """
        INSERT INTO credit_ledger (id, organization_id, actor_id, created_at, delta, event_id)
        VALUES (?, ?, ?, now(), -1, ?)
        """,
        UUID.randomUUID(),
        org,
        owner.id(),
        draft.id());
    assertThatThrownBy(() -> staffing.saveEvent(owner, eventInput(draft, 5, "PRIVATE", false), true))
        .isInstanceOf(DataIntegrityViolationException.class);
    var unchanged = staffing.event(owner, draft.id());
    assertThat(unchanged.published()).isFalse();
    assertThat(unchanged.revision()).isEqualTo(draft.revision());
    assertThat(billing.account(owner, org, 0).balance().credits()).isOne();
  }

  @Test
  void grant_ConflictingAuditConstraint_RollsBackBalanceAndReceipt() {
    db.execute("ALTER TABLE credit_ledger ADD CONSTRAINT reject_test CHECK(delta <> 23)");
    var input = new GrantInput(org, EVENT_CREDITS, 23, "Test", UUID.randomUUID());
    try {
      assertThatThrownBy(() -> billing.grant(ADMIN, input)).isInstanceOf(DataIntegrityViolationException.class);
      assertThat(billing.account(owner, org, 0).balance().credits()).isZero();
      assertThat(
              db.queryForObject("SELECT count(*) FROM system_admin_audit WHERE organization_id=?", Integer.class, org))
          .isZero();
    } finally {
      db.execute("ALTER TABLE credit_ledger DROP CONSTRAINT reject_test");
    }
    assertThat(billing.grant(ADMIN, input).credits()).isEqualTo(23);
  }

  @Test
  void cancel_CreditFundedEvent_ReturnsOneCreditAndPreservesDebit() {
    billing.grant(ADMIN, new GrantInput(org, EVENT_CREDITS, 1, "Test", UUID.randomUUID()));
    var event = staffing.saveEvent(owner, eventInput(null, 5, "PRIVATE", false), true);
    var selection = new Cancellations.Selection(List.of(event.id()), null);
    var impact = cancellations.preview(owner, selection);
    assertThat(impact.credits()).isOne();
    cancellations.cancel(owner, selection, impact.version(), null);
    assertThatThrownBy(() -> cancellations.cancel(owner, selection, impact.version(), null))
        .isInstanceOf(DomainException.class);
    assertThat(billing.account(owner, org, 0).balance().credits()).isOne();
    assertThat(
            db.queryForList(
                "SELECT delta FROM credit_ledger WHERE event_id=? ORDER BY delta", Integer.class, event.id()))
        .containsExactly(-1, 1);
  }

  @Test
  void restorable_RescheduledEvent_RequiresFullDayBeforeBothStarts() {
    var now = Instant.parse("2032-05-01T00:00:00Z");
    var cutoff = now.plus(Duration.ofDays(1));
    var event = new EventEntity(UUID.randomUUID());
    event.setWindow(cutoff, cutoff.plusSeconds(60));
    event.publish();
    assertThat(BillingService.restorable(event, now)).isFalse();
    event.markCreditRedeemed();
    assertThat(BillingService.restorable(event, now)).isTrue();
    event.setWindow(cutoff.minusSeconds(1), cutoff);
    assertThat(BillingService.restorable(event, now)).isFalse();
    event.setWindow(cutoff.plusSeconds(100), cutoff.plusSeconds(200));
    assertThat(BillingService.restorable(event, now.plusSeconds(1))).isFalse();
  }
}
