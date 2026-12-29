package org.rallyboro.billing;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.rallyboro.billing.PaymentProvider.Attempt;
import org.rallyboro.billing.PaymentProvider.CheckoutNotice;
import org.rallyboro.billing.PaymentProvider.Failed;
import org.rallyboro.billing.PaymentProvider.InvalidWebhook;
import org.rallyboro.billing.PaymentProvider.Paid;
import org.rallyboro.billing.PaymentProvider.Reversed;
import org.rallyboro.staffing.DomainException;
import org.springframework.http.HttpHeaders;

class StripeProviderTest extends ProcessorFixture {
  private static final String SECRET = "whsec_fixture";
  private final UUID id = UUID.randomUUID();
  private final Attempt attempt = new Attempt(id, UUID.randomUUID(), 900, "USD", "cs_1", "pi_1");
  private StripeProvider stripe;

  @BeforeEach
  void configure() {
    stripe = new StripeProvider(api, ORIGIN, "sk_test_fixture", SECRET);
    stripe.validateConfiguration();
  }

  @Test
  void checkout_NewAttempt_PostsFixedPriceAndStableKey() {
    responses.add(
        """
        {"id":"cs_1","url":"https://checkout.stripe.com/pay"}
        """);
    assertThat(stripe.checkout(attempt, UUID.randomUUID()).checkoutId()).isEqualTo("cs_1");
    var request = requests.remove();
    assertThat(request.uri().getPath()).isEqualTo("/v1/checkout/sessions");
    assertThat(request.headers().getFirst("Idempotency-Key")).isEqualTo(id.toString());
    assertThat(request.body())
        .contains(
            "[unit_amount]=900",
            "payment_method_types[]=card",
            "payment_intent_data[metadata][rallyboro_attempt]=" + id,
            "metadata[rallyboro_attempt]=" + id);
  }

  @Test
  void lookup_SavedSession_RequiresMatchingMetadataAndPaidStatus() {
    String session =
        """
        {"id":"cs_1","metadata":{"rallyboro_attempt":"%s"},"payment_status":"paid","mode":"payment",
        "payment_intent":"pi_1","amount_total":900,"currency":"usd","status":"complete"}
        """
            .formatted(id);
    responses.add(session);
    assertThat(stripe.lookup(attempt)).isEqualTo(new Paid(id, "pi_1", 900, "USD"));
    responses.add(session.replace("paid", "unpaid").replace("complete", "expired"));
    assertThat(stripe.lookup(attempt)).isInstanceOf(Failed.class);
    responses.add(session.replace(id.toString(), UUID.randomUUID().toString()));
    assertThatThrownBy(() -> stripe.lookup(attempt)).isInstanceOf(DomainException.class);
  }

  @Test
  void lookup_MissingSession_RecoversSucceededIntentByMetadata() {
    responses.add(
        """
        {"data":[{"id":"pi_1","metadata":{"rallyboro_attempt":"%s"},"status":"succeeded",
        "amount_received":900,"currency":"usd"}]}
        """
            .formatted(id));
    assertThat(stripe.lookup(new Attempt(id, attempt.purchaseId(), 900, "USD", null, null)))
        .isEqualTo(new Paid(id, "pi_1", 900, "USD"));
    assertThat(requests.remove().uri().getQuery()).contains(id.toString(), "rallyboro_attempt");
  }

  @Test
  void verify_SignedEvent_RejectsAlteredBytesAndStaleSignatures() throws Exception {
    byte[] body =
        """
        {"livemode":false,"type":"checkout.session.completed","data":{"object":{
        "id":"cs_1","metadata":{"rallyboro_attempt":"%s"}}}}
        """
            .formatted(id)
            .getBytes(UTF_8);
    long now = Instant.now().getEpochSecond();
    var valid = signed(body, now);
    assertThat(stripe.verify(valid, body)).contains(new CheckoutNotice(id, "cs_1"));
    assertThatThrownBy(() -> stripe.verify(signed(body, now - 600), body)).isInstanceOf(InvalidWebhook.class);
    body[0] = ' ';
    assertThatThrownBy(() -> stripe.verify(valid, body)).isInstanceOf(InvalidWebhook.class);
  }

  private static HttpHeaders signed(byte[] body, long timestamp) throws Exception {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(SECRET.getBytes(UTF_8), "HmacSHA256"));
    mac.update((timestamp + ".").getBytes(UTF_8));
    var headers = new HttpHeaders();
    headers.set("Stripe-Signature", "t=" + timestamp + ",v1=00,v1=" + HexFormat.of().formatHex(mac.doFinal(body)));
    return headers;
  }

  @Test
  void reverse_Duplicate_RequestsFullRefundWithSeparateKey() {
    responses.add(
        """
        {"id":"re_1","status":"succeeded","payment_intent":"pi_1","amount":900,"currency":"usd",
        "metadata":{"rallyboro_attempt":"%s"}}
        """
            .formatted(id));
    assertThat(stripe.reverse(attempt)).isEqualTo(new Reversed(id, "pi_1", 900, "USD", "re_1"));
    var request = requests.remove();
    assertThat(request.headers().getFirst("Idempotency-Key")).isEqualTo("refund-" + id);
    assertThat(request.body()).contains("payment_intent=pi_1").doesNotContain("amount=");
  }
}
