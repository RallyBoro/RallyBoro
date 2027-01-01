package org.rallyboro.security;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.persistence.CredentialEntity;
import org.rallyboro.persistence.ParticipantEntity;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.UserEntity;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.staffing.DomainException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Accounts {
  private static final Pattern USERNAME = Pattern.compile("[a-zA-Z0-9_-]{3,40}");

  private final PersistenceRepositories data;
  private final PasswordEncoder encoder;
  private final boolean enabled;
  private final int limit;
  private final int minimum;
  private final Optional<AccountMail> mail;
  private final boolean externalMessagingRequired;

  public boolean externalMessagingRequired() {
    return externalMessagingRequired;
  }

  private void requireKeyRecoveryEnabled() {
    if (externalMessagingRequired) {
      throw new DomainException(DomainErrorCode.FEATURE_DISABLED, "This site requires email for password recovery.");
    }
  }

  public boolean emailEnabled() {
    return enabled && mail.isPresent();
  }

  private AccountMail mail() {
    return mail.filter(m -> enabled)
        .orElseThrow(() -> new DomainException(DomainErrorCode.FEATURE_DISABLED, "Email recovery is disabled."));
  }

  public int minimumPasswordLength() {
    return minimum;
  }

  private final MinuteLimit attempts = new MinuteLimit();

  public record AccountCreated(UUID id, String recoveryKey) {}

  public Accounts(
      PersistenceRepositories data,
      PasswordEncoder encoder,
      @Value("${rallyboro.local-accounts:true}") boolean enabled,
      @Value("${rallyboro.account-attempts-per-minute:10}") int limit,
      @Value("${rallyboro.password-min-length}") int minimum,
      @Value("${rallyboro.require-external-messaging:false}") boolean requireExternalMessaging,
      Optional<AccountMail> mail) {
    this.externalMessagingRequired = enabled && requireExternalMessaging && mail.isPresent();
    this.mail = mail;
    if (minimum < 8 || minimum > 72) {
      throw new IllegalArgumentException("Password minimum must be between 8 and 72.");
    }
    this.minimum = minimum;
    this.data = data;
    this.encoder = encoder;
    this.enabled = enabled;
    this.limit = limit;
  }

  public static String secret() {
    byte[] bytes = new byte[32];
    new SecureRandom().nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  private enum Operation {
    REGISTRATION,
    VERIFICATION,
    RECOVERY,
    ACCOUNT_CHANGE
  }

  private void throttle(Operation operation, String key) {
    if (!enabled) {
      throw new DomainException(DomainErrorCode.FORBIDDEN, "Local account creation and recovery are disabled.");
    }
    if (!attempts.allow(operation + ":" + key, limit)) {
      throw new DomainException(DomainErrorCode.LIMIT_EXCEEDED, "Too many account requests. Please try again later.");
    }
  }

  public static String username(String value) {
    if (value == null || !USERNAME.matcher(value).matches()) {
      throw new DomainException(
          DomainErrorCode.INVALID_INPUT, "Username must be 3–40 letters, digits, underscores, or hyphens.");
    }
    return value.toLowerCase(Locale.ROOT);
  }

  private String hash(String password) {
    int bytes = password == null ? 0 : password.getBytes(StandardCharsets.UTF_8).length;
    if (password == null || password.codePointCount(0, password.length()) < minimum) {
      throw new DomainException(DomainErrorCode.INVALID_INPUT, "Use at least " + minimum + " characters.");
    }
    if (bytes > 72) {
      throw new DomainException(DomainErrorCode.INVALID_INPUT, "That password is too long. Try a shorter one.");
    }
    return encoder.encode(password);
  }

  @Transactional
  public AccountCreated register(String name, String displayName, String password, String address) {
    return register(name, displayName, password, null, null, address);
  }

  @Transactional
  public AccountCreated register(
      String name, String displayName, String password, String email, String code, String address) {
    throttle(Operation.REGISTRATION, address);
    String normalized = username(name);
    if (displayName == null || displayName.isBlank() || displayName.length() > 80) {
      throw new DomainException(DomainErrorCode.INVALID_INPUT, "Display name must be 1–80 characters.");
    }
    if (data.credentials().existsByUsername(normalized)) {
      throw new DomainException(DomainErrorCode.CONFLICT, "This username is unavailable.");
    }
    String passwordHash = hash(password), key = secret();
    UUID id = UUID.randomUUID();
    var user = new UserEntity(id);
    user.setDisplayName(displayName.strip());
    data.users().persist(user);
    var credential = new CredentialEntity(id);
    credential.setUsername(normalized);
    credential.setPasswordHash(passwordHash);
    credential.setRecoveryHash(SecurityConfig.digest(key));
    if (externalMessagingRequired || email != null || code != null) {
      mail().verify(credential, "register", email, code);
    }
    data.credentials().persist(credential);
    var participant = new ParticipantEntity(id);
    participant.setUserId(id);
    data.participants().persist(participant);
    return new AccountCreated(id, key);
  }

  @Transactional
  public String recover(String name, String key, String password, String address) {
    throttle(Operation.RECOVERY, address);
    requireKeyRecoveryEnabled();
    if (key == null || key.length() > 100) {
      throw new DomainException(DomainErrorCode.FORBIDDEN, "Invalid username or recovery key.");
    }
    var found = data.credentials().findByUsername(username(name));
    var credential = found.isEmpty() ? null : data.credentials().lockById(found.get().getId()).orElse(null);
    if (credential == null || !SecurityConfig.digest(key).equals(credential.getRecoveryHash())) {
      throw new DomainException(DomainErrorCode.FORBIDDEN, "Invalid username or recovery key.");
    }
    return replacePassword(credential, hash(password));
  }

  private String replacePassword(CredentialEntity credential, String passwordHash) {
    String replacement = secret();
    credential.setPasswordHash(passwordHash);
    credential.setRecoveryHash(SecurityConfig.digest(replacement));
    credential.setUpdatedAt(Instant.now());
    invalidate(credential.getId());
    passwordNotice(credential);
    return replacement;
  }

  @Transactional
  public boolean changePassword(Actor actor, String current, String password, String address) {
    Access.requireSession(actor);
    throttle(Operation.ACCOUNT_CHANGE, actor.id().toString());
    var credential = verifiedCredential(actor, current);
    credential.setPasswordHash(hash(password));
    credential.setUpdatedAt(Instant.now());
    invalidate(actor.id());
    passwordNotice(credential);
    return true;
  }

  @Transactional
  public String rotateRecoveryKey(Actor actor, String current, String address) {
    Access.requireSession(actor);
    throttle(Operation.ACCOUNT_CHANGE, actor.id().toString());
    requireKeyRecoveryEnabled();
    var credential = verifiedCredential(actor, current);
    String key = secret();
    credential.setRecoveryHash(SecurityConfig.digest(key));
    credential.setUpdatedAt(Instant.now());
    return key;
  }

  private CredentialEntity verifiedCredential(Actor actor, String current) {
    var credential = data.credentials().lockById(actor.id()).orElse(null);
    if (credential == null
        || current == null
        || current.length() > 100
        || !encoder.matches(current, credential.getPasswordHash())) {
      throw new DomainException(DomainErrorCode.FORBIDDEN, "The current password is incorrect.");
    }
    return credential;
  }

  private void passwordNotice(CredentialEntity credential) {
    mail.ifPresent(m -> m.notifyChange(m.email(credential), "Your RallyBoro password was changed."));
  }

  @Transactional
  public boolean requestVerification(Actor actor, String email, String address) {
    throttle(Operation.VERIFICATION, actor == null ? address : actor.id().toString());
    if (actor != null) {
      Access.requireSession(actor);
    }
    String purpose = actor == null ? "register" : verificationPurpose(local(actor));
    mail().sendCode(purpose, email);
    return true;
  }

  private CredentialEntity local(Actor actor) {
    return data.credentials()
        .findById(actor.id())
        .orElseThrow(() -> new DomainException(DomainErrorCode.FORBIDDEN, "A local account is required."));
  }

  private String verificationPurpose(CredentialEntity credential) {
    return "change:" + credential.getId() + ":" + AccountMail.state(credential);
  }

  @Transactional(readOnly = true)
  public String recoveryEmail(Actor actor) {
    Access.requireSession(actor);
    return mail().email(local(actor));
  }

  @Transactional
  public boolean changeEmail(Actor actor, String current, String email, String code, String address) {
    Access.requireSession(actor);
    throttle(Operation.ACCOUNT_CHANGE, actor.id().toString());
    var credential = verifiedCredential(actor, current);
    String old = mail().email(credential);
    mail().verify(credential, verificationPurpose(credential), email, code);
    data.memberships().findByIdUserId(actor.id()).forEach(member -> member.setInvitationConsent(null));
    credential.setUpdatedAt(Instant.now());
    mail().notifyChange(old, "Your RallyBoro recovery address was changed.");
    return true;
  }

  @Transactional
  public boolean requestReset(String name, String address) {
    throttle(Operation.RECOVERY, address);
    var provider = mail();
    if (name != null && USERNAME.matcher(name).matches()) {
      data.credentials().findByUsername(username(name)).ifPresent(provider::requestReset);
    }
    return true;
  }

  @Transactional
  public String reset(String token, String password, String address) {
    throttle(Operation.RECOVERY, address);
    var provider = mail();
    String encoded = hash(password);
    var reset = provider.consume(token);
    var credential = data.credentials().lockById(reset.id()).orElseThrow(AccountMail::invalidLink);
    if (!AccountMail.state(credential).equals(reset.state())) {
      throw AccountMail.invalidLink();
    }
    return replacePassword(credential, encoded);
  }

  private void invalidate(UUID id) {
    var user = data.users().lockById(id).orElseThrow();
    user.setCalendar(null, null);
    user.setAuthVersion(user.getAuthVersion() + 1);
    data.browserSignIns().deleteByUserId(id);
    data.tokens().findByUserId(id).forEach(token -> token.setRevoked(true));
  }
}
