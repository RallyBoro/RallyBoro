package org.rallyboro;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.graphql.ExecutionGraphQlService;
import org.springframework.graphql.test.tester.ExecutionGraphQlServiceTester;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "spring.datasource.url=jdbc:tc:postgresql:18.7-bookworm:///foundation",
      "spring.datasource.driver-class-name=org.testcontainers.jdbc.ContainerDatabaseDriver",
      "spring.datasource.username=test",
      "spring.datasource.password=test",
      "spring.profiles.active=production",
      "rallyboro.fixture.enabled=true"
    })
class FoundationTest {
  @Autowired Environment environment;
  @Autowired JdbcTemplate jdbc;
  @Autowired ExecutionGraphQlService execution;

  private HttpResponse<String> get(String path) throws Exception {
    return HttpClient.newHttpClient()
        .send(
            HttpRequest.newBuilder(
                    URI.create(
                        "http://localhost:" + environment.getProperty("local.server.port") + path))
                .GET()
                .build(),
            HttpResponse.BodyHandlers.ofString());
  }

  @Test
  void health_databaseAvailable_returnsUpWithoutDetails() throws Exception {
    var response = get("/actuator/health/readiness");
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("UP").doesNotContain("components", "password", "jdbc:");
  }

  @Test
  void fixture_productionProfile_doesNotInsertEvenWhenEnabled() {
    assertThat(jdbc.queryForObject("SELECT count(*) FROM foundation_probe", Integer.class))
        .isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE success", Integer.class))
        .isEqualTo(12);
  }

  @Test
  void home_request_rendersResponsivePage() throws Exception {
    var response = get("/");
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("RallyBoro", "width=device-width").doesNotContain("jdbc:");
    var stylesheet = Pattern.compile("href=\"([^\"]+\\.css)\"").matcher(response.body());
    assertThat(stylesheet.find()).isTrue();
    assertThat(get(stylesheet.group(1)).statusCode()).isEqualTo(200);
  }

  @Test
  void status_request_returnsStableContract() throws Exception {
    var response = get("/api/v1/status");
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("\"name\":\"RallyBoro\"", "\"stage\":\"staffing-pilot\"");
  }

  @Test
  void diagnostics_unexposedPaths_returnNotFound() throws Exception {
    for (String path : new String[] {"/actuator/env", "/actuator/configprops", "/api/v1/fixture"}) {
      assertThat(get(path).statusCode()).isIn(401, 403, 404);
    }
  }

  @Test
  void publicEvents_DefaultDeploymentFlag_DisablesSearchButPreservesPublicLinks() {
    var tester = ExecutionGraphQlServiceTester.create(execution);
    tester
        .document("{appInfo{publicDiscoveryEnabled}}")
        .execute()
        .path("appInfo.publicDiscoveryEnabled")
        .entity(Boolean.class)
        .isEqualTo(false);
    UUID org = UUID.randomUUID(), event = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO organization(id,name) VALUES (?, 'Synthetic public organization')", org);
    jdbc.update("INSERT INTO event_series(id,organization_id) VALUES (?,?)", event, org);
    jdbc.update(
        "INSERT INTO"
            + " event(series_id,id,organization_id,title,event_date,timezone,visibility,discoverable)"
            + " VALUES (?,?,?,'Public link','2026-12-07','UTC','PUBLIC',true)",
        event,
        event,
        org);
    try {
      tester
          .document(
              "{publicEvents(input:{fromDate:\"2026-12-07\",throughDate:\"2026-12-07\"}){total"
                  + " items{id}}}")
          .execute()
          .errors()
          .satisfy(
              errors -> {
                assertThat(errors).hasSize(1);
                assertThat(errors.getFirst().getExtensions())
                    .containsEntry("code", "FEATURE_DISABLED");
              });
      tester
          .document("query($id:ID!){publicEvent(id:$id){id title}}")
          .variable("id", event.toString())
          .execute()
          .path("publicEvent.title")
          .entity(String.class)
          .isEqualTo("Public link");
    } finally {
      jdbc.update("DELETE FROM event WHERE id=?", event);
      jdbc.update("DELETE FROM event_series WHERE id=?", event);
      jdbc.update("DELETE FROM organization WHERE id=?", org);
    }
  }

  @Test
  void discoverApi_AnonymousClient_FindsSchemaAndGuidanceWithoutCredentials() throws Exception {
    assertThat(get("/").body())
        .contains("service-doc", "service-desc", "/llms.txt", "/.well-known/api-catalog");
    var catalog = get("/.well-known/api-catalog");
    assertThat(catalog.statusCode()).isEqualTo(200);
    assertThat(catalog.headers().firstValue("Content-Type").orElseThrow())
        .startsWith("application/linkset+json");
    assertThat(catalog.body()).contains("/graphql", "/api/docs", "/api/schema.graphql");
    assertThat(get("/api/docs").body())
        .contains(
            "<summary>signup</summary>",
            "<summary>saveEvent</summary>",
            "organizers",
            "<summary>createPersonalToken</summary>")
        .doesNotContain("{{queries}}");
    assertThat(get("/api/docs.css").statusCode()).isEqualTo(200);
    assertThat(get("/api/schema.graphql").body())
        .contains("type Mutation", "signupGuidance", "Volunteer access", "createPersonalToken");
    assertThat(get("/llms.txt").body())
        .contains("POST /graphql", "/api/schema.graphql")
        .doesNotContain("rb_");
  }
}
