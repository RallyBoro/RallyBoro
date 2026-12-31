package org.rallyboro.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.rallyboro.persistence.ExternalIdentityId;
import org.rallyboro.staffing.DomainException;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizationRequestRepository;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class SocialLogin {
  private static final Pattern INVITATION_PATH = Pattern.compile("/(?:event-)?invite/[a-zA-Z0-9_-]{1,512}");

  private static final String FLOW = "rallyboro.socialFlow";
  private static final String PENDING = "rallyboro.pendingEnrollment";
  private static final String START = "/auth/social/start";
  private final SocialAccounts accounts;
  private final SocialProviders providers;
  private final ObjectProvider<ClientRegistrationRepository> registrations;
  private final MinuteLimit attempts = new MinuteLimit();
  private final BrowserSignIns browsers;
  final HttpSessionOAuth2AuthorizationRequestRepository requests =
      new HttpSessionOAuth2AuthorizationRequestRepository();
  final HttpSessionOAuth2AuthorizedClientRepository clients = new HttpSessionOAuth2AuthorizedClientRepository();

  record Flow(String state, String provider, UUID owner, String path, Instant expires) {}

  record Pending(ExternalIdentityId identity, String path, Instant expires, String nonce) {}

  public SocialLogin(
      SocialAccounts accounts,
      SocialProviders providers,
      BrowserSignIns browsers,
      ObjectProvider<ClientRegistrationRepository> registrations) {
    this.accounts = accounts;
    this.browsers = browsers;
    this.providers = providers;
    this.registrations = registrations;
  }

  static void clearPending(HttpSession session) {
    session.removeAttribute(PENDING);
    session.removeAttribute(FLOW);
  }

  static String destination(String path) {
    return path.equals("/account/import") || INVITATION_PATH.matcher(path).matches() ? path : "/";
  }

  @PostMapping(START + "/{provider}")
  public Map<String, String> start(
      @PathVariable String provider,
      @RequestParam(defaultValue = "/") String path,
      @RequestParam boolean link,
      HttpServletRequest request,
      HttpServletResponse response,
      Authentication auth) {
    if (providers.enabled().stream().noneMatch(p -> p.id().equals(provider))) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    if (!attempts.allow(request.getRemoteAddr(), 30)) {
      throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
    }
    var session = request.getSession();
    UUID owner = null;
    if (link) {
      BrowserSignIns.requireRecent(request);
      owner = accounts.owner(auth);
    } else if (auth != null) {
      throw new ResponseStatusException(HttpStatus.CONFLICT);
    }
    var resolver = new DefaultOAuth2AuthorizationRequestResolver(registrations.getObject(), START);
    if (!provider.equals("facebook")) {
      resolver.setAuthorizationRequestCustomizer(b -> b.additionalParameters(p -> p.put("prompt", "select_account")));
    }
    var authorization = resolver.resolve(request);
    if (authorization == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }
    session.removeAttribute(PENDING);
    session.setAttribute(
        FLOW,
        new Flow(
            authorization.getState(),
            provider,
            owner,
            link ? "/account" : destination(path),
            Instant.now().plusSeconds(600)));
    requests.saveAuthorizationRequest(authorization, request, response);
    return Map.of("url", authorization.getAuthorizationRequestUri());
  }

  public void completed(HttpServletRequest request, HttpServletResponse response, Authentication authentication)
      throws IOException {
    var token = (OAuth2AuthenticationToken) authentication;
    String provider = token.getAuthorizedClientRegistrationId();
    clients.removeAuthorizedClient(provider, token, request, response);
    var session = request.getSession();
    var flow = (Flow) session.getAttribute(FLOW);
    if (flow == null
        || !request.getServletPath().equals("/login/oauth2/code/" + provider)
        || !flow.state().equals(request.getParameter("state"))
        || !provider.equals(flow.provider())
        || flow.expires().isBefore(Instant.now())) {
      response.sendRedirect("/login?social=failed");
      return;
    }
    session.removeAttribute(FLOW);
    var original = BrowserSignIns.original(request);
    try {
      var id = providers.identity(token);
      if (flow.owner() != null) {
        BrowserSignIns.requireRecent(request);
        if (!flow.owner().equals(accounts.owner(original))) {
          Access.denied();
        }
        accounts.link(original, id);
        response.sendRedirect("/account?social=linked");
      } else {
        if (original != null) {
          Access.denied();
        }
        var existing = accounts.login(id);
        if (existing.isPresent()) {
          browsers.issue(existing.get(), request, response);
          response.sendRedirect(flow.path());
        } else {
          session.setAttribute(
              PENDING, new Pending(id, flow.path(), Instant.now().plusSeconds(600), Accounts.secret()));
          response.sendRedirect(loginPath(flow) + "?social=enroll");
        }
      }
    } catch (DomainException | DataIntegrityViolationException | BadJwtException | ResponseStatusException e) {
      LoggerFactory.getLogger(SocialLogin.class)
          .debug("Social account action failed ({})", e.getClass().getSimpleName());
      response.sendRedirect(loginPath(flow) + "?social=failed");
    }
  }

  private static String loginPath(Flow flow) {
    return flow.path().equals("/") ? "/login" : flow.path();
  }

  public void failed(HttpServletRequest request, HttpServletResponse response, Exception failure) throws IOException {
    LoggerFactory.getLogger(SocialLogin.class)
        .debug("Provider sign-in failed ({})", failure.getClass().getSimpleName());
    var flow = (Flow) request.getSession().getAttribute(FLOW);
    String path = flow != null && flow.state().equals(request.getParameter("state")) ? loginPath(flow) : "/login";
    response.sendRedirect(path + "?social=failed");
  }

  @GetMapping("/auth/social/pending")
  public Map<String, String> pending(HttpSession session) {
    var pending = pendingEnrollment(session);
    return Map.of("provider", SocialProviders.label(pending.identity()), "nonce", pending.nonce());
  }

  private Pending pendingEnrollment(HttpSession session) {
    if (session.getAttribute(PENDING) instanceof Pending pending && pending.expires().isAfter(Instant.now())) {
      return pending;
    }
    throw new ResponseStatusException(HttpStatus.GONE);
  }

  @PostMapping("/auth/social/enroll")
  public Map<String, String> enroll(
      @RequestParam String name,
      @RequestParam String nonce,
      Authentication auth,
      HttpServletRequest request,
      HttpServletResponse response) {
    var pending = pendingEnrollment(request.getSession());
    if (auth != null || !pending.nonce().equals(nonce)) {
      Access.denied();
    }
    var user = accounts.enroll(pending.identity(), name);
    request.changeSessionId();
    browsers.issue(user, request, response);
    return Map.of("path", pending.path());
  }

  @GetMapping("/auth/social/methods")
  public SocialAccounts.Methods methods(Authentication authentication) {
    return accounts.methods(authentication);
  }

  @PostMapping("/auth/social/disconnect")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void disconnect(@RequestParam UUID id, HttpServletRequest request, Authentication authentication) {
    BrowserSignIns.requireRecent(request);
    accounts.disconnect(authentication, id);
  }

  @ExceptionHandler({DomainException.class, DataIntegrityViolationException.class})
  @ResponseStatus(HttpStatus.CONFLICT)
  public void conflict() {}
}
