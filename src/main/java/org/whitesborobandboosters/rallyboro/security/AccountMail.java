package org.whitesborobandboosters.rallyboro.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.whitesborobandboosters.rallyboro.persistence.CredentialEntity;
import org.whitesborobandboosters.rallyboro.staffing.DomainException;

/**
 * Single-instance pilot. Restarting expires outstanding proofs without losing verified addresses.
 */
@Service
@ConditionalOnProperty("spring.mail.host")
public class AccountMail {
  private final ApplicationEventPublisher events;
  private final SecretKeySpec key;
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
    if (bytes.length != 32)
      throw new IllegalArgumentException("Email encryption requires a 32-byte key.");
    key = new SecretKeySpec(deriveKey(bytes, "RallyBoro account email v1"), "AES");
    guestIndex =
        new SecretKeySpec(deriveKey(bytes, "RallyBoro guest email index v1"), "HmacSHA256");
    URI uri = URI.create(origin);
    if (uri.getHost() == null
        || uri.getUserInfo() != null
        || uri.getQuery() != null
        || uri.getFragment() != null
        || !uri.getPath().isEmpty()
        || !("https".equals(uri.getScheme())
            || ("http".equals(uri.getScheme()) && "127.0.0.1".equals(uri.getHost()))))
      throw new IllegalArgumentException(
          "Set an HTTPS email origin without a path or trailing slash.");
    this.origin = origin;
  }

  private static byte[] deriveKey(byte[] master, String label) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(master, "HmacSHA256"));
      return mac.doFinal(label.getBytes(StandardCharsets.UTF_8));
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException(ex);
    }
  }

  public void sendGuestCode(String input, String invitation) {
    sendCode(guestPurpose(invitation), input);
  }

  private static String guestPurpose(String invitation) {
    return invitation == null ? "guest-return" : "guest-join:" + SecurityConfig.digest(invitation);
  }

  public String verifyGuest(String input, String code, String invitation) {
    String email = address(input);
    consumeCode(guestPurpose(invitation), email, code);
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
          && email.matches("[!-~]+@[a-zA-Z0-9.-]+")
          && email.equals(new InternetAddress(email, true).getAddress())) {
        int domain = email.lastIndexOf('@') + 1;
        return email.substring(0, domain) + email.substring(domain).toLowerCase(Locale.ROOT);
      }
    } catch (AddressException ignored) {
      // Never echo the address in an exception.
    }
    throw new DomainException("INVALID_INPUT", "Enter a valid email address.");
  }

  private boolean allowed(MinuteLimit sends, String email) {
    return sends.allow(SecurityConfig.digest(email.toLowerCase(Locale.ROOT)), 2)
        && sends.allow("all", 30);
  }

  private static String proof(String purpose, String email, String code) {
    return SecurityConfig.digest(purpose + "\n" + email + "\n" + code);
  }

  void sendCode(String purpose, String input) {
    String email = address(input);
    if (!allowed(sends, email))
      throw new DomainException(
          "LIMIT_EXCEEDED", "Please wait a minute before requesting another code.");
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
        || codes.asMap().remove(proof(purpose, email, code.strip().toUpperCase(Locale.ROOT)))
            == null)
      throw new DomainException(
          "INVALID_INPUT", "That verification code is invalid or expired. Request a new code.");
  }

  void verify(CredentialEntity credential, String purpose, String input, String code) {
    String email = address(input);
    consumeCode(purpose, email, code);
    byte[] nonce = new byte[12];
    random.nextBytes(nonce);
    byte[] ciphertext =
        crypt(
            Cipher.ENCRYPT_MODE, credential.getId(), nonce, email.getBytes(StandardCharsets.UTF_8));
    credential.setVerifiedEmail(
        ByteBuffer.allocate(nonce.length + ciphertext.length).put(nonce).put(ciphertext).array());
  }

  String email(CredentialEntity credential) {
    if (credential.getVerifiedEmail() == null) return null;
    ByteBuffer buffer = ByteBuffer.wrap(credential.getVerifiedEmail());
    byte[] nonce = new byte[12];
    buffer.get(nonce);
    byte[] ciphertext = new byte[buffer.remaining()];
    buffer.get(ciphertext);
    return new String(
        crypt(Cipher.DECRYPT_MODE, credential.getId(), nonce, ciphertext), StandardCharsets.UTF_8);
  }

  private byte[] crypt(int mode, UUID id, byte[] nonce, byte[] input) {
    try {
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(mode, key, new GCMParameterSpec(128, nonce));
      cipher.updateAAD(id.toString().getBytes(StandardCharsets.UTF_8));
      return cipher.doFinal(input);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("Cannot process recovery email.", e);
    }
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
    if (recipient == null || !allowed(resetSends, recipient)) return;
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
        "FORBIDDEN", "This reset link is invalid or expired. Request another link.");
  }

  Reset consume(String token) {
    if (token == null || token.length() != 43) throw invalidLink();
    Reset reset = resets.asMap().remove(SecurityConfig.digest(token));
    if (reset == null) throw invalidLink();
    return reset;
  }

  void notifyChange(String recipient, String change) {
    if (recipient != null)
      events.publishEvent(
          new Delivery(
              recipient,
              "RallyBoro account security",
              change + " If this was not you, contact your RallyBoro administrator immediately."));
  }
}
