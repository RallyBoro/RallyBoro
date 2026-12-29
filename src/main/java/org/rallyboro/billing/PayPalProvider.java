package org.rallyboro.billing;

import static org.rallyboro.billing.ProcessorHttp.attemptId;
import static org.rallyboro.billing.ProcessorHttp.field;
import static org.rallyboro.billing.ProcessorHttp.reference;
import static org.rallyboro.billing.ProcessorHttp.require;

import java.math.BigDecimal;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.rallyboro.billing.BillingPolicy.Provider;
import org.rallyboro.staffing.DomainException;
import org.springframework.http.HttpHeaders;
import tools.jackson.databind.JsonNode;

final class PayPalProvider implements PaymentProvider {
  private static final String ORDERS = "/v2/checkout/orders";
  private static final String CAPTURES = "/v2/payments/captures/";
  private static final String CUSTOM_ID = "custom_id";
  private static final String CURRENCY = "currency_code";
  private static final Pattern PRICE = Pattern.compile("[0-9]{1,10}(?:[.][0-9]{1,2})?");
  private final PayPalClient client;
  private final String origin;
  private final String webhookId;
  private final String environment;
  private final boolean configured;

  PayPalProvider(URI api, String origin, String clientId, String secret, String webhookId, String environment) {
    client = new PayPalClient(api, clientId, secret);
    this.origin = origin;
    this.webhookId = webhookId;
    this.environment = environment;
    configured = !clientId.isBlank() && !secret.isBlank() && !webhookId.isBlank();
  }

  @Override
  public Provider provider() {
    return Provider.PAYPAL;
  }

  @Override
  public void validateConfiguration() {
    ProcessorHttp.validateOrigin(origin);
    if (!configured || !("SANDBOX".equals(environment) || "LIVE".equals(environment))) {
      throw new IllegalArgumentException("PayPal requires client credentials, webhook ID and SANDBOX or LIVE.");
    }
  }

  @Override
  public Checkout checkout(Attempt attempt, UUID organizationId) {
    String returnUrl = origin + PaymentProvider.returnPath(organizationId, attempt.purchaseId());
    var context =
        Map.of(
            "shipping_preference",
            "NO_SHIPPING",
            "user_action",
            "PAY_NOW",
            "return_url",
            returnUrl,
            "cancel_url",
            returnUrl);
    var amount = Map.of(CURRENCY, attempt.currency(), "value", BigDecimal.valueOf(attempt.cents(), 2).toPlainString());
    var unit = Map.of(CUSTOM_ID, attempt.id().toString(), "amount", amount);
    var order =
        client.post(
            ORDERS,
            attempt.id().toString(),
            Map.of(
                "intent",
                "CAPTURE",
                "purchase_units",
                List.of(unit),
                "payment_source",
                Map.of("paypal", Map.of("experience_context", context))));
    String host = "LIVE".equals(environment) ? "www.paypal.com" : "www.sandbox.paypal.com";
    for (var link : order.path("links")) {
      String relation = field(link, "rel");
      if ("payer-action".equals(relation) || "approve".equals(relation)) {
        return new Checkout(reference(field(order, "id")), ProcessorHttp.redirect(field(link, "href"), host));
      }
    }
    throw ProcessorHttp.unavailable();
  }

  @Override
  public Update lookup(Attempt attempt) {
    // PayPal has no order lookup by custom_id. An approval notice can recover the order ID.
    if (attempt.checkoutId() == null) {
      return new Pending(attempt.id());
    }
    String path = ORDERS + "/" + reference(attempt.checkoutId());
    var order = client.get(path);
    var unit = validateOrder(order, attempt);
    if ("APPROVED".equals(field(order, "status")) && attempt.transactionId() == null) {
      order = client.post(path + "/capture", "c-" + attempt.id(), Map.of());
      // A capture response may omit the original order fields. The GET above validated them.
      require(attempt.checkoutId().equals(field(order, "id")));
      if (!order.has("purchase_units")) {
        return new Pending(attempt.id());
      }
      unit = purchaseUnit(order);
    } else if ("VOIDED".equals(field(order, "status"))) {
      return new Failed(attempt.id(), "PayPal order voided.");
    }
    var captures = unit.path("payments").path("captures");
    if (captures.isMissingNode() || captures.isEmpty()) {
      return new Pending(attempt.id());
    }
    require(captures.isArray() && captures.size() == 1);
    var capture = captures.get(0);
    var amount = capture.path("amount");
    return switch (field(capture, "status")) {
      case "COMPLETED" ->
          new Paid(attempt.id(), reference(field(capture, "id")), cents(amount), field(amount, CURRENCY));
      case "DECLINED", "FAILED" -> new Failed(attempt.id(), "PayPal capture failed.");
      default -> new Pending(attempt.id());
    };
  }

