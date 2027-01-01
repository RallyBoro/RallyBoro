package org.rallyboro.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Small single-instance pilot limits; replace with shared limits if deploying replicas. */
@Component
public class RequestGuard extends OncePerRequestFilter {
  static final String ACCOUNT_ID = RequestGuard.class.getName() + ".accountId";
  private final MinuteLimit accounts;
  private final MinuteLimit anonymous;
  private final MinuteLimit attempts;
  private final int graphqlRequestsPerMinute;
  private final int loginRequestsPerMinute;

  @Autowired
  public RequestGuard(
      @Value("${rallyboro.graphql-requests-per-minute:600}") int graphqlRequestsPerMinute,
      @Value("${rallyboro.login-requests-per-minute:60}") int loginRequestsPerMinute) {
    this(graphqlRequestsPerMinute, loginRequestsPerMinute, Clock.systemUTC());
  }

  RequestGuard(int graphqlRequestsPerMinute, int loginRequestsPerMinute, Clock clock) {
    accounts = new MinuteLimit(clock);
    anonymous = new MinuteLimit(clock);
    attempts = new MinuteLimit(clock);
    if (loginRequestsPerMinute < 1) {
      throw new IllegalArgumentException("Login requests per minute must be positive.");
    }
    this.loginRequestsPerMinute = loginRequestsPerMinute;
    if (graphqlRequestsPerMinute < 1) {
      throw new IllegalArgumentException("GraphQL requests per minute must be positive.");
    }
    this.graphqlRequestsPerMinute = graphqlRequestsPerMinute;
  }

  // Called after browser or API key authentication. Never use a client-supplied identifier as an account key.
  boolean allowGraphql(HttpServletRequest request, HttpServletResponse response) {
    var id = request.getAttribute(ACCOUNT_ID);
    boolean allowed =
        id == null
            ? anonymous.allow(request.getRemoteAddr(), graphqlRequestsPerMinute)
            : accounts.allow(id.toString(), graphqlRequestsPerMinute);
    if (!allowed) {
      response.setHeader("Retry-After", "60");
      response.setStatus(429);
    }
    return allowed;
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String path = request.getServletPath();
    // OAuth flows must begin with the CSRF-protected browser POST.
    if (path.startsWith("/oauth2/")
        || ((path.startsWith("/auth/social/") || path.startsWith("/login/oauth2/"))
            && request.getHeader("Authorization") != null)) {
      response.sendError(403);
      return;
    }
    if (path.startsWith("/calendar/") && !attempts.allow("calendar:" + request.getRemoteAddr(), 120)) {
      response.setStatus(429);
      response.setHeader("Retry-After", "60");
      return;
    }
    if (path.equals("/graphql") || path.equals("/auth/login")) {
      if (!request.getMethod().equals("POST")) {
        response.sendError(405);
        return;
      }
      if (request.getContentLengthLong() < 0 || request.getContentLengthLong() > 65536) {
        response.sendError(413);
        return;
      }
      if (path.equals("/auth/login") && !attempts.allow("login:" + request.getRemoteAddr(), loginRequestsPerMinute)) {
        response.setHeader("Retry-After", "60");
        response.sendError(429);
        return;
      }
    }
    chain.doFilter(request, response);
  }
}
