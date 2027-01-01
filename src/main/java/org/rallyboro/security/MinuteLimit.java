package org.rallyboro.security;

import java.time.Clock;
import java.util.HashMap;
import java.util.Map;

/** One bounded, single-instance fixed window per operation family. */
public final class MinuteLimit {
  private final Clock clock;
  private final int capacity;
  private final Map<String, Integer> counts = new HashMap<>();
  private long minute;

  public MinuteLimit() {
    this(Clock.systemUTC());
  }

  MinuteLimit(Clock clock) {
    this(clock, 10_000);
  }

  public MinuteLimit(Clock clock, int capacity) {
    this.clock = clock;
    this.capacity = capacity;
  }

  public boolean allow(String key, int limit) {
    return allow(key, limit, 1);
  }

  public synchronized boolean allow(String key, int limit, int amount) {
    if (amount < 1) {
      throw new IllegalArgumentException("The request cost must be positive.");
    }
    long current = clock.millis() / 60_000;
    if (current != minute) {
      counts.clear();
      minute = current;
    }
    int count = counts.getOrDefault(key, 0);
    if (limit <= count || amount > limit - count || (count == 0 && counts.size() >= capacity)) {
      return false;
    }
    counts.put(key, count + amount);
    return true;
  }
}
