package org.rallyboro.staffing;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.rallyboro.persistence.PromotionEmail;

class PromotionPolicyTest {
  @Test
  void beforeCutoff_ExactlyOneDay_IncludesOnlyTheBoundaryAndEarlier() {
    var start = Instant.parse("2030-11-03T06:00:00Z");
    var boundary = start.minusSeconds(86400);
    assertThat(ShiftQueue.beforeCutoff(boundary, start, 24)).isTrue();
    assertThat(ShiftQueue.beforeCutoff(boundary.plusNanos(1), start, 24)).isFalse();
    assertThat(ShiftQueue.beforeCutoff(boundary, start, 25)).isFalse();
  }

  @Test
  void finish_RepeatedDeliveryFailure_StopsRetryingAfterFiveAttempts() {
    var email = new PromotionEmail(UUID.randomUUID());
    for (int i = 0; i < 5; i++) {
      assertThat(email.isFailed()).isFalse();
      email.claim();
      email.finish(false);
    }
    assertThat(email.isFailed()).isTrue();
    assertThat(email.due()).isFalse();
  }
}
