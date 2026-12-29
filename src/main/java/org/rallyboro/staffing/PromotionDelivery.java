package org.rallyboro.staffing;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import org.rallyboro.domain.RegistrationStatus;
import org.rallyboro.persistence.PromotionEmailRepository;
import org.rallyboro.persistence.RegistrationRepository;
import org.rallyboro.persistence.ShiftRequestRepository;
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
public class PromotionDelivery {
  private final TransactionTemplate transactions;
  private final PromotionEmailRepository emails;
  private final ShiftRequestRepository requests;
  private final RegistrationRepository registrations;
  private final ShiftQueue queue;
  private final JavaMailSender sender;
  private final String from;
  private final String origin;

  PromotionDelivery(
      TransactionTemplate transactions,
      PromotionEmailRepository emails,
      ShiftRequestRepository requests,
      RegistrationRepository registrations,
      ShiftQueue queue,
      JavaMailSender sender,
      @Value("${rallyboro.email.from}") String from,
      @Value("${rallyboro.email.origin}") String origin) {
    this.transactions = transactions;
    this.emails = emails;
    this.requests = requests;
    this.registrations = registrations;
    this.queue = queue;
    this.sender = sender;
    this.from = from;
    this.origin = origin;
  }

  @Scheduled(fixedDelay = 15000)
  public void deliver() {
    for (var pending : emails.findTop20ByDueAtLessThanEqualOrderByDueAt(Instant.now())) {
      UUID id = pending.getId();
      var claim = transactions.execute(status -> claim(id));
      if (claim == null) {
        continue;
      }
      boolean delivered = false;
      try {
        sender.send(claim.message());
        delivered = true;
      } catch (RuntimeException failure) {
        // SMTP diagnostics can contain recipient addresses. Record the outcome only.
      }
      boolean success = delivered;
      transactions.executeWithoutResult(status -> {
        var row = emails.lockById(id).orElseThrow();
        if (row.getAttempts() == claim.attempt()) {
          row.finish(success);
          if (success || row.isFailed()) {
            requests.findById(id).orElseThrow().setRecipient(null);
          }
        }
      });
    }
  }

  private record Claim(int attempt, SimpleMailMessage message) {}

  private Claim claim(UUID id) {
    var row = emails.lockById(id).orElseThrow();
    if (!row.due()) {
      return null;
    }
    row.claim();
    var request = requests.findById(id).orElseThrow();
    var registration = registrations.findById(request.getRegistrationId()).orElseThrow();
    if (registration.getStatus() != RegistrationStatus.CONFIRMED) {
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
    message.setFrom(from);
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
    return new Claim(row.getAttempts(), message);
  }
}
