package org.whitesborobandboosters.rallyboro.security;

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
    this(Clock.systemUTC(), 10_000);
  }

  public MinuteLimit(Clock clock, int capacity) {
    this.clock = clock;
    this.capacity = capacity;
  }

  public synchronized boolean allow(String key, int limit) {
    long current = clock.millis() / 60_000;
    if (current != minute) {
      counts.clear();
      minute = current;
    }
    int count = counts.getOrDefault(key, 0);
    if (count >= limit || (count == 0 && counts.size() >= capacity)) return false;
    counts.put(key, count + 1);
    return true;
  }
}
