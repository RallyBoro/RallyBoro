package org.rallyboro.security;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.ServletException;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestGuardTest {
  private static final Clock CLOCK = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);

  @Test
  void allowGraphql_SharedVenue_SeparatesAccountsAndAnonymousVisitors() {
    var guard = new RequestGuard(1, 60, CLOCK);
    var request = new MockHttpServletRequest();
    var response = new MockHttpServletResponse();
    assertThat(guard.allowGraphql(request, response)).isTrue();
    request.addHeader("Authorization", "Bearer invalid");
    assertThat(guard.allowGraphql(request, response)).isFalse();
    assertThat(response.getStatus()).isEqualTo(429);
    assertThat(response.getHeader("Retry-After")).isEqualTo("60");
    var account = UUID.randomUUID();
    request.setAttribute(RequestGuard.ACCOUNT_ID, account);
    assertThat(guard.allowGraphql(request, new MockHttpServletResponse())).isTrue();
    request.setAttribute(RequestGuard.ACCOUNT_ID, UUID.randomUUID());
    assertThat(guard.allowGraphql(request, new MockHttpServletResponse())).isTrue();
    request.setRemoteAddr("192.0.2.1");
    request.removeHeader("Authorization");
    request.setAttribute(RequestGuard.ACCOUNT_ID, account);
    assertThat(guard.allowGraphql(request, new MockHttpServletResponse())).isFalse();
  }

  @Test
  void doFilter_LoginLimitReached_RejectsOnlyThatAddress() throws Exception {
    var guard = new RequestGuard(600, 1, CLOCK);
    var request = new MockHttpServletRequest("POST", "/auth/login");
    request.setServletPath("/auth/login");
    request.setContent(new byte[1]);
    assertThat(status(guard, request)).isEqualTo(200);
    assertThat(status(guard, request)).isEqualTo(429);
    request.setRemoteAddr("192.0.2.1");
    assertThat(status(guard, request)).isEqualTo(200);
  }

  @Test
  void doFilter_OversizeOrWrongMethod_RejectsBeforeAuthentication() throws Exception {
    var guard = new RequestGuard(1, 60, CLOCK);
    for (String path : new String[] {"/graphql", "/auth/login"}) {
      var request = new MockHttpServletRequest();
      request.setServletPath(path);
      request.setMethod("GET");
      assertThat(status(guard, request)).isEqualTo(405);
      request.setMethod("POST");
      request.setContent(new byte[65537]);
      assertThat(status(guard, request)).isEqualTo(413);
      request.setContent(new byte[65536]);
      assertThat(status(guard, request)).isEqualTo(200);
    }
  }

  private int status(RequestGuard guard, MockHttpServletRequest request) throws IOException, ServletException {
    var response = new MockHttpServletResponse();
    guard.doFilter(request, response, (input, output) -> {});
    return response.getStatus();
  }
}
