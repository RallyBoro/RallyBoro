package org.rallyboro.staffing;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import org.rallyboro.domain.RegistrationStatus;
import org.rallyboro.domain.Retention;
import org.rallyboro.persistence.CancellationNotice;
import org.rallyboro.persistence.CancellationNoticeRepository;
import org.rallyboro.persistence.LockedRepository;
import org.rallyboro.persistence.MailAttempt;
import org.rallyboro.persistence.MemberInvitationMailRepository;
import org.rallyboro.persistence.PromotionEmail;
import org.rallyboro.persistence.PromotionEmailRepository;
import org.rallyboro.persistence.RegistrationRepository;
import org.rallyboro.persistence.ShiftRequestRepository;
import org.rallyboro.persistence.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@EnableScheduling
@ConditionalOnProperty("spring.mail.host")
public class StaffingMailDelivery {
  private final MemberInvitations invitations;
  private final MemberInvitationMailRepository memberMail;
  private final CancellationInbox inbox;
  private final CancellationNoticeRepository notices;
  private final UserRepository users;
  private final TransactionTemplate transactions;
  private final PromotionEmailRepository emails;
  private final ShiftRequestRepository requests;
  private final RegistrationRepository registrations;
  private final ShiftQueue queue;
  private final JavaMailSender sender;
  private final String from;
  private final String origin;

  StaffingMailDelivery(
      MemberInvitations invitations,
      MemberInvitationMailRepository memberMail,
      CancellationInbox inbox,
      CancellationNoticeRepository notices,
      UserRepository users,
      TransactionTemplate transactions,
      PromotionEmailRepository emails,
      ShiftRequestRepository requests,
      RegistrationRepository registrations,
      ShiftQueue queue,
      JavaMailSender sender,
      @Value("${rallyboro.email.from}") String from,
      @Value("${rallyboro.email.origin}") String origin) {
    this.invitations = invitations;
    this.memberMail = memberMail;
    this.inbox = inbox;
    this.notices = notices;
    this.users = users;
    this.transactions = transactions;
    this.emails = emails;
    this.requests = requests;
    this.registrations = registrations;
    this.queue = queue;
    this.sender = sender;
    this.from = from;
    this.origin = origin;
  }

  @Scheduled(fixedDelayString = "${rallyboro.staffing-mail-delay-ms:15000}")
  public void deliver() {
    for (var pending : emails.findTop20ByDueAtLessThanEqualOrderByDueAt(Instant.now())) {
      send(
          pending.getId(),
          emails,
          this::promotion,
          row -> requests.findById(row.getId()).orElseThrow().setRecipient(null));
    }
    for (var notice : notices.findTop20ByDueAtLessThanEqualOrderByDueAt(Instant.now())) {
      send(notice.getId(), notices, this::cancellation, row -> {});
    }
    for (var invitation : memberMail.findTop20ByDueAtLessThanEqualOrderByDueAt(Instant.now())) {
      send(invitation.getId(), memberMail, invitations::compose, row -> {});
    }
  }

  private record Claim(int attempt, SimpleMailMessage message) {}

  private <T extends MailAttempt> void send(
      UUID id, LockedRepository<T, UUID> outbox, Function<T, SimpleMailMessage> compose, Consumer<T> cleanup) {
    var claim =
        transactions.execute(status -> {
          var row = outbox.lockById(id).orElse(null);
          if (row == null || !row.due()) {
            return null;
          }
          row.claim();
          var message = compose.apply(row);
          if (message == null) {
            cleanup.accept(row);
            return null;
          }
          message.setFrom(from);
          return new Claim(row.getAttempts(), message);
        });
    if (claim == null) {
      return;
    }
    boolean delivered = false;
    try {
      sender.send(claim.message());
      delivered = true;
    } catch (RuntimeException failure) {
      // Do not log SMTP diagnostics containing private addresses.
    }
    boolean success = delivered;
    transactions.executeWithoutResult(status -> {
      var row = outbox.lockById(id).orElse(null);
      if (row != null && row.getAttempts() == claim.attempt()) {
        row.finish(success);
        if (success || row.isFailed()) {
          cleanup.accept(row);
        }
      }
    });
  }

  private SimpleMailMessage cancellation(CancellationNotice notice) {
    var address = inbox.address(users.findById(notice.getUserId()).orElseThrow());
    if (address == null || !notice.getCreatedAt().isAfter(Instant.now().minus(Retention.NOTICES))) {
      notice.fail();
      return null;
    }
    var message = new SimpleMailMessage();
    message.setTo(address);
    message.setSubject(notice.isScheduleChange() ? "RallyBoro schedule update" : "RallyBoro cancellation");
    message.setText(
        (notice.isScheduleChange()
                ? "Your organizer updated the schedule.\n\n"
                : "The organizer cancelled the following events or shifts. No action is required.\n\n")
            + notice.getDetails()
            + (notice.getReason() == null ? "" : "\n\nOrganizer’s message\n" + notice.getReason())
            + "\n\nReview My registrations at "
            + origin
            + " or use your private guest link.");
    return message;
  }

  private SimpleMailMessage promotion(PromotionEmail row) {
    UUID id = row.getId();
    var request = requests.findById(id).orElseThrow();
    var registration = registrations.findById(request.getRegistrationId()).orElseThrow();
    if (registration.getResponseId() != null || registration.getStatus() != RegistrationStatus.CONFIRMED) {
      row.finish(true);
      request.setRecipient(null);
      return null;
    }
    var address = queue.recipient(request);
    if (address == null) {
      row.fail();
      request.setRecipient(null);
      return null;
    }
    var shift = request.getShift();
    var event = shift.getJob().getEvent();
    var start = DateTimeFormatter.RFC_1123_DATE_TIME.format(shift.getStartsAt().atZone(ZoneId.of(event.getTimezone())));
    var message = new SimpleMailMessage();
    message.setTo(address);
    message.setSubject("Your RallyBoro shift is confirmed");
    message.setText(
        "A place opened on your waitlist. You are now confirmed for "
            + shift.getJob().getName()
            + " at "
            + event.getTitle()
            + " on "
            + start
            + ".\n\nReview your registration at "
            + origin
            + " or use your private guest link.");
    return message;
  }
}
