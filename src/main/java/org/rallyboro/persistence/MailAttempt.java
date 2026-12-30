package org.rallyboro.persistence;

import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import java.time.Instant;
import java.util.UUID;

@MappedSuperclass
public abstract class MailAttempt {
  private static final int MAX_ATTEMPTS = 5;
  @Id private UUID id;
  private int attempts;
  private Instant dueAt;
  private boolean failed;

  protected MailAttempt() {}

  protected MailAttempt(UUID request, boolean send) {
    id = request;
    dueAt = send ? Instant.now() : null;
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
