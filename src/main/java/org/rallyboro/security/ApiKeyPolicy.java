package org.rallyboro.security;

import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public final class ApiKeyPolicy {
  private final List<Integer> days;
  private final boolean neverAllowed;
  private final Integer defaultDays;

  public ApiKeyPolicy(
      @Value("${rallyboro.api-key-lifetimes:}") String options,
      @Value("${rallyboro.api-key-default-lifetime:}") String defaultLifetime,
      @Value("${rallyboro.api-key-max-days:90}") int maxDays) {
    if (options.isBlank()) {
      if (maxDays < 7 || maxDays > 365)
        throw new IllegalArgumentException("API key maximum must be between 7 and 365 days.");
      days = List.of(7, 30, 90, 365).stream().filter(day -> day <= maxDays).toList();
      neverAllowed = false;
    } else {
      var values = new ArrayList<Integer>();
      for (String option : options.split(",", -1)) {
        Integer value = parse(option);
        if (values.contains(value))
          throw new IllegalArgumentException("Duplicate API key lifetime: " + option);
        values.add(value);
      }
      neverAllowed = values.remove(null);
      days = List.copyOf(values);
    }
    defaultDays = defaultLifetime.isBlank() ? Integer.valueOf(7) : parse(defaultLifetime);
    if (!allows(defaultDays))
      throw new IllegalArgumentException("Default API key lifetime must be an allowed lifetime.");
  }

  private static Integer parse(String option) {
    String value = option.strip();
    if (value.equalsIgnoreCase("never")) return null;
    try {
      int days = Integer.parseInt(value);
      // Keep even the longest finite lifetime within PostgreSQL's timestamp range.
      if (days > 0 && days <= 100_000_000) return days;
    } catch (NumberFormatException ignored) {
      // Report the same configuration error for malformed and out-of-range values.
    }
    throw new IllegalArgumentException("API key lifetime must be 1–100000000 days or never.");
  }

  public boolean allows(Integer lifetime) {
    return lifetime == null ? neverAllowed : days.contains(lifetime);
  }

  public List<Integer> days() {
    return days;
  }

  public boolean neverAllowed() {
    return neverAllowed;
  }

  public Integer defaultDays() {
    return defaultDays;
  }
}
