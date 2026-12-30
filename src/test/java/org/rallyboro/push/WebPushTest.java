package org.rallyboro.push;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.SignedJWT;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.rallyboro.PushKeys;

class WebPushTest {
  @Test
  void request_ValidKeys_SignsOriginAndSendsNoPayload() throws Exception {
    var key = new ECKeyGenerator(Curve.P_256).generate();
    String publicKey = PushKeys.publicKey(key);
    var push = new WebPush(publicKey, key.getD().toString(), "mailto:notifications@example.test");
    var endpoint = "https://web.push.apple.com/example";
    var user = UUID.randomUUID();
    var request = push.request(user, push.seal(user, endpoint));
    assertThat(request.uri().toString()).isEqualTo(endpoint);
    assertThat(request.bodyPublisher().orElseThrow().contentLength()).isZero();
    var auth = request.headers().firstValue("Authorization").orElseThrow();
    assertThat(auth).startsWith("vapid t=").endsWith(", k=" + publicKey);
    var jwt = SignedJWT.parse(auth.substring("vapid t=".length(), auth.indexOf(',')));
    assertThat(jwt.verify(new ECDSAVerifier(key.toPublicJWK()))).isTrue();
    assertThat(jwt.getJWTClaimsSet().getAudience()).containsExactly("https://web.push.apple.com");
    assertThat(jwt.getJWTClaimsSet().getSubject()).isEqualTo("mailto:notifications@example.test");
    assertThatThrownBy(() -> new WebPush(publicKey, "", "")).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void endpoint_UnsupportedServiceOrAuthority_RejectsBeforeDelivery() {
    for (String invalid :
        List.of(
            "https://localhost/private",
            "http://fcm.googleapis.com/send",
            "https://fcm.googleapis.com.evil.test/send",
            "https://user@web.push.apple.com/x",
            "https://web.push.apple.com:444/x")) {
      assertThatThrownBy(() -> WebPush.endpoint(invalid)).isInstanceOf(IllegalArgumentException.class);
    }
  }
}
