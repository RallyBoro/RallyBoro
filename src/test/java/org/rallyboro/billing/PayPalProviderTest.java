package org.rallyboro.billing;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.rallyboro.billing.PaymentProvider.Attempt;
import org.rallyboro.billing.PaymentProvider.CheckoutNotice;
import org.rallyboro.billing.PaymentProvider.InvalidWebhook;
import org.rallyboro.billing.PaymentProvider.Paid;
import org.rallyboro.billing.PaymentProvider.Pending;
import org.rallyboro.billing.PaymentProvider.Reversed;
import org.rallyboro.staffing.DomainException;
import org.springframework.http.HttpHeaders;

class PayPalProviderTest extends ProcessorFixture {
  private final UUID id = UUID.randomUUID();
  private final Attempt attempt = new Attempt(id, UUID.randomUUID(), 900, "USD", "ORDER", null);
  private PayPalProvider paypal;

  @BeforeEach
  void configure() {
    paypal = new PayPalProvider(api, ORIGIN, "client", "secret", "hook", "SANDBOX");
    paypal.validateConfiguration();
    responses.add(
        """
        {"access_token":"fixture","expires_in":3600}
        """);
  }

  private String order(String status, String capture) {
    return """
    {"id":"ORDER","intent":"CAPTURE","status":"%s","purchase_units":[{"custom_id":"%s",
    "amount":{"value":"9.00","currency_code":"USD"},"payments":{"captures":[%s]}}]}
    """
        .formatted(status, id, capture);
  }

  @Test
  void checkout_NewAttempt_UsesPayPalRedirectAndExactPrice() {
    responses.add(
        """
        {"id":"ORDER","links":[{"rel":"payer-action","href":"https://www.sandbox.paypal.com/checkoutnow?token=ORDER"}]}
        """);
    assertThat(paypal.checkout(attempt, UUID.randomUUID()).checkoutId()).isEqualTo("ORDER");
    assertThat(requests.remove().uri().getPath()).isEqualTo("/v1/oauth2/token");
    var request = requests.remove();
    assertThat(request.uri().getPath()).isEqualTo("/v2/checkout/orders");
    assertThat(request.headers().getFirst("PayPal-Request-Id")).isEqualTo(id.toString());
    var payload = ProcessorHttp.parse(request.body().getBytes(UTF_8));
    assertThat(payload.at("/purchase_units/0/custom_id").stringValue()).isEqualTo(id.toString());
    assertThat(payload.at("/purchase_units/0/amount/value").stringValue()).isEqualTo("9.00");
    assertThat(payload.at("/payment_source/paypal/experience_context/user_action").stringValue()).isEqualTo("PAY_NOW");
  }

  @Test
  void lookup_ApprovedOrder_CapturesOnceAndWaitsForSettlement() {
    String capture =
        """
        {"id":"TX","status":"PENDING","amount":{"value":"9.00","currency_code":"USD"}}
        """;
    responses.add(order("APPROVED", ""));
    responses.add(
        """
        {"id":"ORDER","purchase_units":[{"payments":{"captures":[%s]}}]}
        """
            .formatted(capture));
    responses.add(order("COMPLETED", capture.replace("PENDING", "COMPLETED")));
    assertThat(paypal.lookup(attempt)).isEqualTo(new Pending(id));
    assertThat(paypal.lookup(attempt)).isEqualTo(new Paid(id, "TX", 900, "USD"));
    requests.remove();
    assertThat(requests.remove().method()).isEqualTo("GET");
    var payment = requests.remove();
    assertThat(payment.uri().getPath()).isEqualTo("/v2/checkout/orders/ORDER/capture");
    assertThat(payment.headers().getFirst("PayPal-Request-Id")).isEqualTo("c-" + id);
    assertThat(requests.remove().method()).isEqualTo("GET");
    assertThat(requests).isEmpty();
  }

  @Test
  void lookup_WrongPriceOrAttempt_NeverCaptures() {
    String approved = order("APPROVED", "");
    for (String invalid :
        new String[] {
          approved.replace("9.00", "9.01"),
          approved.replace("USD", "EUR"),
          approved.replace(id.toString(), UUID.randomUUID().toString())
        }) {
      responses.add(invalid);
      assertThatThrownBy(() -> paypal.lookup(attempt)).isInstanceOf(DomainException.class);
    }
    requests.remove();
    assertThat(requests).hasSize(3).allMatch(request -> "GET".equals(request.method()));
  }

  @Test
  void verify_Approval_RequiresSuccessfulVerificationAndPreservesEventBytes() throws Exception {
    String body =
        """
        {"event_type":"CHECKOUT.ORDER.APPROVED", "resource":%s}
        """
            .formatted(order("APPROVED", ""));
    var headers = new HttpHeaders();
    byte[] bytes = body.getBytes(UTF_8);
    assertThatThrownBy(() -> paypal.verify(headers, bytes)).isInstanceOf(InvalidWebhook.class);
    assertThat(requests).isEmpty();
    for (String name :
        new String[] {"AUTH-ALGO", "CERT-URL", "TRANSMISSION-ID", "TRANSMISSION-SIG", "TRANSMISSION-TIME"}) {
      headers.set("PAYPAL-" + name, "fixture");
    }
    responses.add(
        """
        {"verification_status":"FAILURE"}
        """);
    responses.add(
        """
        {"verification_status":"SUCCESS"}
        """);
    assertThatThrownBy(() -> paypal.verify(headers, bytes)).isInstanceOf(InvalidWebhook.class);
    assertThat(paypal.verify(headers, bytes)).contains(new CheckoutNotice(id, "ORDER"));
    requests.remove();
    var verification = requests.remove();
    assertThat(verification.uri().getPath()).isEqualTo("/v1/notifications/verify-webhook-signature");
    assertThat(verification.body()).contains(body, "\"webhook_id\":\"hook\"");
  }

  @Test
  void reverse_Duplicate_ReferencesOriginalCaptureAndStableKey() {
    responses.add(
        """
        {"status":"COMPLETED","id":"REFUND","custom_id":"%s","amount":{"currency_code":"USD","value":"9.00"},
        "links":[{"rel":"up","href":"https://api.sandbox.paypal.com/v2/payments/captures/TX"}]}
        """
            .formatted(id));
    var settled = new Attempt(id, attempt.purchaseId(), 900, "USD", "ORDER", "TX");
    assertThat(paypal.reverse(settled)).isEqualTo(new Reversed(id, "TX", 900, "USD", "REFUND"));
    requests.remove();
    var request = requests.remove();
    assertThat(request.uri().getPath()).isEqualTo("/v2/payments/captures/TX/refund");
    assertThat(request.headers().getFirst("PayPal-Request-Id")).isEqualTo("r-" + id);
    assertThat(request.body()).doesNotContain("amount");
  }
}
