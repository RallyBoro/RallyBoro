package org.rallyboro.billing;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.rallyboro.billing.ProcessorHttp.JSON;
import static org.rallyboro.billing.ProcessorHttp.field;
import static org.rallyboro.billing.ProcessorHttp.require;

import java.net.URI;
import java.net.http.HttpRequest;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import org.rallyboro.billing.PaymentProvider.InvalidWebhook;
import org.springframework.http.HttpHeaders;
import tools.jackson.databind.JsonNode;

final class PayPalClient {
  private final URI api;
  private final String credentials;
  private String token;
  private Instant refreshAt = Instant.MIN;

  PayPalClient(URI api, String clientId, String secret) {
    this.api = api;
    credentials = Base64.getEncoder().encodeToString((clientId + ":" + secret).getBytes(UTF_8));
  }

  private synchronized String token() {
    Instant now = Instant.now();
    if (!now.isBefore(refreshAt)) {
      var result =
          ProcessorHttp.send(
              ProcessorHttp.request(api, "/v1/oauth2/token")
                  .header("Authorization", "Basic " + credentials)
                  .header("Content-Type", "application/x-www-form-urlencoded")
                  .POST(HttpRequest.BodyPublishers.ofString("grant_type=client_credentials")));
      token = field(result, "access_token");
      int seconds = result.path("expires_in").asInt(0);
      require(seconds > 0);
      refreshAt = now.plusSeconds(seconds - 60L);
    }
    return token;
  }

  private HttpRequest.Builder request(String path) {
    return ProcessorHttp.request(api, path).header("Authorization", "Bearer " + token());
  }

  JsonNode get(String path) {
    return ProcessorHttp.send(request(path));
  }

  JsonNode post(String path, String key, Map<String, ?> payload) {
    return ProcessorHttp.send(
        request(path)
            .header("PayPal-Request-Id", key)
            .header("Prefer", "return=representation")
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(payload))));
  }

  void authenticate(String webhookId, HttpHeaders headers, byte[] body) throws InvalidWebhook {
    var fields =
        Map.of(
            "webhook_id",
            webhookId,
            "auth_algo",
            header(headers, "PAYPAL-AUTH-ALGO"),
            "cert_url",
            header(headers, "PAYPAL-CERT-URL"),
            "transmission_id",
            header(headers, "PAYPAL-TRANSMISSION-ID"),
            "transmission_sig",
            header(headers, "PAYPAL-TRANSMISSION-SIG"),
            "transmission_time",
            header(headers, "PAYPAL-TRANSMISSION-TIME"));
    // Preserve the original event representation. Never fetch a certificate URL from a header.
    String envelope = JSON.writeValueAsString(fields);
    var payload =
        HttpRequest.BodyPublishers.concat(
            HttpRequest.BodyPublishers.ofString(envelope.substring(0, envelope.length() - 1) + ",\"webhook_event\":"),
            HttpRequest.BodyPublishers.ofByteArray(body),
            HttpRequest.BodyPublishers.ofString("}"));
    var response =
        ProcessorHttp.send(
            request("/v1/notifications/verify-webhook-signature")
                .header("Content-Type", "application/json")
                .POST(payload));
    if (!"SUCCESS".equals(field(response, "verification_status"))) {
      throw new InvalidWebhook();
    }
  }

  private static String header(HttpHeaders headers, String name) throws InvalidWebhook {
    String value = headers.getFirst(name);
    if (value == null || value.isBlank()) {
      throw new InvalidWebhook();
    }
    return value;
  }
}
