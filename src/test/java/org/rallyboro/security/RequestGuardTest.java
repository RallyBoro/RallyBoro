package org.rallyboro.security;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.ServletException;
import java.io.IOException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestGuardTest {
  @Test
  void allowGraphql_SharedVenue_SeparatesAccountsAndAnonymousVisitors() {
    var guard = new RequestGuard(1);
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
  void doFilter_OversizeOrWrongMethod_RejectsBeforeAuthentication() throws Exception {
    for (String path : new String[] {"/graphql", "/auth/login"}) {
      var request = new MockHttpServletRequest();
      request.setServletPath(path);
      request.setMethod("GET");
      assertThat(status(request)).isEqualTo(405);
      request.setMethod("POST");
      request.setContent(new byte[65537]);
      assertThat(status(request)).isEqualTo(413);
      request.setContent(new byte[65536]);
      assertThat(status(request)).isEqualTo(200);
    }
  }

  private int status(MockHttpServletRequest request) throws IOException, ServletException {
    var response = new MockHttpServletResponse();
    new RequestGuard(1).doFilter(request, response, (input, output) -> {});
    return response.getStatus();
  }
}
