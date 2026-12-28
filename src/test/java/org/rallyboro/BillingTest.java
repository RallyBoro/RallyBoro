package org.rallyboro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.rallyboro.billing.BillingPolicy.Product.EVENT_CREDITS;
import static org.rallyboro.billing.BillingPolicy.Product.PASS;
import static org.rallyboro.billing.BillingPolicy.Provider.PAYPAL;
import static org.rallyboro.billing.BillingPolicy.Provider.STRIPE;
import static org.rallyboro.billing.BillingPolicy.Status.ACTIVE;
import static org.rallyboro.billing.BillingPolicy.Status.DISABLED;
import static org.rallyboro.billing.BillingPolicy.Status.RETIRING;

import jakarta.persistence.EntityManagerFactory;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.rallyboro.billing.BillingPolicy;
import org.rallyboro.billing.BillingService;
import org.rallyboro.billing.BillingService.Funding;
import org.rallyboro.billing.BillingService.GrantInput;
import org.rallyboro.billing.Purchases;
import org.rallyboro.persistence.OrganizationRepository;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.staffing.DomainException;
import org.rallyboro.staffing.Models.EventInput;
import org.rallyboro.staffing.StaffingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = {
    "rallyboro.billing-enabled=true", "rallyboro.stripe-status=ACTIVE", "rallyboro.paypal-status=ACTIVE",
    "rallyboro.system-administrators=7563ace3-218b-4931-8ad5-661f36b08116"
})
class BillingTest extends PostgresIntegrationTest {
  @TestConfiguration
  static class Providers {
    @Bean TestPaymentProvider stripe() { return new TestPaymentProvider(STRIPE); }
    @Bean TestPaymentProvider paypal() { return new TestPaymentProvider(PAYPAL); }
  }

  @Autowired BillingService billing;
  @Autowired Purchases purchases;
  @Autowired OrganizationRepository organizations;
  @Autowired StaffingService staffing;
  @Autowired TransactionTemplate transactions;
  @Autowired JdbcTemplate db;
  private static final Actor ADMIN = new Actor(
      UUID.fromString("7563ace3-218b-4931-8ad5-661f36b08116"), null, false, true);
  private final Actor owner = new Actor(UUID.randomUUID(), null, false, true);
  private final UUID org = UUID.randomUUID();

  @BeforeAll
  static void admin(@Autowired JdbcTemplate db) {
    new TestAccounts(db, UUID.randomUUID()).add(ADMIN.id(), "admin", "Administrator", "test-only", false);
  }

  @BeforeEach
  void organization() {
    new TestAccounts(db, org).add(owner.id(), "u" + owner.id().toString().substring(0, 12),
        "Owner", "test-only", true);
  }

  private static <T> List<T> race(Callable<T> one, Callable<T> two) throws Exception {
    var barrier = new CyclicBarrier(2);
    try (var pool = Executors.newFixedThreadPool(2)) {
      var first = pool.submit(() -> { barrier.await(5, TimeUnit.SECONDS); return one.call(); });
      var second = pool.submit(() -> { barrier.await(5, TimeUnit.SECONDS); return two.call(); });
      return List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
    }
  }

