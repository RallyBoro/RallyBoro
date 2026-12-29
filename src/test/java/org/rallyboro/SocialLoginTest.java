package org.rallyboro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import java.net.CookieManager;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.rallyboro.persistence.ExternalIdentityId;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.security.Accounts;
import org.rallyboro.security.SocialAccounts;
import org.rallyboro.staffing.DomainException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoderFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "spring.profiles.active=google,microsoft,facebook",
      "logging.level.org.rallyboro.security.SocialLogin=DEBUG",
      "RALLYBORO_PUBLIC_URL=https://example.org",
      "RALLYBORO_GOOGLE_CLIENT_ID=google-id",
      "RALLYBORO_GOOGLE_CLIENT_SECRET=sample",
      "RALLYBORO_MICROSOFT_CLIENT_ID=microsoft-id",
      "RALLYBORO_MICROSOFT_CLIENT_SECRET=sample",
      "RALLYBORO_FACEBOOK_CLIENT_ID=123",
      "RALLYBORO_FACEBOOK_CLIENT_SECRET=sample"
    })
class SocialLoginTest extends PostgresIntegrationTest {
  static HttpServer provider;
  static RSAKey signingKey;
  @Autowired Accounts local;
  @Autowired ClientRegistrationRepository registrations;
  @Autowired JwtDecoderFactory<ClientRegistration> decoders;
  @Autowired Environment environment;
  @Autowired ObjectMapper json;
  @Autowired SocialAccounts accounts;
  @Autowired PersistenceRepositories data;
  final HttpClient browser = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

  @DynamicPropertySource
  static void provider(DynamicPropertyRegistry properties) throws Exception {
    provider = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    endpoint("/token", "{\"access_token\":\"sample\",\"token_type\":\"Bearer\",\"expires_in\":3600}");
    endpoint("/me", "{\"id\":\"456\"}");
    signingKey = new RSAKeyGenerator(2048).keyID("test").generate();
    endpoint("/keys", new JWKSet(signingKey.toPublicJWK()).toString());
    provider.start();
    String base = "http://127.0.0.1:" + provider.getAddress().getPort();
    String prefix = "spring.security.oauth2.client.provider.facebook.";
    properties.add("spring.security.oauth2.client.provider.google.user-info-uri", () -> base + "/unused");
    properties.add("spring.security.oauth2.client.provider.google.jwk-set-uri", () -> base + "/keys");
    properties.add("spring.security.oauth2.client.provider.google.token-uri", () -> base + "/google");
    properties.add(prefix + "token-uri", () -> base + "/token");
    properties.add(prefix + "user-info-uri", () -> base + "/me");
  }

