package org.rallyboro.domain;

import java.time.Duration;

/** Shared by request-time visibility checks and physical cleanup. */
public final class Retention {
  private Retention() {}

  public static final Duration ANSWERS = Duration.ofDays(90);
  public static final Duration DECLINED = Duration.ofDays(30);
  public static final Duration CONTACTS = Duration.ofDays(7);
  public static final Duration GUESTS = Duration.ofDays(365);
  public static final Duration NOTICES = Duration.ofDays(90);
  public static final Duration FAILED_MAIL = Duration.ofDays(30);
  public static final Duration TOKENS = Duration.ofDays(90);
  public static final Duration AUDIT = Duration.ofDays(365);
  public static final Duration STAFFING_RECEIPTS = Duration.ofDays(90);
}
