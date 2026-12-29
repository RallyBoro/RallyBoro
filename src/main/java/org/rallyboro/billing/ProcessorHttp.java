package org.rallyboro.billing;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import java.util.regex.Pattern;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.staffing.DomainException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** Never relay processor responses, request headers or parsing exceptions to callers. */
final class ProcessorHttp {
  static final ObjectMapper JSON =
      JsonMapper.builder()
          .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
          .build();
  private static final Pattern REFERENCE = Pattern.compile("[A-Za-z0-9_-]{1,255}");
  private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

  private ProcessorHttp() {}

  static HttpRequest.Builder request(URI base, String path) {
    return HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(15));
  }

  static JsonNode send(HttpRequest.Builder request) {
    try {
      var response = CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
      require(response.statusCode() / 100 == 2);
      return parse(response.body());
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw unavailable();
    } catch (IOException failure) {
      throw unavailable();
    }
  }

  static JsonNode parse(byte[] body) {
    try {
      var node = JSON.readTree(body);
      require(node != null && node.isObject());
      return node;
    } catch (JacksonException invalid) {
      throw unavailable();
    }
  }

  static String field(JsonNode object, String name) {
    String value = object.path(name).stringValue();
    require(value != null && !value.isBlank());
    return value;
  }

  static String reference(String value) {
    require(value != null && REFERENCE.matcher(value).matches());
    return value;
  }

  static UUID attemptId(String value) {
    try {
      UUID id = UUID.fromString(value);
      require(id.toString().equals(value));
      return id;
    } catch (IllegalArgumentException invalid) {
      throw unavailable();
    }
  }

  static void validateOrigin(String origin) {
    URI uri = URI.create(origin);
    if (!"https".equals(uri.getScheme())
        || uri.getHost() == null
        || uri.getRawUserInfo() != null
        || !uri.getRawPath().isEmpty()
        || uri.getRawQuery() != null
        || uri.getRawFragment() != null) {
      throw new IllegalArgumentException("Billing requires an HTTPS public origin.");
    }
  }

  static URI redirect(String value, String host) {
    try {
      URI uri = URI.create(value);
      require(
          host.equals(uri.getHost())
              && uri.getPort() == -1
              && "https".equals(uri.getScheme())
              && uri.getRawUserInfo() == null);
      return uri;
    } catch (IllegalArgumentException invalid) {
      throw unavailable();
    }
  }

  static void require(boolean condition) {
    if (!condition) {
      throw unavailable();
    }
  }

  static DomainException unavailable() {
    return new DomainException(DomainErrorCode.INTERNAL_ERROR, "Unable to confirm payment with the processor.");
  }
}