  static void endpoint(String path, String body) {
    provider.createContext(
        path,
        exchange -> {
          try (exchange) {
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            byte[] content = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, content.length);
            exchange.getResponseBody().write(content);
          }
        });
  }

  @AfterAll
  static void stop() {
    if (provider != null) {
      provider.stop(0);
    }
  }

  HttpRequest.Builder request(String path) {
    return HttpRequest.newBuilder(
        URI.create("http://localhost:" + environment.getProperty("local.server.port") + path));
  }

  HttpResponse<String> get(String path) throws Exception {
    return browser.send(request(path).GET().build(), HttpResponse.BodyHandlers.ofString());
  }

  HttpResponse<String> post(String path, String form) throws Exception {
    String csrf = json.readTree(get("/auth/csrf").body()).get("token").asString();
    return browser.send(
        request(path)
            .header("X-CSRF-TOKEN", csrf)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(form))
            .build(),
        HttpResponse.BodyHandlers.ofString());
  }

  String start(String id, String form) throws Exception {
    var result = post("/auth/social/start/" + id, form);
    assertThat(result.statusCode()).as(result.body()).isEqualTo(200);
    return json.readTree(result.body()).get("url").asString();
  }

  String callback(String form) throws Exception {
    var state = Pattern.compile("[?&]state=([^&]+)").matcher(start("facebook", form));
    assertThat(state.find()).isTrue();
    var response = get("/login/oauth2/code/facebook?code=sample&state=" + state.group(1));
    return response.headers().firstValue("Location").orElseThrow();
  }

  @Test
  void start_ConfiguredProviders_UsesTrustedEndpointsAndRequiresCsrf() throws Exception {
    assertThat(get("/auth/options").body()).contains("Google", "Microsoft", "Facebook").doesNotContain("sample");
    assertThat(start("google", "link=false")).startsWith("https://accounts.google.com/").contains("nonce=");
    assertThat(start("microsoft", "link=false"))
        .startsWith("https://login.microsoftonline.com/common/")
        .contains("nonce=");
    assertThat(
            browser
                .send(
                    request("/auth/social/start/facebook")
                        .POST(HttpRequest.BodyPublishers.ofString("link=false"))
                        .build(),
                    HttpResponse.BodyHandlers.ofString())
                .statusCode())
        .isEqualTo(403);
    assertThat(post("/auth/social/start/facebook", "link=true").statusCode()).isEqualTo(401);
    assertThat(get("/oauth2/authorization/google").statusCode()).isEqualTo(403);
  }

  @Test
  void login_FacebookCallback_RequiresExplicitEnrollmentAndReturnsToInvitation() throws Exception {
    assertThat(callback("link=false&path=/event-invite/abc")).endsWith("/event-invite/abc?social=enroll");
    var pending = json.readTree(get("/auth/social/pending").body());
    assertThat(pending.get("provider").asString()).isEqualTo("Facebook");
    assertThat(post("/auth/social/enroll", "name=Example&nonce=bad").statusCode()).isEqualTo(409);
    String form = "name=Example&nonce=" + pending.get("nonce").asString();
    assertThat(post("/auth/social/enroll", form).body()).contains("/event-invite/abc");
    var cookies = ((CookieManager) browser.cookieHandler().orElseThrow()).getCookieStore();
    var persistent =
        cookies.getCookies().stream().filter(c -> c.getName().equals("RB_SIGN_IN")).findFirst().orElseThrow();
    cookies.removeAll();
    cookies.add(request("/").GET().build().uri(), persistent);
    assertThat(get("/auth/social/methods").body()).contains("Facebook", "\"current\":true", "\"password\":false");
    assertThat(post("/auth/logout", "").statusCode()).isEqualTo(204);
    assertThat(callback("link=false&path=//evil.example")).isEqualTo("/");
    assertThat(get("/auth/social/methods").body()).contains("Facebook");
    assertThat(callback("link=true")).endsWith("/account?social=failed");
    assertThat(get("/auth/social/methods").body()).contains("Facebook");
  }

  @Test
  void decode_MicrosoftTenantMismatch_RejectsBeforeKeyLookup() throws Exception {
    var claims =
        new JWTClaimsSet.Builder()
            .issuer("https://login.microsoftonline.com/00000000-0000-0000-0000-000000000001/v2.0")
            .claim("tid", "00000000-0000-0000-0000-000000000002")
            .build();
    var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test").build(), claims);
    jwt.sign(new RSASSASigner(signingKey));
    var decoder = decoders.createDecoder(registrations.findByRegistrationId("microsoft"));
    assertThatThrownBy(() -> decoder.decode(jwt.serialize()))
        .isInstanceOf(BadJwtException.class)
        .hasMessageContaining("Microsoft issuer");
  }

  @Test
  void link_GoogleCallback_ConnectsExistingLocalAccountAndPreservesPasswordSession() throws Exception {
    String password = "sample-password";
    var user = local.register("sample", "Volunteer", password, "local");
    assertThat(post("/auth/login", "username=sample&password=" + password).statusCode()).isEqualTo(204);
    String url = start("google", "link=true");
    var state = Pattern.compile("[?&]state=([^&]+)").matcher(url);
    var nonce = Pattern.compile("[?&]nonce=([^&]+)").matcher(url);
    assertThat(state.find() && nonce.find()).isTrue();
    var claims =
        new JWTClaimsSet.Builder()
            .issuer("https://accounts.google.com")
            .subject("linked-google")
            .audience("google-id")
            .issueTime(new Date())
            .expirationTime(Date.from(Instant.now().plusSeconds(300)))
            .claim("nonce", nonce.group(1))
            .build();
    var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test").build(), claims);
    jwt.sign(new RSASSASigner(signingKey));
    endpoint(
        "/google",
        json.writeValueAsString(
            Map.of(
                "access_token",
                "test",
                "token_type",
                "Bearer",
                "expires_in",
                3600,
                "id_token",
                jwt.serialize(),
                "scope",
                "openid")));
    var result = get("/login/oauth2/code/google?code=sample&state=" + state.group(1));
    assertThat(result.headers().firstValue("Location").orElseThrow()).endsWith("/account?social=linked");
    var methods = get("/auth/social/methods").body();
    assertThat(methods).contains("Google", "\"password\":true", "\"current\":false");
    var link = data.identities().findByUserId(user.id()).getFirst();
    assertThat(link.getId().getSubject()).isEqualTo("linked-google");
    assertThat(post("/auth/social/disconnect", "id=" + link.getLinkId()).statusCode()).isEqualTo(204);
    assertThat(data.identities().findByUserId(user.id())).isEmpty();
  }

  @Test
  void link_MultipleIdentities_PreservesOwnershipAndRevokesDisconnectedSession() {
    var google = new ExternalIdentityId("https://accounts.google.com", "first");
    var second = new ExternalIdentityId("https://accounts.google.com", "second");
    var other = new ExternalIdentityId("https://accounts.google.com", "other");
    var original = new UsernamePasswordAuthenticationToken(accounts.enroll(google, "Alex"), "", List.of());
    var unrelated = new UsernamePasswordAuthenticationToken(accounts.enroll(other, "Alex"), "", List.of());
    accounts.link(original, second);
    var linked = accounts.login(second).orElseThrow();
    var alternate = new UsernamePasswordAuthenticationToken(linked, "", List.of());
    assertThat(accounts.owner(alternate)).isEqualTo(accounts.owner(original));
    assertThat(data.participants().existsById(accounts.owner(original))).isTrue();
    assertThatThrownBy(() -> accounts.link(unrelated, second)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> accounts.disconnect(unrelated, linked.linkId())).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> accounts.disconnect(alternate, linked.linkId())).isInstanceOf(DomainException.class);
    accounts.disconnect(original, linked.linkId());
    accounts.link(unrelated, second);
    assertThatThrownBy(() -> accounts.owner(alternate)).isInstanceOf(DomainException.class);
  }
}
