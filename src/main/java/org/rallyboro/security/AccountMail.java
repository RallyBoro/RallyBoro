package org.rallyboro.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.persistence.CredentialEntity;
import org.rallyboro.persistence.GuestAccessEntity;
import org.rallyboro.staffing.DomainException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/** Single-instance pilot. Restarting expires outstanding proofs without losing verified addresses. */
@Service
@ConditionalOnProperty("spring.mail.host")
public class AccountMail {
  private static final Pattern EMAIL_ADDRESS = Pattern.compile("[!-~]+@[a-zA-Z0-9.-]+");

  private final ApplicationEventPublisher events;
  private final ContactCipher key;
  private final String origin;
  private final SecretKeySpec guestIndex;
  private final SecureRandom random = new SecureRandom();
  private final MinuteLimit sends = new MinuteLimit();
  // Independent quotas prevent code requests from revealing whether a reset was sent.
  private final MinuteLimit resetSends = new MinuteLimit();
  private final Cache<String, Boolean> codes = grants();
  private final Cache<String, Reset> resets = grants();

  private static <T> Cache<String, T> grants() {
    return Caffeine.newBuilder().maximumSize(2000).expireAfterWrite(Duration.ofMinutes(15)).build();
  }

  record Reset(UUID id, String state) {}

  // Do not include message contents in Spring event diagnostics.
  record Delivery(String recipient, String subject, String body) {
    @Override
    public String toString() {
      return "Account mail";
    }
  }

  public AccountMail(
      ApplicationEventPublisher events,
      @Value("${rallyboro.email.key}") String encoded,
      @Value("${rallyboro.email.origin}") String origin) {
    this.events = events;
    byte[] bytes = Base64.getDecoder().decode(encoded);
    if (bytes.length != 32) {
      throw new IllegalArgumentException("Email encryption requires a 32-byte key.");
    }
    key = new ContactCipher(bytes, "RallyBoro account email v1");
    guestIndex = new SecretKeySpec(ContactCipher.deriveKey(bytes, "RallyBoro guest email index v1"), "HmacSHA256");
    URI uri = URI.create(origin);
    if (uri.getHost() == null
        || uri.getUserInfo() != null
        || uri.getQuery() != null
        || uri.getFragment() != null
        || !uri.getPath().isEmpty()
        || !("https".equals(uri.getScheme())
            || ("http".equals(uri.getScheme()) && "127.0.0.1".equals(uri.getHost())))) {
      throw new IllegalArgumentException("Set an HTTPS email origin without a path or trailing slash.");
    }
    this.origin = origin;
  }

  public void sendGuestCode(String input, String invitation) {
    sendCode(guestPurpose(invitation), input);
  }

  public void sendGuestLink(String input, String returnKey) {
    events.publishEvent(
        new Delivery(
            address(input),
            "Your private RallyBoro guest link",
            "Use this private link to manage your guest shifts for up to 24 hours. "
                + "Anyone with this link can manage your bookings. Do not forward it.\n\n"
                + origin
                + "/guest#key="
                + returnKey
                + "\n\nAfter it expires, verify your email again at "
                + origin
                + "/guest."));
  }

  private static String guestPurpose(String invitation) {
    return invitation == null ? "guest-return" : "guest-join:" + SecurityConfig.digest(invitation);
  }

  public String verifyGuest(String input, String code, String invitation) {
    String email = address(input);
    consumeCode(guestPurpose(invitation), email, code);
    return tag(email);
  }

  public byte[] verifiedRecipient(UUID request, CredentialEntity credential, GuestAccessEntity guest, String input) {
    if (credential != null && credential.getVerifiedEmail() != null) {
      return key.encrypt(request, email(credential));
    }
    if (guest != null && guest.matchesEmail(tag(address(input)))) {
      return key.encrypt(request, address(input));
    }
    throw new DomainException(DomainErrorCode.INVALID_INPUT, "Use your verified email address.");
  }

  public String verifiedAddress(UUID request, byte[] encrypted, CredentialEntity credential, GuestAccessEntity guest) {
    if (encrypted == null) {
      return null;
    }
    String recipient = key.decrypt(request, encrypted);
    boolean verified =
        credential != null && credential.getVerifiedEmail() != null && recipient.equals(email(credential));
    return verified || (guest != null && guest.matchesEmail(tag(recipient))) ? recipient : null;
  }

