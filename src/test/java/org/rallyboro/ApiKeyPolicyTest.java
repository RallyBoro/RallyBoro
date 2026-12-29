package org.rallyboro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;
import org.rallyboro.security.ApiKeyPolicy;

class ApiKeyPolicyTest {
  @Test
  void configure_FiniteChoices_RejectsNever() {
    var policy = new ApiKeyPolicy("7,30,90", "7");
    assertThat(policy.days()).containsExactly(7, 30, 90);
    assertThat(policy.defaultDays()).isEqualTo(7);
    assertThat(policy.allows(null)).isFalse();
  }

  @Test
  void configure_CustomLifetimes_UsesExplicitPolicy() {
    var policy = new ApiKeyPolicy("1, 14, 180, never", "14");
    assertThat(policy.days()).containsExactly(1, 14, 180);
    assertThat(policy.defaultDays()).isEqualTo(14);
    assertThat(policy.allows(null)).isTrue();
    assertThat(policy.allows(7)).isFalse();
    assertThat(new ApiKeyPolicy("never", "never").defaultDays()).isNull();
  }

  @Test
  void configure_InvalidChoicesOrDefault_RejectsPolicy() {
    for (String options : new String[] {"7,0", "7,-1", "7,", "7,7", "7,unknown", "30"}) {
      assertThatIllegalArgumentException().isThrownBy(() -> new ApiKeyPolicy(options, "7"));
    }
    assertThatIllegalArgumentException().isThrownBy(() -> new ApiKeyPolicy("7", "never"));
    assertThatIllegalArgumentException().isThrownBy(() -> new ApiKeyPolicy("7", ""));
  }
}
