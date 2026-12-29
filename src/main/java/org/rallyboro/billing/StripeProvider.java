package org.rallyboro.billing;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.rallyboro.billing.ProcessorHttp.attemptId;
import static org.rallyboro.billing.ProcessorHttp.field;
import static org.rallyboro.billing.ProcessorHttp.reference;
import static org.rallyboro.billing.ProcessorHttp.require;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.rallyboro.billing.BillingPolicy.Provider;
import org.rallyboro.staffing.DomainException;
import org.springframework.http.HttpHeaders;
import tools.jackson.databind.JsonNode;

final class StripeProvider implements PaymentProvider {
  private static final String SESSIONS = "/v1/checkout/sessions";
  private static final String ATTEMPT = "rallyboro_attempt";
  private static final Pattern KEY = Pattern.compile("[sr]k_(test|live)_[A-Za-z0-9_]+");
  private static final Pattern SECRET = Pattern.compile("whsec_[A-Za-z0-9_]+");
  private static final long TOLERANCE_SECONDS = 300;
  private final URI api;
  private final String origin;
  private final String key;
  private final String secret;

  StripeProvider(URI api, String origin, String key, String secret) {
    this.api = api;
    this.origin = origin;
    this.key = key;
    this.secret = secret;
  }

  @Override
  public Provider provider() {
    return Provider.STRIPE;
  }

  @Override
  public void validateConfiguration() {
    ProcessorHttp.validateOrigin(origin);
    if (!KEY.matcher(key).matches() || !SECRET.matcher(secret).matches()) {
      throw new IllegalArgumentException("Stripe requires a secret API key and webhook secret.");
    }
  }

  private HttpRequest.Builder request(String path) {
    return ProcessorHttp.request(api, path)
        .header("Stripe-Version", "2026-12-16.endive")
        .header("Authorization", "Bearer " + key);
  }