  @Test
  void configure_MissingOrRetiringOnlyProvider_RejectsEnabledBilling() {
    var adapter = new TestPaymentProvider(STRIPE);
    assertThatThrownBy(() -> new BillingPolicy(true, RETIRING, DISABLED, "1:100", "32:499",
        List.of(adapter))).hasMessageContaining("active provider");
    assertThatThrownBy(() -> new BillingPolicy(true, ACTIVE, DISABLED, "1:100", "32:499",
        List.of())).hasMessageContaining("Missing payment adapter");
    for (String packs : List.of("0:3", "1:0", "1:100,1:200", "bad")) {
      assertThatThrownBy(() -> new BillingPolicy(true, ACTIVE, DISABLED, packs, "32:499",
          List.of(adapter))).isInstanceOf(IllegalArgumentException.class);
    }
    var policy = new BillingPolicy(true, RETIRING, ACTIVE, "2:175", "40:600",
        List.of(adapter, new TestPaymentProvider(PAYPAL)));
    assertThat(policy.catalog().getFirst().amountCents()).isEqualTo(175);
    policy.requireProvider(STRIPE, false);
    assertThatThrownBy(() -> policy.requireProvider(STRIPE, true)).isInstanceOf(DomainException.class);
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
      assertThat(billing.funding(row, false, start, start.plusSeconds(3600)))
          .isEqualTo(Funding.CREDIT_REQUIRED);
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
    assertThatThrownBy(() -> purchases.create(ADMIN, org, PASS, 32, null))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> purchases.create(owner, org, PASS, 31, null))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> purchases.create(owner, org, EVENT_CREDITS, 1, 101))
        .isInstanceOf(DomainException.class);
    assertThat(db.queryForObject("""
        SELECT a.reason FROM credit_ledger l JOIN system_admin_audit a ON a.id=l.grant_id
        WHERE l.organization_id=? AND a.actor_id=? AND l.delta=5
        """, String.class, org, ADMIN.id())).isEqualTo("Community outreach");
    assertThatThrownBy(() -> billing.account(owner, UUID.randomUUID(), 0)).isInstanceOf(DomainException.class);
  }

  @Test
  void grant_ConcurrentExtensions_AddsElapsedDaysFromActiveOrExpiredCoverage() throws Exception {
    db.update("UPDATE organization SET pass_expires_at='2020-01-01' WHERE id=?", org);
    Instant start = Instant.now().minusSeconds(1);
    var expiration = Instant.parse(billing.grant(ADMIN,
        new GrantInput(org, PASS, 32, "Pilot", UUID.randomUUID())).passExpiresAt());
    assertThat(expiration).isBetween(start.plus(Duration.ofDays(32)), Instant.now().plus(Duration.ofDays(32)));
    race(() -> billing.grant(ADMIN, new GrantInput(org, PASS, 92, "Quarter", UUID.randomUUID())),
        () -> billing.grant(ADMIN, new GrantInput(org, PASS, 366, "Year", UUID.randomUUID())));
    var row = organizations.findById(org).orElseThrow();
    var end = expiration.plus(Duration.ofDays(458));
    assertThat(row.getPassExpiresAt()).isEqualTo(end);
    assertThat(billing.funding(row, false, end.minusSeconds(3600), end)).isEqualTo(Funding.PASS);
    assertThat(billing.funding(row, false, end.minusSeconds(3600), end.plusSeconds(1)))
        .isEqualTo(Funding.UNCOVERED);
    assertThat(billing.funding(row, true, end, end.plusSeconds(1))).isEqualTo(Funding.REDEEMED);
  }

  @Test
  void settled_TwoSuccessfulAttempts_RecordsBothButFulfillsExactlyOnce() throws Exception {
    var purchase = purchases.create(owner, org, EVENT_CREDITS, 10, 45);
    var card = purchases.attempt(owner, purchase, STRIPE);
    var wallet = purchases.attempt(owner, purchase, PAYPAL);
    assertThatThrownBy(() -> purchases.settled(STRIPE, card, "a", 899, "USD"))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> purchases.settled(STRIPE, card, "a", 900, "EUR"))
        .isInstanceOf(DomainException.class);
    purchases.failed(STRIPE, card, "Timeout");
    var results = race(() -> purchases.settled(STRIPE, card, "a", 900, "USD"),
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

  private UUID draft() {
    return staffing.saveEvent(owner, new EventInput(null, org, "Event", "", "",
        LocalDate.now().plusDays(10).toString(), "UTC", "HIDDEN", false, null)).id();
  }

  private boolean redeem(UUID eventId) {
    try {
      transactions.executeWithoutResult(tx -> billing.fundOccurrence(owner, org, eventId,
          Instant.now().plusSeconds(3600), Instant.now().plusSeconds(7200), true));
      return true;
    } catch (DomainException e) {
      assertThat(e.code()).isEqualTo("COVERAGE_REQUIRED");
      return false;
    }
  }

  @Test
  void fundOccurrence_LastCredit_OnlyOneRedemptionAndRetryIsFree() throws Exception {
    var a = draft();
    var b = draft();
    billing.grant(ADMIN, new GrantInput(org, EVENT_CREDITS, 1, "Test", UUID.randomUUID()));
    var result = race(() -> redeem(a), () -> redeem(b));
    assertThat(result).containsExactlyInAnyOrder(true, false);
    assertThat(redeem(result.getFirst() ? a : b)).isTrue();
    assertThat(billing.account(owner, org, 0).balance().credits()).isZero();
    assertThat(db.queryForObject("SELECT count(*) FROM credit_ledger WHERE organization_id=? AND delta=-1",
        Integer.class, org)).isOne();
  }

  @Test
  void grant_ConflictingAuditConstraint_RollsBackBalanceAndReceipt() {
    db.execute("ALTER TABLE credit_ledger ADD CONSTRAINT reject_test CHECK(delta <> 23)");
    var input = new GrantInput(org, EVENT_CREDITS, 23, "Test", UUID.randomUUID());
    try {
      assertThatThrownBy(() -> billing.grant(ADMIN, input)).isInstanceOf(DataIntegrityViolationException.class);
      assertThat(billing.account(owner, org, 0).balance().credits()).isZero();
      assertThat(db.queryForObject("SELECT count(*) FROM system_admin_audit WHERE organization_id=?",
          Integer.class, org)).isZero();
    } finally {
      db.execute("ALTER TABLE credit_ledger DROP CONSTRAINT reject_test");
    }
    assertThat(billing.grant(ADMIN, input).credits()).isEqualTo(23);
  }
}
