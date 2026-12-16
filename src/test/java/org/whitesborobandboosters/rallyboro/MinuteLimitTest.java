package org.whitesborobandboosters.rallyboro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.whitesborobandboosters.rallyboro.security.MinuteLimit;

class MinuteLimitTest {
  @Test
  void allow_FullWindow_AdmitsNewAddressesNextMinute() {
    Clock clock = mock(Clock.class);
    when(clock.millis()).thenReturn(59999L);
    var limit = new MinuteLimit(clock, 2);
    assertThat(limit.allow("one", 1)).isTrue();
    assertThat(limit.allow("one", 1)).isFalse();
    assertThat(limit.allow("two", 2)).isTrue();
    assertThat(limit.allow("three", 1)).isFalse();
    assertThat(limit.allow("two", 2)).isTrue();
    when(clock.millis()).thenReturn(60000L);
    assertThat(limit.allow("three", 1)).isTrue();
    assertThat(limit.allow("one", 1)).isTrue();
  }
}
