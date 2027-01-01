package org.rallyboro.security;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.rallyboro.persistence.BrowserSignInEntity;
import org.rallyboro.persistence.PersistenceRepositories;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.WebUtils;

/** One revocable credential per browser. The servlet session only holds transient state. */
@Service
@Transactional
public class BrowserSignIns {
  public static final String COOKIE = "RB_SIGN_IN";
  private static final String ORIGINAL = BrowserSignIns.class.getName() + ".original";
  private static final String SIGNED_IN = BrowserSignIns.class.getName() + ".signedIn";
  public static final Duration LIFETIME = Duration.ofDays(400);
  private final PersistenceRepositories data;
  private final boolean secure;
  private final boolean local;

  public BrowserSignIns(
      PersistenceRepositories data,
      @Value("${server.servlet.session.cookie.secure:false}") boolean secure,
      @Value("${rallyboro.local-accounts:true}") boolean local) {
    this.data = data;
    this.secure = secure;
    this.local = local;
  }

  private void cookie(HttpServletRequest request, HttpServletResponse response, String value) {
    var cookie = new Cookie(COOKIE, value);
    cookie.setPath("/");
    cookie.setHttpOnly(true);
    cookie.setSecure(secure || request.isSecure());
    cookie.setAttribute("SameSite", "Lax");
    cookie.setMaxAge(value.isEmpty() ? 0 : (int) LIFETIME.toSeconds());
    response.addCookie(cookie);
  }

  public void issue(Object principal, HttpServletRequest request, HttpServletResponse response) {
    var records = data.browserSignIns();
    var previous = WebUtils.getCookie(request, COOKIE);
    if (previous != null) {
      records.deleteById(SecurityConfig.digest(previous.getValue()));
    }
    records.deleteByRenewedAtBefore(Instant.now().minus(LIFETIME));
    String secret = Accounts.secret();
    String hash = SecurityConfig.digest(secret);
    if (principal instanceof AccountUser user) {
      data.users().lockActive(user.id());
      records.persist(new BrowserSignInEntity(hash, user.id(), user.version(), null));
    } else {
      var link = (SocialAccounts.Session) principal;
      var identity = data.identities().findByLinkId(link.linkId()).orElseThrow();
      var user = data.users().lockActive(identity.getUserId());
      records.persist(new BrowserSignInEntity(hash, user.getId(), user.getAuthVersion(), link.linkId()));
    }
    SocialLogin.clearPending(request.getSession());
    cookie(request, response, secret);
  }

  public void revoke(HttpServletRequest request, HttpServletResponse response) {
    var cookie = WebUtils.getCookie(request, COOKIE);
    if (cookie != null) {
      data.browserSignIns().deleteById(SecurityConfig.digest(cookie.getValue()));
    }
    cookie(request, response, "");
  }

  public Authentication restore(HttpServletRequest request, HttpServletResponse response) {
    var cookie = WebUtils.getCookie(request, COOKIE);
    if (cookie == null) {
      return null;
    }
    var record = data.browserSignIns().findById(SecurityConfig.digest(cookie.getValue())).orElse(null);
    Instant now = Instant.now();
    if (record == null || !record.getRenewedAt().plus(LIFETIME).isAfter(now)) {
      return null;
    }
    var user = data.users().findById(record.getUserId()).orElse(null);
    if (user == null || user.isDeleted() || user.getAuthVersion() != record.getAuthVersion()) {
      return null;
    }
    Object principal;
    if (record.getLinkId() == null) {
      if (!local) {
        return null;
      }
      var credential = data.credentials().findById(user.getId()).orElse(null);
      if (credential == null) {
        return null;
      }
      principal = new AccountUser(user.getId(), user.getAuthVersion(), credential.getUsername(), "");
    } else {
      // The foreign key deletes this credential when the specific provider link is removed.
      principal = new SocialAccounts.Session(record.getLinkId());
    }
    if (record.getRenewedAt().plus(Duration.ofDays(1)).isBefore(now)) {
      record.renew(now);
      cookie(request, response, cookie.getValue());
    }
    var auth = new UsernamePasswordAuthenticationToken(principal, "", List.of());
    // OAuth replaces the current authentication during the callback.
    request.setAttribute(RequestGuard.ACCOUNT_ID, user.getId());
    request.setAttribute(ORIGINAL, auth);
    request.setAttribute(SIGNED_IN, record.getSignedInAt());
    return auth;
  }

  static Authentication original(HttpServletRequest request) {
    return (Authentication) request.getAttribute(ORIGINAL);
  }

  static void requireRecent(HttpServletRequest request) {
    if (!(request.getAttribute(SIGNED_IN) instanceof Instant at) || at.plusSeconds(600).isBefore(Instant.now())) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
    }
  }
}
