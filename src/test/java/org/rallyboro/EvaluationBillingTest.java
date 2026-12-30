package org.rallyboro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.rallyboro.billing.BillingPolicy;
import org.rallyboro.billing.BillingService;
import org.rallyboro.billing.PaymentProvider;
import org.rallyboro.billing.Purchases;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.staffing.Models.EventInput;
import org.rallyboro.staffing.StaffingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties = "rallyboro.billing-mode=EVALUATION")
class EvaluationBillingTest extends PostgresIntegrationTest {
  @Test
  void saveEvent_Evaluation_PublishesWithoutDebitingOrEnablingPayments(
      @Autowired BillingService billing,
      @Autowired StaffingService staffing,
      @Autowired Purchases purchases,
      @Autowired JdbcTemplate database,
      @Autowired PersistenceRepositories data,
      @Autowired ApplicationContext context) {
    var organization = UUID.randomUUID();
    var owner = new Actor(UUID.randomUUID(), null, false, true);
    var volunteer = new Actor(UUID.randomUUID(), null, false, true);
    var accounts = new TestAccounts(database, organization);
    accounts.add(owner.id(), "host", "Host", "synthetic-host-password", true);
    accounts.add(volunteer.id(), "helper", "Helper", "synthetic-helper-password", false);
    database.update("UPDATE organization SET event_credits = 2 WHERE id = ?", organization);
    assertThat(context.getBeansOfType(PaymentProvider.class)).isEmpty();
    assertThat(staffing.viewer(owner).evaluationPricing())
        .extracting(BillingPolicy.Offer::amountCents)
        .containsExactly(100, 475, 900, 2000, 499, 1399, 3999);
    assertThat(staffing.viewer(volunteer).evaluationPricing()).isEmpty();
    assertThat(staffing.viewer(new Actor(owner.id(), organization, true, true)).evaluationPricing()).isEmpty();
    assertThatThrownBy(() -> billing.account(owner, organization, 0)).hasMessageContaining("disabled");
    assertThatThrownBy(() -> purchases.create(owner, organization, BillingPolicy.Product.PASS, 32, null))
        .hasMessageContaining("disabled");
    var date = LocalDate.now().plusDays(7);
    var event =
        staffing.saveEvent(
            owner,
            new EventInput(null, organization, "Welcome", "", "", date.toString(), "UTC", "PRIVATE", false, null));
    var moved =
        staffing.saveEvent(
            owner,
            new EventInput(
                event.id(),
                organization,
                "Welcome",
                "",
                "",
                date.plusDays(1).toString(),
                "UTC",
                "PRIVATE",
                false,
                event.revision()));
    assertThat(moved.published()).isTrue();
    assertThat(data.events().findById(event.id()).orElseThrow().isCreditRedeemed()).isFalse();
    assertThat(data.organizations().findById(organization).orElseThrow().getEventCredits()).isEqualTo(2);
    assertThat(database.queryForObject("SELECT count(*) FROM credit_ledger", Long.class)).isZero();
  }
}
