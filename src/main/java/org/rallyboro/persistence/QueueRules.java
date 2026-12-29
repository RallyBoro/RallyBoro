package org.rallyboro.persistence;

import jakarta.persistence.Embeddable;

/** Null means use the job default. Both job defaults are off. */
@Embeddable
public record QueueRules(Boolean approvalRequired, Boolean waitlistEnabled) {
  public static final QueueRules INHERIT = new QueueRules(null, null);

  public static QueueRules of(QueueRules rules) {
    return rules == null ? INHERIT : rules;
  }
}
