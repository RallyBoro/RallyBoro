package org.rallyboro.persistence;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.time.Instant;
import java.util.UUID;

@Entity
public class PromotionEmail {
  private static final int MAX_ATTEMPTS = 5;
  @Id private UUID id;
  private int attempts;
  private Instant dueAt;
  private boolean failed;

  protected PromotionEmail() {}

  public PromotionEmail(UUID request) {
    id = request;
    dueAt = Instant.now();
  }

  public UUID getId() {
    return id;
  }

  public boolean isFailed() {
    return failed;
  }

  public int getAttempts() {
    return attempts;
  }

  public boolean due() {
    return dueAt != null && !dueAt.isAfter(Instant.now());
  }

  public void fail() {
    failed = true;
    dueAt = null;
  }

  public void claim() {
    attempts++;
    dueAt = Instant.now().plusSeconds(300);
  }

  public void finish(boolean success) {
    failed = !success && attempts >= MAX_ATTEMPTS;
    dueAt = success || failed ? null : Instant.now().plusSeconds(30L << attempts);
  }
}
