package org.rallyboro.staffing;

import static org.rallyboro.staffing.DomainException.require;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.domain.Retention;
import org.rallyboro.persistence.CancellationNoticeRepository;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.UserEntity;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.security.AccountMail;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CancellationInbox {
  public record Notice(UUID id, String createdAt, String details, String reason) {}

  public record Inbox(boolean available, boolean subscribed, List<Notice> notices) {}

  private final PersistenceRepositories data;
  private final CancellationNoticeRepository notices;
  private final Optional<AccountMail> mail;
  private final boolean guestMail;

  public CancellationInbox(
      PersistenceRepositories data,
      CancellationNoticeRepository notices,
      Optional<AccountMail> mail,
      @Value("${rallyboro.cancellation-email-enabled}") boolean enabled,
      @Value("${rallyboro.guest-email-enabled:false}") boolean guestMail) {
    this.data = data;
    this.notices = notices;
    this.mail = enabled ? mail : Optional.empty();
    this.guestMail = guestMail;
  }

  private boolean available(UUID user) {
    return mail.isPresent()
        && (data.credentials().findById(user).map(c -> c.getVerifiedEmail() != null).orElse(false)
            || guestMail && data.guests().findById(user).map(g -> g.isEmailVerified()).orElse(false));
  }

  String address(UserEntity user) {
    if (mail.isEmpty() || user.getCancellationRecipient() == null) {
      return null;
    }
    UUID id = user.getId();
    try {
      return mail.get()
          .verifiedAddress(
              id,
              user.getCancellationRecipient(),
              data.credentials().findById(id).orElse(null),
              guestMail ? data.guests().findById(id).orElse(null) : null);
    } catch (IllegalStateException unreadable) {
      // An unusable address must never block a cancellation.
      return null;
    }
  }

  @Transactional(readOnly = true)
  public Inbox read(Actor actor, int page) {
    Access.requireSession(actor);
    require(page >= 0 && page < 10000, DomainErrorCode.INVALID_INPUT, "Invalid page.");
    var user = data.users().findById(actor.id()).orElseThrow(StaffingService::unavailable);
    return new Inbox(
        available(actor.id()),
        address(user) != null,
        notices
            .findByUserIdAndCreatedAtAfterOrderByCreatedAtDescIdDesc(
                actor.id(), Instant.now().minus(Retention.NOTICES), PageRequest.of(page, 20))
            .stream()
            .map(n -> new Notice(n.getId(), n.getCreatedAt().toString(), n.getDetails(), n.getReason()))
            .toList());
  }

  @Transactional
  public boolean subscribe(Actor actor, boolean subscribed, String guestEmail) {
    Access.requireSession(actor);
    var user = data.users().lockById(actor.id()).orElseThrow(StaffingService::unavailable);
    if (!subscribed) {
      user.setCancellationRecipient(null);
      return true;
    }
    require(
        available(actor.id()),
        DomainErrorCode.FEATURE_DISABLED,
        "Cancellation email requires a verified address and enabled delivery.");
    user.setCancellationRecipient(
        mail.orElseThrow()
            .verifiedRecipient(
                actor.id(),
                data.credentials().findById(actor.id()).orElse(null),
                guestMail ? data.guests().findById(actor.id()).orElse(null) : null,
                guestEmail));
    return true;
  }
}
