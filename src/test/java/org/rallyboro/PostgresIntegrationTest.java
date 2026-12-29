package org.rallyboro;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** One disposable PostgreSQL server per test JVM. Each class migrates its own empty database. */
@Import(TestPasswords.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
abstract class PostgresIntegrationTest {
  // Testcontainers cleans up at JVM exit. A class-scoped extension would stop it too early.
  private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.7-bookworm");

  static {
    POSTGRES.start();
  }

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry properties) throws SQLException {
    String name = "suite_" + UUID.randomUUID().toString().replace("-", "");
    String url = POSTGRES.getJdbcUrl();
    try (var connection = DriverManager.getConnection(url, POSTGRES.getUsername(), POSTGRES.getPassword());
        var statement = connection.createStatement()) {
      statement.execute("CREATE DATABASE " + name);
    }
    String jdbcUrl = url.replace("/" + POSTGRES.getDatabaseName(), "/" + name);
    properties.add("spring.datasource.url", () -> jdbcUrl);
    properties.add("spring.datasource.username", POSTGRES::getUsername);
    properties.add("spring.datasource.password", POSTGRES::getPassword);
  }
}
