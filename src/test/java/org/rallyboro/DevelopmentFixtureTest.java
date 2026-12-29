package org.rallyboro;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties = {"spring.profiles.active=development", "rallyboro.fixture.enabled=true"})
class DevelopmentFixtureTest extends PostgresIntegrationTest {
  @Autowired JdbcTemplate jdbc;
  @Autowired DevelopmentFixture fixture;

  @Test
  void fixture_repeatedStartup_preservesSingleSyntheticRecord() {
    // Assert startup itself seeded the row before exercising idempotency.
    assertThat(
            jdbc.queryForObject("SELECT count(*) FROM foundation_probe WHERE id='development-fixture'", Integer.class))
        .isEqualTo(1);
    fixture.run(null);
    fixture.run(null);
    assertThat(
            jdbc.queryForObject("SELECT count(*) FROM foundation_probe WHERE id='development-fixture'", Integer.class))
        .isEqualTo(1);
  }
}