  public String unsubscribeToken(UUID consent) {
    return tag("member-invitations:" + consent);
  }

  private String tag(String email) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(guestIndex);
      return HexFormat.of().formatHex(mac.doFinal(email.getBytes(StandardCharsets.UTF_8)));
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException(ex);
    }
  }

  static String address(String input) {
    String email = input == null ? "" : input.strip();
    try {
      if (email.length() <= 254
          && EMAIL_ADDRESS.matcher(email).matches()
          && email.equals(new InternetAddress(email, true).getAddress())) {
        int domain = email.lastIndexOf('@') + 1;
        return email.substring(0, domain) + email.substring(domain).toLowerCase(Locale.ROOT);
      }
    } catch (AddressException ignored) {
      // Never echo the address in an exception.
    }
    throw new DomainException(DomainErrorCode.INVALID_INPUT, "Enter a valid email address.");
  }

  private boolean allowed(MinuteLimit sends, String email) {
    return sends.allow(SecurityConfig.digest(email.toLowerCase(Locale.ROOT)), 2) && sends.allow("all", 30);
  }

  private static String proof(String purpose, String email, String code) {
    return SecurityConfig.digest(purpose + "\n" + email + "\n" + code);
  }

  void sendCode(String purpose, String input) {
    String email = address(input);
    if (!allowed(sends, email)) {
      throw new DomainException(DomainErrorCode.LIMIT_EXCEEDED, "Please wait a minute before requesting another code.");
    }
    byte[] bytes = new byte[8];
    random.nextBytes(bytes);
    String code = HexFormat.of().withUpperCase().formatHex(bytes);
    codes.put(proof(purpose, email, code), true);
    events.publishEvent(
        new Delivery(
            email,
            "Verify your RallyBoro email",
            "Your verification code is "
                + code
                + "\n\n"
                + "Enter it in RallyBoro within 15 minutes. Never share it. If you did not request"
                + " this code, ignore this message."));
  }

  private void consumeCode(String purpose, String email, String code) {
    if (code == null
        || code.length() > 32
        || codes.asMap().remove(proof(purpose, email, code.strip().toUpperCase(Locale.ROOT))) == null) {
      throw new DomainException(
          DomainErrorCode.INVALID_INPUT, "That verification code is invalid or expired. Request a new code.");
    }
  }

  void verify(CredentialEntity credential, String purpose, String input, String code) {
    String email = address(input);
    consumeCode(purpose, email, code);
    credential.setVerifiedEmail(key.encrypt(credential.getId(), email));
  }

  public String email(CredentialEntity credential) {
    return key.decrypt(credential.getId(), credential.getVerifiedEmail());
  }

  // Compare after acquiring the credential lock so any intervening credential change wins.
  static String state(CredentialEntity credential) {
    return SecurityConfig.digest(
        credential.getPasswordHash()
            + ":"
            + credential.getRecoveryHash()
            + ":"
            + (credential.getVerifiedEmail() == null
                ? ""
                : Base64.getEncoder().encodeToString(credential.getVerifiedEmail())));
  }

  void requestReset(CredentialEntity credential) {
    String recipient = email(credential);
    if (recipient == null || !allowed(resetSends, recipient)) {
      return;
    }
    String token = Accounts.secret();
    resets.put(SecurityConfig.digest(token), new Reset(credential.getId(), state(credential)));
    events.publishEvent(
        new Delivery(
            recipient,
            "Reset your RallyBoro password",
            "To reset the password for "
                + credential.getUsername()
                + ", open this link within 15 minutes:\n\n"
                + origin
                + "/login#reset="
                + token
                + "\n\nThis link works once. If you did not request a reset, ignore this email."));
  }

  static DomainException invalidLink() {
    return new DomainException(
        DomainErrorCode.FORBIDDEN, "This reset link is invalid or expired. Request another link.");
  }

  Reset consume(String token) {
    if (token == null || token.length() != 43) {
      throw invalidLink();
    }
    Reset reset = resets.asMap().remove(SecurityConfig.digest(token));
    if (reset == null) {
      throw invalidLink();
    }
    return reset;
  }

  void notifyChange(String recipient, String change) {
    if (recipient != null) {
      events.publishEvent(
          new Delivery(
              recipient,
              "RallyBoro account security",
              change + " If this was not you, contact your RallyBoro administrator immediately."));
    }
  }
}
