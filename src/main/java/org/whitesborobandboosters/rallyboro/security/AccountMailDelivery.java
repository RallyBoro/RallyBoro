package org.whitesborobandboosters.rallyboro.security;

import jakarta.annotation.PreDestroy;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@ConditionalOnProperty("spring.mail.host")
class AccountMailDelivery {
  private static final Logger log = LoggerFactory.getLogger(AccountMailDelivery.class);
  private final JavaMailSender sender;
  private final String from;
  private final ThreadPoolExecutor queue =
      new ThreadPoolExecutor(
          1,
          1,
          0,
          TimeUnit.SECONDS,
          new ArrayBlockingQueue<>(60),
          Thread.ofPlatform().daemon().name("account-mail").factory());

  AccountMailDelivery(
      JavaMailSender sender,
      @Value("${rallyboro.email.from}") String from,
      @Value("${spring.mail.host}") String host) {
    if (host.isBlank()) throw new IllegalArgumentException("SMTP host must not be blank.");
    this.from = AccountMail.address(from);
    this.sender = sender;
  }

  // Keep SMTP latency and delivery failures out of anonymous password-reset responses.
  @TransactionalEventListener
  void submit(AccountMail.Delivery delivery) {
    try {
      queue.execute(
          () -> {
            var message = new SimpleMailMessage();
            message.setFrom(from);
            message.setTo(delivery.recipient());
            message.setSubject(delivery.subject());
            message.setText(delivery.body());
            try {
              sender.send(message);
            } catch (RuntimeException failure) {
              log.warn(
                  "Account email could not be sent. Check SMTP configuration and provider status.");
            }
          });
    } catch (RejectedExecutionException full) {
      log.warn("Account email queue is full. Check SMTP availability.");
    }
  }

  @PreDestroy
  void close() {
    queue.shutdown();
  }
}
