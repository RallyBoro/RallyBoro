package org.rallyboro.staffing;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class EventCreationLimitTest {
  @Test
  void reserve_BatchOverRemainingAllowance_RejectsWholeBatchWithoutConsumingRemainder() {
    var limit = new EventCreationLimit(60);
    var organizer = UUID.randomUUID();
    limit.reserve(organizer, 59);
    assertThatThrownBy(() -> limit.reserve(organizer, 2)).isInstanceOf(DomainException.class);
    limit.reserve(organizer, 1);
    assertThatThrownBy(() -> limit.reserve(organizer, 1)).isInstanceOf(DomainException.class);
    var second = UUID.randomUUID();
    limit.reserve(second, 366);
    assertThatThrownBy(() -> limit.reserve(second, 1)).isInstanceOf(DomainException.class);
  }
}
