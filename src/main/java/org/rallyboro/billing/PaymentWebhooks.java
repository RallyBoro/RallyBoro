package org.rallyboro.billing;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Locale;
import org.rallyboro.billing.BillingPolicy.Provider;
import org.rallyboro.billing.PaymentProvider.InvalidWebhook;
import org.rallyboro.staffing.DomainException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PaymentWebhooks {
  private static final int MAX_BYTES = 256 * 1024;
  private final Payments payments;

  public PaymentWebhooks(Payments payments) {
    this.payments = payments;
  }

  @PostMapping("/billing/webhooks/{provider}")
  ResponseEntity<Void> receive(
      @PathVariable String provider, @RequestHeader HttpHeaders headers, HttpServletRequest request)
      throws IOException {
    Provider method;
    try {
      method = Provider.valueOf(provider.toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException unknown) {
      return ResponseEntity.notFound().build();
    }
    byte[] body = request.getInputStream().readNBytes(MAX_BYTES + 1);
    if (body.length > MAX_BYTES) {
      return ResponseEntity.status(413).build();
    }
    try {
      payments.webhook(method, headers, body);
      return ResponseEntity.noContent().build();
    } catch (InvalidWebhook invalid) {
      return ResponseEntity.badRequest().build();
    } catch (DomainException failure) {
      return ResponseEntity.status(
              switch (failure.code()) {
                case "FEATURE_DISABLED", "NOT_FOUND" -> 404;
                case "INVALID_INPUT" -> 400;
                default -> 503;
              })
          .build();
    }
  }
}
