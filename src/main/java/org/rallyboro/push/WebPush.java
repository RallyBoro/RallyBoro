package org.rallyboro.push;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.util.Base64URL;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Date;
import java.util.UUID;
import java.util.regex.Pattern;
import org.rallyboro.security.ContactCipher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** RFC 8030 empty push messages. Only the worker supplies notification text. */
@Component
@ConditionalOnProperty("rallyboro.web-push.enabled")
public class WebPush {
  private static final Duration TIMEOUT = Duration.ofSeconds(5);
  private static final Pattern SERVICE =
      Pattern.compile(
          "fcm[.]googleapis[.]com|updates[.]push[.]services[.]mozilla[.]com"
              + "|web[.]push[.]apple[.]com|[a-z0-9-]+[.]notify[.]windows[.]com");
  private final HttpClient client =
      HttpClient.newBuilder().connectTimeout(TIMEOUT).followRedirects(HttpClient.Redirect.NEVER).build();
  private final ECKey key;
  private final String publicKey;
  private final String subject;
  private final ContactCipher cipher;

  public WebPush(
      @Value("${rallyboro.web-push.public-key}") String publicKey,
      @Value("${rallyboro.web-push.private-key}") String privateKey,
      @Value("${rallyboro.web-push.subject}") String subject) {
    this.publicKey = publicKey;
    this.subject = subject;
    try {
      var point = new Base64URL(publicKey).decode();
      var secret = new Base64URL(privateKey);
      var contact = URI.create(subject);
      if (point.length != 65
          || point[0] != 4
          || secret.decode().length != 32
          || !Base64URL.encode(point).toString().equals(publicKey)
          || !Base64URL.encode(secret.decode()).toString().equals(privateKey)
          || !(("mailto".equals(contact.getScheme()) && subject.contains("@"))
              || ("https".equals(contact.getScheme()) && contact.getHost() != null))) {
        throw new IllegalArgumentException();
      }
      key =
          new ECKey.Builder(
                  Curve.P_256,
                  Base64URL.encode(Arrays.copyOfRange(point, 1, 33)),
                  Base64URL.encode(Arrays.copyOfRange(point, 33, 65)))
              .d(secret)
              .build();
      if (!token("https://web.push.apple.com").verify(new ECDSAVerifier(key.toPublicJWK()))) {
        throw new IllegalArgumentException();
      }
      // Domain separation for endpoint protection. Rotation invalidates old subscriptions.
      cipher = new ContactCipher(secret.decode(), "RallyBoro Web Push endpoint v1");
    } catch (Exception invalid) {
      throw new IllegalArgumentException(
          "Web Push requires a matching P-256 VAPID key pair and mailto or HTTPS contact.");
    }
  }

  public String publicKey() {
    return publicKey;
  }

  static URI endpoint(String value) {
    if (value.length() > 4096) {
      throw new IllegalArgumentException();
    }
    var uri = URI.create(value);
    if (!"https".equals(uri.getScheme())
        || uri.getHost() == null
        || !SERVICE.matcher(uri.getHost()).matches()
        || !uri.getHost().equals(uri.getRawAuthority())
        || uri.getRawFragment() != null
        || uri.getRawPath().length() < 2) {
      throw new IllegalArgumentException();
    }
    return uri;
  }

  public byte[] seal(UUID user, String value) {
    endpoint(value);
    return cipher.encrypt(user, value);
  }

  private SignedJWT token(String audience) throws Exception {
    var claims =
        new JWTClaimsSet.Builder()
            .audience(audience)
            .subject(subject)
            .expirationTime(Date.from(Instant.now().plus(Duration.ofHours(1))))
            .build();
    var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.ES256), claims);
    jwt.sign(new ECDSASigner(key));
    return jwt;
  }

  HttpRequest request(UUID user, byte[] sealed) throws Exception {
    URI uri = endpoint(cipher.decrypt(user, sealed));
    String authorization = "vapid t=" + token("https://" + uri.getHost()).serialize() + ", k=" + publicKey;
    return HttpRequest.newBuilder(uri)
        .timeout(TIMEOUT)
        .header("Authorization", authorization)
        .header("TTL", "3600")
        .POST(HttpRequest.BodyPublishers.noBody())
        .build();
  }

  public int send(UUID user, byte[] sealed) throws Exception {
    return client.send(request(user, sealed), HttpResponse.BodyHandlers.discarding()).statusCode();
  }
}