  private static JsonNode validateOrder(JsonNode order, Attempt attempt) {
    require(attempt.checkoutId().equals(field(order, "id")) && "CAPTURE".equals(field(order, "intent")));
    var unit = purchaseUnit(order);
    var amount = unit.path("amount");
    require(
        attempt.id().toString().equals(field(unit, CUSTOM_ID))
            && attempt.cents() == cents(amount)
            && attempt.currency().equals(field(amount, CURRENCY)));
    return unit;
  }

  private static JsonNode purchaseUnit(JsonNode order) {
    var units = order.path("purchase_units");
    require(units.isArray() && units.size() == 1);
    return units.get(0);
  }

  private static int cents(JsonNode amount) {
    String value = field(amount, "value");
    require(PRICE.matcher(value).matches());
    try {
      return new BigDecimal(value).movePointRight(2).intValueExact();
    } catch (ArithmeticException invalid) {
      throw ProcessorHttp.unavailable();
    }
  }

  @Override
  public Optional<Update> verify(HttpHeaders headers, byte[] body) throws InvalidWebhook {
    JsonNode event;
    try {
      event = ProcessorHttp.parse(body);
    } catch (DomainException invalid) {
      throw new InvalidWebhook();
    }
    client.authenticate(webhookId, headers, body);
    var resource = event.path("resource");
    return switch (field(event, "event_type")) {
      case "CHECKOUT.ORDER.APPROVED", "CHECKOUT.ORDER.COMPLETED" -> notice(resource);
      case "PAYMENT.CAPTURE.COMPLETED", "PAYMENT.CAPTURE.DECLINED", "PAYMENT.CAPTURE.DENIED" -> {
        String orderId = reference(field(resource.path("supplementary_data").path("related_ids"), "order_id"));
        yield notice(client.get(ORDERS + "/" + orderId));
      }
      case "PAYMENT.CAPTURE.REFUNDED" -> {
        var refund = client.get("/v2/payments/refunds/" + reference(field(resource, "id")));
        yield refund.has(CUSTOM_ID) ? Optional.of(refund(refund)) : Optional.empty();
      }
      default -> Optional.empty();
    };
  }

  private static Optional<Update> notice(JsonNode order) {
    var unit = purchaseUnit(order);
    if (!unit.has(CUSTOM_ID)) {
      return Optional.empty();
    }
    return Optional.of(new CheckoutNotice(attemptId(field(unit, CUSTOM_ID)), reference(field(order, "id"))));
  }

  @Override
  public Update reverse(Attempt attempt) {
    return refund(
        client.post(
            CAPTURES + reference(attempt.transactionId()) + "/refund",
            "r-" + attempt.id(),
            Map.of(CUSTOM_ID, attempt.id().toString())));
  }

  private static Update refund(JsonNode refund) {
    UUID id = attemptId(field(refund, CUSTOM_ID));
    if ("PENDING".equals(field(refund, "status"))) {
      return new Pending(id);
    }
    require("COMPLETED".equals(field(refund, "status")));
    for (var link : refund.path("links")) {
      if ("up".equals(field(link, "rel"))) {
        String href = field(link, "href");
        int start = href.indexOf(CAPTURES);
        require(start >= 0);
        String capture = reference(href.substring(start + CAPTURES.length()));
        var amount = refund.path("amount");
        return new Reversed(id, capture, cents(amount), field(amount, CURRENCY), reference(field(refund, "id")));
      }
    }
    throw ProcessorHttp.unavailable();
  }
}
