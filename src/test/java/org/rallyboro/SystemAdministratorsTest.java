package org.rallyboro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.security.SystemAdministrators;

class SystemAdministratorsTest {
  @Test
  void allows_EmptyOrMalformedAdministratorList_DeniesByDefaultOrRejectsConfiguration() {
    var first = new Actor(UUID.randomUUID(), null, false, true);
    var second = new Actor(UUID.randomUUID(), null, false, true);
    assertThat(new SystemAdministrators("  ").allows(first)).isFalse();
    var admins = new SystemAdministrators(first.id() + ", " + second.id());
    assertThat(admins.allows(first)).isTrue();
    assertThat(admins.allows(second)).isTrue();
    assertThat(admins.allows(new Actor(UUID.randomUUID(), null, false, true))).isFalse();
    assertThat(admins.allows(new Actor(first.id(), null, true, true))).isFalse();
    assertThat(admins.allows(new Actor(first.id(), UUID.randomUUID(), false, true))).isFalse();
    for (String invalid : List.of("admin", "1-2-3-4-5", first.id() + ",", "," + second.id())) {
      assertThatThrownBy(() -> new SystemAdministrators(invalid))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("RALLYBORO_SYSTEM_ADMINISTRATORS");
    }
  }
}
