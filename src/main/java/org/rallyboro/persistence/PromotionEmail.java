package org.rallyboro.persistence;

import jakarta.persistence.Entity;
import java.time.Instant;
import java.util.UUID;

@Entity
public class PromotionEmail extends MailAttempt {
  private Instant finishedAt;

  @Override
  public void finish(boolean success) {
    super.finish(success);
    if (success || isFailed()) {
      finishedAt = Instant.now();
    }
  }

  @Override
  public void fail() {
    super.fail();
    finishedAt = Instant.now();
  }

  protected PromotionEmail() {}

  public PromotionEmail(UUID request) {
    super(request, true);
  }
}
