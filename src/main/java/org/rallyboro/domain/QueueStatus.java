package org.rallyboro.domain;

public enum QueueStatus {
  PENDING,
  WAITLISTED,
  DECLINED,
  WITHDRAWN,
  CANCELLED,
  CONFIRMED;

  public boolean active() {
    return this == PENDING || this == WAITLISTED;
  }
}