  private JsonNode post(String path, String idempotencyKey, String form) {
    return ProcessorHttp.send(
        request(path)
            .header("Idempotency-Key", idempotencyKey)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(form)));
  }

  @Override
  public Checkout checkout(Attempt attempt, UUID organizationId) {
    String returnUrl =
        URLEncoder.encode(origin + PaymentProvider.returnPath(organizationId, attempt.purchaseId()), UTF_8);
    var session =
        post(
            SESSIONS,
            attempt.id().toString(),
            "mode=payment&payment_method_types[]=card&adaptive_pricing[enabled]=false"
                + "&line_items[0][quantity]=1&line_items[0][price_data][currency]=usd"
                + "&line_items[0][price_data][product_data][name]=RallyBoro"
                + "&line_items[0][price_data][unit_amount]="
                + attempt.cents()
                + "&metadata["
                + ATTEMPT
                + "]="
                + attempt.id()
                + "&payment_intent_data[metadata]["
                + ATTEMPT
                + "]="
                + attempt.id()
                + "&success_url="
                + returnUrl
                + "&cancel_url="
                + returnUrl);
    return new Checkout(
        reference(field(session, "id")), ProcessorHttp.redirect(field(session, "url"), "checkout.stripe.com"));
  }

  @Override
  public Update lookup(Attempt attempt) {
    if (attempt.checkoutId() == null) {
      String query = URLEncoder.encode("metadata['" + ATTEMPT + "']:'" + attempt.id() + "'", UTF_8);
      var results = ProcessorHttp.send(request("/v1/payment_intents/search?query=" + query));
      var intents = results.path("data");
      require(intents.isArray() && intents.size() <= 1 && !results.path("has_more").asBoolean(false));
      if (intents.isEmpty()) {
        return new Pending(attempt.id());
      }
      var intent = intents.get(0);
      require(attempt.id().equals(metadata(intent)));
      return "succeeded".equals(field(intent, "status"))
          ? paid(attempt.id(), intent, "id", "amount_received")
          : new Pending(attempt.id());
    }
    var session = ProcessorHttp.send(request(SESSIONS + "/" + reference(attempt.checkoutId())));
    require(
        attempt.checkoutId().equals(field(session, "id"))
            && attempt.id().equals(metadata(session))
            && "payment".equals(field(session, "mode")));
    if ("paid".equals(field(session, "payment_status"))) {
      return paid(attempt.id(), session, "payment_intent", "amount_total");
    }
    return "expired".equals(field(session, "status"))
        ? new Failed(attempt.id(), "Stripe checkout expired.")
        : new Pending(attempt.id());
  }

  private static Paid paid(UUID id, JsonNode payment, String transaction, String amount) {
    return new Paid(
        id,
        reference(field(payment, transaction)),
        cents(payment.path(amount)),
        field(payment, "currency").toUpperCase(Locale.ROOT));
  }

  private static int cents(JsonNode amount) {
    require(amount.isIntegralNumber() && amount.canConvertToInt() && amount.intValue() > 0);
    return amount.intValue();
  }

  private static UUID metadata(JsonNode object) {
    return attemptId(field(object.path("metadata"), ATTEMPT));
  }

  @Override
  public Optional<Update> verify(HttpHeaders headers, byte[] body) throws InvalidWebhook {
    authenticate(headers.getFirst("Stripe-Signature"), body);
    try {
      var event = ProcessorHttp.parse(body);
      require(event.path("livemode").isBoolean() && event.path("livemode").asBoolean() == key.contains("_live_"));
      var object = event.path("data").path("object");
      if (!object.path("metadata").has(ATTEMPT)) {
        return Optional.empty();
      }
      return switch (field(event, "type")) {
        case "checkout.session.completed", "checkout.session.expired", "checkout.session.async_payment_succeeded" ->
            Optional.of(new CheckoutNotice(metadata(object), reference(field(object, "id"))));
        case "refund.created", "refund.updated" -> Optional.of(refund(object));
        default -> Optional.empty();
      };
    } catch (DomainException invalid) {
      throw new InvalidWebhook();
    }
  }

  private void authenticate(String header, byte[] body) throws InvalidWebhook {
    if (header == null) {
      throw new InvalidWebhook();
    }
    try {
      String[] parts = header.split(",");
      long timestamp = Long.parseLong(parts[0].substring(2));
      long now = Instant.now().getEpochSecond();
      if (!parts[0].startsWith("t=") || timestamp < now - TOLERANCE_SECONDS || timestamp > now + TOLERANCE_SECONDS) {
        throw new InvalidWebhook();
      }
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(UTF_8), "HmacSHA256"));
      mac.update((timestamp + ".").getBytes(UTF_8));
      byte[] expected = mac.doFinal(body);
      for (String part : parts) {
        if (part.startsWith("v1=") && MessageDigest.isEqual(expected, HexFormat.of().parseHex(part.substring(3)))) {
          return;
        }
      }
    } catch (GeneralSecurityException | IllegalArgumentException | IndexOutOfBoundsException invalid) {
      throw new InvalidWebhook();
    }
    throw new InvalidWebhook();
  }

  @Override
  public Update reverse(Attempt attempt) {
    return refund(
        post(
            "/v1/refunds",
            "refund-" + attempt.id(),
            "payment_intent=" + reference(attempt.transactionId()) + "&metadata[" + ATTEMPT + "]=" + attempt.id()));
  }

  private static Update refund(JsonNode object) {
    UUID id = metadata(object);
    return switch (field(object, "status")) {
      case "succeeded" ->
          new Reversed(
              id,
              reference(field(object, "payment_intent")),
              cents(object.path("amount")),
              field(object, "currency").toUpperCase(Locale.ROOT),
              reference(field(object, "id")));
      case "pending", "requires_action" -> new Pending(id);
      default -> new Failed(id, "Stripe refund failed.");
    };
  }
}
