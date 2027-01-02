package org.rallyboro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.rallyboro.ConcurrentRequests.assertSingleWinner;
import static org.rallyboro.ConcurrentRequests.race;

import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.persistence.EntityManagerFactory;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.domain.QueueStatus;
import org.rallyboro.persistence.EventRepository;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.PushDeliveryRepository;
import org.rallyboro.persistence.PushDeviceRepository;
import org.rallyboro.persistence.QueueRules;
import org.rallyboro.persistence.RetentionService;
import org.rallyboro.persistence.StaffingSpecifications;
import org.rallyboro.push.PushDeliveryWorker;
import org.rallyboro.push.WebPush;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.security.Accounts;
import org.rallyboro.security.SecurityConfig;
import org.rallyboro.security.SystemAdministration;
import org.rallyboro.staffing.Calendars;
import org.rallyboro.staffing.CancellationInbox;
import org.rallyboro.staffing.Cancellations;
import org.rallyboro.staffing.DomainException;
import org.rallyboro.staffing.EventInvitations;
import org.rallyboro.staffing.EventPrint;
import org.rallyboro.staffing.Guests;
import org.rallyboro.staffing.ManagedGuests;
import org.rallyboro.staffing.ManagedGuests.Assignment;
import org.rallyboro.staffing.Models.AnswerInput;
import org.rallyboro.staffing.Models.EventInput;
import org.rallyboro.staffing.Models.JobInput;
import org.rallyboro.staffing.Models.PublicSearchInput;
import org.rallyboro.staffing.Models.Question;
import org.rallyboro.staffing.Models.QuestionKind;
import org.rallyboro.staffing.Models.ShiftInput;
import org.rallyboro.staffing.Models.ShiftRevision;
import org.rallyboro.staffing.PublicDiscovery;
import org.rallyboro.staffing.Reconfirmations;
import org.rallyboro.staffing.Reconfirmations.Pending;
import org.rallyboro.staffing.Rsvps;
import org.rallyboro.staffing.ShiftQueue;
import org.rallyboro.staffing.ShiftQueue.Action;
import org.rallyboro.staffing.StaffingAdjustments;
import org.rallyboro.staffing.StaffingAdjustments.Change;
import org.rallyboro.staffing.StaffingAdjustments.Plan;
import org.rallyboro.staffing.StaffingAdjustments.Target;
import org.rallyboro.staffing.StaffingService;
import org.rallyboro.staffing.Supplies;
import org.rallyboro.staffing.Supplies.SupplyInput;
import org.rallyboro.staffing.Supplies.SupplySelection;
import org.rallyboro.staffing.Templates;
import org.rallyboro.staffing.Templates.TemplateInput;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.graphql.ExecutionGraphQlService;
import org.springframework.graphql.test.tester.ExecutionGraphQlServiceTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      // All methods share one organizer while rebuilding event fixtures for each test.
      "rallyboro.event-creations-per-minute=1000",
      "rallyboro.managed-guests-enabled=true",
      "rallyboro.public-discovery=true",
      "rallyboro.templates-enabled=true",
      "rallyboro.approvals-enabled=true",
      "rallyboro.waitlists-enabled=true",
      "rallyboro.system-administrators=42df8198-ab97-4552-9ee3-a77f07da41ab"
    })
class StaffingTest extends PostgresIntegrationTest {
  @DynamicPropertySource
  static void pushConfiguration(DynamicPropertyRegistry properties) throws Exception {
    var key = new ECKeyGenerator(Curve.P_256).generate();
    properties.add("rallyboro.web-push.enabled", () -> "true");
    properties.add("rallyboro.web-push.subject", () -> "mailto:push@example.test");
    properties.add("rallyboro.web-push.private-key", () -> key.getD().toString());
    properties.add("rallyboro.web-push.public-key", () -> PushKeys.publicKey(key));
  }

  @MockitoBean PushDeliveryWorker scheduledDelivery;
  @Autowired PushDeviceRepository pushDevices;
  @Autowired PushDeliveryRepository pushDeliveries;
  @Autowired PersistenceRepositories repositories;
  @Autowired Access access;
  @Autowired TransactionTemplate transactions;
  @Autowired Environment environment;
  @Autowired JdbcTemplate db;
  @Autowired Cancellations cancellations;
  @Autowired Reconfirmations responses;
  @Autowired Calendars calendars;
  @Autowired CancellationInbox notices;
  @Autowired StaffingService service;

  @Test
  void eventRsvps_DisabledDeployment_HidesSettingsAndRejectsQueries(@Autowired Rsvps rsvps) {
    var event = eventForShift(fixture(2, 10));
    assertThat(service.event(actor(OWNER), event).rsvpRules()).isNull();
    assertThatThrownBy(() -> rsvps.summary(actor(OWNER), event)).hasMessageContaining("RSVPs are disabled");
  }

  @Autowired Guests guests;
  @Autowired EventInvitations invitations;
  @Autowired EventPrint print;
  @Autowired StaffingAdjustments adjustments;
  @Autowired SystemAdministration administration;
  @Autowired Templates templates;
  @Autowired Supplies supplies;
  @Autowired EventRepository events;
  @Autowired PublicDiscovery discovery;
  @Autowired ExecutionGraphQlService execution;
  private static final UUID ORG = UUID.fromString("00000000-0000-0000-0000-000000000001");
  private static final UUID ORG2 = UUID.fromString("00000000-0000-0000-0000-000000000002");
  private static final UUID OWNER = UUID.randomUUID(), VOL = UUID.randomUUID();
  private static final UUID OTHER = UUID.fromString("42df8198-ab97-4552-9ee3-a77f07da41ab");
  private static final String PASSWORD = "synthetic-test-password";
  private final ObjectMapper json = new ObjectMapper();

  @BeforeAll
  static void accounts(@Autowired JdbcTemplate db) {
    var fixtures = new TestAccounts(db, ORG);
    fixtures.add(OWNER, "organizer", "Organizer Test", PASSWORD, true);
    fixtures.add(VOL, "volunteer", "Volunteer Test", PASSWORD, false);
    fixtures.add(OTHER, "other", "Other Test", PASSWORD, false);
    db.update("INSERT INTO organization(id,name) VALUES (?,'Second organization')", ORG2);
  }

  @BeforeEach
  void clear() {
    // One database round trip, preserving foreign-key deletion order and shared account fixtures.
    db.batchUpdate(
        "DELETE FROM push_device",
        "DELETE FROM guest_conversion",
        "DELETE FROM guest_access",
        "DELETE FROM event_link_claim",
        "DELETE FROM event_invitation",
        "DELETE FROM system_admin_audit",
        "DELETE FROM event_template",
        "DELETE FROM supply_commitment",
        "DELETE FROM supply_request",
        "DELETE FROM mutation_receipt",
        "DELETE FROM promotion_email",
        "DELETE FROM shift_request",
        "DELETE FROM staffing_adjustment",
        "DELETE FROM cancellation_notice",
        "DELETE FROM registration",
        "DELETE FROM event_attendee",
        "DELETE FROM shift",
        "DELETE FROM job",
        "DELETE FROM event",
        "DELETE FROM event_series",
        "DELETE FROM agent_token");
  }

  private String url(String path) {
    return "http://localhost:" + environment.getProperty("local.server.port") + path;
  }

  private record Browser(HttpClient client, String csrf) {}

  private Browser login(String username) throws Exception {
    HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
    String token =
        json.readTree(
                client
                    .send(
                        HttpRequest.newBuilder(URI.create(url("/auth/csrf"))).GET().build(),
                        HttpResponse.BodyHandlers.ofString())
                    .body())
            .get("token")
            .asText();
    var result =
        client.send(
            HttpRequest.newBuilder(URI.create(url("/auth/login")))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("X-CSRF-TOKEN", token)
                .POST(HttpRequest.BodyPublishers.ofString("username=" + username + "&password=" + PASSWORD))
                .build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(result.statusCode()).isEqualTo(204);
    String next =
        json.readTree(
                client
                    .send(
                        HttpRequest.newBuilder(URI.create(url("/auth/csrf"))).GET().build(),
                        HttpResponse.BodyHandlers.ofString())
                    .body())
            .get("token")
            .asText();
    return new Browser(client, next);
  }

  private JsonNode gql(Browser browser, String query, Map<String, Object> variables) throws Exception {
    var response =
        browser
            .client()
            .send(
                HttpRequest.newBuilder(URI.create(url("/graphql")))
                    .header("Content-Type", "application/json")
                    .header("X-CSRF-TOKEN", browser.csrf())
                    .POST(
                        HttpRequest.BodyPublishers.ofString(
                            json.writeValueAsString(Map.of("query", query, "variables", variables))))
                    .build(),
                HttpResponse.BodyHandlers.ofString());
    assertThat(response.statusCode()).isEqualTo(200);
    return json.readTree(response.body());
  }

  @Test
  void saveEvent_PersonalHostingDisabled_RejectsMissingWorkspace() {
    assertThat(service.viewer(actor(OWNER)).personalHostingEnabled()).isFalse();
    assertThatThrownBy(() ->
            service.saveEvent(
                actor(OWNER), new EventInput(null, null, "Party", "", "", "2030-01-01", "UTC", "HIDDEN", false, null)))
        .isInstanceOf(DomainException.class);
  }

  private Actor actor(UUID user) {
    return new Actor(user, null, false, true);
  }

  private UUID fixture(int capacity, int hour) {
    String date = LocalDate.now().plusDays(10).toString();
    var event =
        service.saveEvent(
            actor(OWNER),
            new EventInput(
                null,
                ORG,
                "Community supper",
                "Synthetic event",
                "Community hall",
                date,
                "UTC",
                "PRIVATE",
                false,
                null));
    var job = service.saveJob(actor(OWNER), new JobInput(null, event.id(), "Welcome team", "", ""));
    UUID shift =
        service
            .saveShift(
                actor(OWNER),
                new ShiftInput(
                    null,
                    job.id(),
                    date + String.format("T%02d:00:00Z", hour),
                    date + String.format("T%02d:00:00Z", hour + 1),
                    capacity))
            .id();
    service.saveEvent(
        actor(OWNER),
        new EventInput(
            event.id(),
            ORG,
            event.title(),
            event.description(),
            event.location(),
            date,
            "UTC",
            "PRIVATE",
            true,
            event.revision()));
    return shift;
  }

  private String signup(UUID shift, UUID request) {
    return "mutation {signup(shiftId:\"" + shift + "\",requestId:\"" + request + "\"){id status}}";
  }

  private UUID eventForShift(UUID shift) {
    return db.queryForObject(
        "SELECT j.event_id FROM job j JOIN shift s ON s.job_id=j.id WHERE s.id=?", UUID.class, shift);
  }

  private String guidance(UUID event) {
    return "{signupGuidance(eventId:\"" + event + "\"){shiftId registrationId conflict}}";
  }

  @Test
  void review_ConfiguredBrowserAccount_FindsUnrelatedOrganizationWithoutGrantingAccess() throws Exception {
    var admin = login("other");
    var viewer = gql(admin, "{viewer{systemAdministrator memberships{organizationId canManage}}}", Map.of());
    assertThat(viewer.at("/data/viewer/systemAdministrator").asBoolean()).isTrue();
    assertThat(viewer.at("/data/viewer/memberships").size()).isEqualTo(1);
    assertThat(viewer.at("/data/viewer/memberships/0/canManage").asBoolean()).isFalse();
    var results = gql(admin, "{systemOrganizations(query:\"seCONd\"){id name}}", Map.of());
    assertThat(results.at("/data/systemOrganizations/0/id").asText()).isEqualTo(ORG2.toString());
    assertThat(administration.search(actor(OTHER), ORG2.toString(), 0)).hasSize(1);
    assertThat(administration.search(actor(OTHER), "%", 0)).isEmpty();
    var review =
        gql(
            admin,
            """
            mutation($id:ID!){reviewSystemOrganization(organizationId:$id){
              organization{id name} activity{actorId action createdAt}
            }}
            """,
            Map.of("id", ORG2));
    var action = review.at("/data/reviewSystemOrganization/activity/0");
    assertThat(action.path("actorId").asText()).isEqualTo(OTHER.toString());
    assertThat(action.path("action").asText()).isEqualTo("ORGANIZATION_REVIEWED");
    assertThat(administration.review(actor(OTHER), ORG).activity()).hasSize(1);
    assertThat(administration.review(actor(OTHER), ORG2).activity()).hasSize(2);
    assertThat(service.viewer(actor(OTHER)).memberships()).hasSize(1);
    var hidden =
        service.saveEvent(
            actor(OWNER),
            new EventInput(
                null,
                ORG,
                "Private draft",
                "",
                "",
                LocalDate.now().plusDays(5).toString(),
                "UTC",
                "HIDDEN",
                false,
                null));
    assertThatThrownBy(() -> service.event(actor(OTHER), hidden.id())).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> service.coverage(actor(OTHER), hidden.id(), 10, 0)).isInstanceOf(DomainException.class);
  }

  @Test
  void review_OwnerGuestOrApiKey_DeniesAccessWithoutWritingAudit() throws Exception {
    var owner = login("organizer");
    assertThat(gql(owner, "{viewer{systemAdministrator}}", Map.of()).at("/data/viewer/systemAdministrator").asText())
        .isEqualTo("false");
    for (String query :
        List.of(
            "{systemOrganizations(query:\"Second\"){id}}",
            "mutation{reviewSystemOrganization(organizationId:\"" + ORG + "\"){activity{id}}}")) {
      assertThat(gql(owner, query, Map.of()).at("/errors/0/extensions/code").asText()).isEqualTo("FORBIDDEN");
    }
    for (var denied :
        List.of(
            actor(VOL),
            new Actor(OTHER, null, true, true),
            new Actor(OTHER, ORG, true, true),
            new Actor(OTHER, ORG, false, true))) {
      assertThatThrownBy(() -> administration.search(denied, "Second", 0)).isInstanceOf(DomainException.class);
      assertThatThrownBy(() -> administration.review(denied, ORG2)).isInstanceOf(DomainException.class);
    }
    assertThatThrownBy(() -> administration.review(actor(OTHER), UUID.randomUUID()))
        .isInstanceOf(DomainException.class);
    assertThat(db.queryForObject("SELECT count(*) FROM system_admin_audit", Integer.class)).isZero();
  }

  @Test
  void applyTemplate_SelectedDates_CreatesIndependentHiddenDrafts() {
    var owner = actor(OWNER);
    var shift = fixture(2, 9);
    var event = service.event(owner, eventForShift(shift));
    var date = LocalDate.parse(event.eventDate());
    var item = supplies.save(owner, new SupplyInput(event.id(), null, null, "Table", "", true, 4));
    supplies.commit(actor(VOL), List.of(new SupplySelection(item, 0, 0, event.eventDate())), 2);
    service.signup(actor(VOL), shift, VOL, UUID.randomUUID(), false);
    service.addEventDates(
        owner, event.id(), event.revision(), List.of(date.plusDays(2).toString(), date.plusDays(9).toString()));
    var template = templates.save(owner, new TemplateInput(ORG, null, null, "Festival", "", event.id(), true));
    assertThat(template.dates()).extracting(Templates.Occurrence::offset).containsExactly(0, 2, 9);
    assertThatThrownBy(() -> templates.list(actor(VOL), ORG)).isInstanceOf(DomainException.class);
    assertThatThrownBy(
            () -> templates.apply(owner, ORG, template.id(), template.revision(), "2034-02-01", List.of(0, 5)))
        .isInstanceOf(DomainException.class);
    var ids = templates.apply(owner, ORG, template.id(), template.revision(), "2034-02-01", List.of(2, 9));
    assertThat(ids).hasSize(2);
    var copy = service.event(owner, ids.getFirst());
    assertThat(copy.eventDate()).isEqualTo("2034-02-03");
    assertThat(service.event(owner, ids.getLast()).eventDate()).isEqualTo("2034-02-10");
    assertThat(copy.seriesId()).isNotEqualTo(event.seriesId());
    assertThat(copy.visibility()).isEqualTo("HIDDEN");
    assertThat(copy.published() || copy.signupOpen()).isFalse();
    var slot = copy.jobs().getFirst().shifts().getFirst();
    assertThat(slot.startsAt()).isEqualTo("2034-02-03T09:00:00Z");
    assertThat(slot.filled()).isZero();
    var request = supplies.list(owner, copy.id()).getFirst();
    assertThat(request.id()).isNotEqualTo(item);
    assertThat(request.remaining()).isEqualTo(4);
    assertThat(request.contributors()).isEmpty();
    var edited =
        templates.save(owner, new TemplateInput(ORG, template.id(), template.revision(), "New", "", event.id(), false));
    assertThat(edited.dates()).hasSize(1);
    assertThatThrownBy(() -> templates.delete(owner, ORG, template.id(), template.revision()))
        .isInstanceOf(DomainException.class);
    templates.delete(owner, ORG, edited.id(), edited.revision());
    assertThat(service.seriesDates(owner, copy.id())).hasSize(2);
  }

  @Test
  void applyTemplate_ClockChangeOnSecondDate_RollsBackEntireSeries() {
    var owner = actor(OWNER);
    var event =
        service.saveEvent(
            owner,
            new EventInput(null, ORG, "Early setup", "", "", "2031-02-10", "America/Chicago", "HIDDEN", false, null));
    var job = service.saveJob(owner, new JobInput(null, event.id(), "Setup", "", ""));
    service.saveShift(owner, new ShiftInput(null, job.id(), "2031-02-10T08:15:00Z", "2031-02-10T09:15:00Z", 1));
    service.addEventDates(owner, event.id(), event.revision(), List.of("2031-02-11"));
    var t = templates.save(owner, new TemplateInput(ORG, null, null, "Setup", "", event.id(), true));
    long before = events.count();
    assertThatThrownBy(() -> templates.apply(owner, ORG, t.id(), t.revision(), "2031-03-08", List.of(0, 1)))
        .hasMessageContaining("clock change");
    assertThat(events.count()).isEqualTo(before);
  }

  @Test
  void previousAnswers_SeriesQuestionChanged_DropsSuggestionsForEditedPrompt() {
    var owner = actor(OWNER);
    var shift = fixture(2, 9);
    var event = service.event(owner, eventForShift(shift));
    var job = event.jobs().getFirst();
    var saved =
        service.saveJob(
            owner,
            new JobInput(
                job.id(),
                event.id(),
                job.name(),
                "",
                "",
                job.revision(),
                List.of(new Question(null, "Can you drive?", QuestionKind.YES_NO, List.of()))));
    var id = saved.questions().getFirst().id();
    var registration =
        service.signup(actor(VOL), shift, VOL, UUID.randomUUID(), false, List.of(new AnswerInput(id, List.of("Yes"))));
    var next =
        service
            .addEventDates(
                owner, event.id(), event.revision(), List.of(LocalDate.parse(event.eventDate()).plusDays(7).toString()))
            .getFirst();
    service.saveEvent(
        owner,
        new EventInput(
            next.id(), ORG, next.title(), "", "", next.eventDate(), next.timezone(), "PRIVATE", true, next.revision()));
    var copied = next.jobs().getFirst();
    var nextShift = copied.shifts().getFirst().id();
    assertThat(service.previousAnswers(actor(VOL), nextShift)).isEqualTo(registration.answers());
    var edited =
        service.saveJob(
            owner,
            new JobInput(
                copied.id(),
                next.id(),
                copied.name(),
                "",
                "",
                copied.revision(),
                List.of(new Question(id, "Can you cook?", QuestionKind.YES_NO, List.of()))));
    assertThat(edited.questions().getFirst().id()).isNotEqualTo(id);
    assertThat(service.previousAnswers(actor(VOL), nextShift)).isEmpty();
    assertThatThrownBy(() ->
            service.signup(
                actor(VOL), nextShift, VOL, UUID.randomUUID(), false, List.of(new AnswerInput(id, List.of("Yes")))))
        .isInstanceOf(DomainException.class);
  }

  @Test
  void signup_OptionalQuestions_ValidatesAndReusesOnlyOwnUnchangedAnswers() {
    var owner = actor(OWNER);
    var shift = fixture(2, 9);
    var event = service.event(owner, eventForShift(shift));
    var job = event.jobs().getFirst();
    var saved =
        service.saveJob(
            owner,
            new JobInput(
                job.id(),
                event.id(),
                job.name(),
                "",
                "",
                job.revision(),
                List.of(new Question(null, "Trained?", QuestionKind.YES_NO, List.of()))));
    var q = saved.questions().getFirst().id();
    var second =
        service.saveShift(
            owner,
            new ShiftInput(null, job.id(), event.eventDate() + "T11:00:00Z", event.eventDate() + "T12:00:00Z", 3));
    var request = UUID.randomUUID();
    assertThatThrownBy(
            () -> service.signup(actor(VOL), shift, VOL, request, false, List.of(new AnswerInput(q, List.of("Maybe")))))
        .isInstanceOf(DomainException.class);
    var input = List.of(new AnswerInput(q, List.of("No")));
    var row = service.signup(actor(VOL), shift, VOL, request, false, input);
    assertThat(row.status()).isEqualTo("CONFIRMED");
    assertThat(service.signup(actor(VOL), shift, VOL, request, false, input).id()).isEqualTo(row.id());
    assertThatThrownBy(() -> service.signup(actor(VOL), shift, VOL, request, false, List.of()))
        .isInstanceOf(DomainException.class);
    assertThat(service.previousAnswers(actor(VOL), second.id())).isEqualTo(row.answers());
    assertThat(service.previousAnswers(actor(OTHER), second.id())).isEmpty();
    assertThat(service.signup(actor(OTHER), shift, OTHER, UUID.randomUUID(), false).answers()).isEmpty();
    var template = templates.save(owner, new TemplateInput(ORG, null, null, "Single", "", event.id(), false));
    var draft = templates.apply(owner, ORG, template.id(), template.revision(), "2034-01-01", List.of(0));
    var copy = service.event(owner, draft.getFirst()).jobs().getFirst();
    assertThat(copy.questions()).isEqualTo(saved.questions());
    assertThat(copy.shifts().getFirst().filled()).isZero();
  }

  @Test
  void addEventDates_MultipleBatchesAndEarlierStart_ChecksEntireYearAtomically() {
    var owner = actor(OWNER);
    var source =
        service.saveEvent(
            owner, new EventInput(null, ORG, "Season", "", "", "2031-09-01", "UTC", "PRIVATE", false, null));
    var copy = service.addEventDates(owner, source.id(), source.revision(), List.of("2032-08-31")).getFirst();
    assertThat(copy.published()).isFalse();
    assertThat(copy.firstPublishedAt()).isNull();
    for (String day : List.of("2031-08-31", "2032-09-01")) {
      assertThatThrownBy(() -> service.addEventDates(owner, copy.id(), copy.revision(), List.of("2032-03-01", day)))
          .isInstanceOf(DomainException.class)
          .hasMessageContaining("12 months");
      assertThat(service.seriesDates(owner, source.id())).hasSize(2);
    }
    assertThatThrownBy(() ->
            service.saveEvent(
                owner,
                new EventInput(
                    copy.id(), ORG, copy.title(), "", "", "2032-09-01", "UTC", "HIDDEN", false, copy.revision())))
        .isInstanceOf(DomainException.class)
        .hasMessageContaining("12 months");
  }

  @Test
  void saveEvent_OvernightWindow_ConstrainsShiftsAndPreservesPublication() {
    var owner = actor(OWNER);
    var event =
        service.saveEvent(
            owner,
            new EventInput(
                null,
                ORG,
                "Night",
                "",
                "",
                "2031-06-01",
                "UTC",
                "PRIVATE",
                false,
                null,
                null,
                null,
                false,
                "2031-06-01T19:00:00Z",
                "2031-06-02T19:00:00Z"));
    var job = service.saveJob(owner, new JobInput(null, event.id(), "Crew", "", ""));
    service.saveShift(owner, new ShiftInput(null, job.id(), "2031-06-02T01:00:00Z", "2031-06-02T03:00:00Z", 1));
    assertThatThrownBy(() ->
            service.saveShift(owner, new ShiftInput(null, job.id(), "2031-06-02T18:00:00Z", "2031-06-02T19:01:00Z", 1)))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() ->
            service.saveEvent(
                owner,
                new EventInput(
                    null,
                    ORG,
                    "Long",
                    "",
                    "",
                    "2031-06-01",
                    "UTC",
                    "PRIVATE",
                    false,
                    null,
                    null,
                    null,
                    false,
                    "2031-06-01T19:00:00Z",
                    "2031-06-02T19:00:01Z")))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() ->
            service.saveEvent(
                owner,
                new EventInput(
                    event.id(), ORG, "Night", "", "", event.eventDate(), "UTC", "HIDDEN", false, event.revision())))
        .isInstanceOf(DomainException.class);
    var published =
        service.saveEvent(
            owner,
            new EventInput(
                event.id(), ORG, "Night", "", "", event.eventDate(), "UTC", "PRIVATE", true, event.revision()));
    assertThat(published.firstPublishedAt()).isNotNull().isEqualTo(event.firstPublishedAt());
    assertThat(published.startsAt()).isEqualTo(event.startsAt());
    assertThat(db.queryForObject("SELECT count(*) FROM access_audit WHERE target_id = ?", Integer.class, event.id()))
        .isOne();
  }

  @Test
  void saveEvent_UnbookedDateChange_MovesLocalShiftsAndLocksAfterStart() {
    var owner = actor(OWNER);
    var event = service.event(owner, eventForShift(fixture(2, 9)));
    var next = LocalDate.parse(event.eventDate()).plusDays(2).toString();
    var moved =
        service.saveEvent(
            owner,
            new EventInput(event.id(), ORG, event.title(), "", "", next, "UTC", "PRIVATE", true, event.revision()));
    assertThat(moved.jobs().getFirst().shifts().getFirst().startsAt()).isEqualTo(next + "T09:00:00Z");
    db.update(
        "UPDATE event SET starts_at=now()-interval '1 hour', ends_at=now()+interval '1 hour' WHERE id=?", event.id());
    assertThatThrownBy(() ->
            service.saveEvent(
                owner,
                new EventInput(
                    event.id(),
                    ORG,
                    event.title(),
                    "",
                    "",
                    event.eventDate(),
                    "UTC",
                    "PRIVATE",
                    true,
                    moved.revision())))
        .isInstanceOf(DomainException.class)
        .hasMessageContaining("locked");
  }

  @Test
  void eventPeriod_OvernightAndUnscheduledEvents_UsesLastEndOrLocalMidnight() {
    var owner = actor(OWNER);
    for (String zone : List.of("America/Chicago", "Asia/Tokyo", "UTC")) {
      var event =
          service.saveEvent(
              owner,
              new EventInput(
                  null,
                  ORG,
                  zone,
                  "",
                  "",
                  "2030-01-01",
                  zone,
                  "PRIVATE",
                  false,
                  null,
                  null,
                  null,
                  false,
                  zone.equals("UTC") ? "2030-01-01T10:00:00Z" : null,
                  zone.equals("UTC") ? "2030-01-02T03:00:00Z" : null));
      if (zone.equals("UTC")) {
        var job = service.saveJob(owner, new JobInput(null, event.id(), "Usher", "", ""));
        service.saveShift(owner, new ShiftInput(null, job.id(), "2030-01-01T10:00:00Z", "2030-01-01T12:00:00Z", 1));
        service.saveShift(owner, new ShiftInput(null, job.id(), "2030-01-01T23:00:00Z", "2030-01-02T03:00:00Z", 1));
      }
    }
    var beforeEnd = Instant.parse("2030-01-02T02:30:00Z");
    assertThat(events.findAll(StaffingSpecifications.eventPeriod(false, beforeEnd)))
        .extracting(e -> e.getTimezone())
        .containsExactlyInAnyOrder("America/Chicago", "UTC");
    assertThat(events.findAll(StaffingSpecifications.eventPeriod(true, beforeEnd)))
        .extracting(e -> e.getTimezone())
        .containsExactly("Asia/Tokyo");
    var atEnd = Instant.parse("2030-01-02T03:00:00Z");
    assertThat(events.findAll(StaffingSpecifications.eventPeriod(false, atEnd)))
        .extracting(e -> e.getTimezone())
        .containsExactly("America/Chicago");
  }

  @Test
  void events_MixedDatesAndAccess_FiltersBeforeCountingAndPaging() throws Exception {
    UUID upcoming = eventForShift(fixture(2, 9)), hidden = eventForShift(fixture(2, 10));
    db.update("UPDATE event SET visibility='HIDDEN', signup_open=false WHERE id=?", hidden);
    db.update(
        "WITH series AS (INSERT INTO event_series(id,organization_id) SELECT gen_random_uuid(), ?"
            + " FROM generate_series(1,12) RETURNING id,organization_id) INSERT INTO"
            + " event(series_id,id,organization_id,title,event_date,timezone,visibility,starts_at,ends_at) SELECT"
            + " id,gen_random_uuid(),organization_id,'Older event', DATE '2020-01-01' -"
            + " row_number() over()::int, 'UTC','PRIVATE', '2020-01-01','2020-01-02' FROM series",
        ORG);
    db.update("INSERT INTO event_attendee(event_id,user_id) SELECT id, ? FROM event", VOL);
    var result =
        gql(
            login("volunteer"),
            """
            query($org:ID!) {
              upcoming:events(organizationId:$org, first:1, past:false){total items{id}}
              previous:events(organizationId:$org, first:1, offset:1, past:true){total items{eventDate}}
              all:events(organizationId:$org){total}
              invited:invitedEvents(first:1, past:false){total items{id}}
              invitedPast:invitedEvents(first:1, past:true){total}
            }
            """,
            Map.of("org", ORG));
    assertThat(result.has("errors")).isFalse();
    assertThat(result.at("/data/upcoming/total").asInt()).isOne();
    assertThat(result.at("/data/upcoming/items/0/id").asText()).isEqualTo(upcoming.toString());
    assertThat(result.at("/data/previous/total").asInt()).isEqualTo(12);
    assertThat(result.at("/data/previous/items/0/eventDate").asText()).isEqualTo("2019-12-30");
    assertThat(result.at("/data/all/total").asInt()).isEqualTo(13);
    assertThat(result.at("/data/invited/total").asInt()).isOne();
    assertThat(result.at("/data/invited/items/0/id").asText()).isEqualTo(upcoming.toString());
    assertThat(result.at("/data/invitedPast/total").asInt()).isEqualTo(12);
    assertThat(service.invitedEvents(new Actor(VOL, ORG2, true, false), 25, 0, false).total()).isZero();
  }

  @Test
  void myRegistrations_MixedBookings_PagesActiveChronologicallyAndKeepsHistorySeparate() throws Exception {
    var volunteer = actor(VOL);
    var early = service.signup(volunteer, fixture(2, 9), VOL, UUID.randomUUID(), false);
    var late = service.signup(volunteer, fixture(2, 11), VOL, UUID.randomUUID(), false);
    var cancelled = service.signup(volunteer, fixture(2, 10), VOL, UUID.randomUUID(), false);
    service.cancel(volunteer, cancelled.id(), false);
    var ended = service.signup(volunteer, fixture(2, 12), VOL, UUID.randomUUID(), false);
    db.update(
        "UPDATE registration SET booked_start=now()-interval '2 hours',"
            + " booked_end=now()-interval '1 hour' WHERE id=?",
        ended.id());
    var result =
        gql(
            login("volunteer"),
            """
            {
              next:myRegistrations(first:1,past:false){id}
              more:myRegistrations(offset:1,past:false){id}
              history:myRegistrations(past:true){id}
              all:myRegistrations{id}
            }
            """,
            Map.of());
    assertThat(result.has("errors")).isFalse();
    assertThat(result.at("/data/next/0/id").asText()).isEqualTo(early.id().toString());
    assertThat(result.at("/data/more").size()).isOne();
    assertThat(result.at("/data/more/0/id").asText()).isEqualTo(late.id().toString());
    assertThat(result.at("/data/history").size()).isEqualTo(2);
    assertThat(result.at("/data/history/0/id").asText()).isEqualTo(cancelled.id().toString());
    assertThat(result.at("/data/history/1/id").asText()).isEqualTo(ended.id().toString());
    assertThat(result.at("/data/all").size()).isEqualTo(4);
    assertThat(result.at("/data/all/0/id").asText()).isEqualTo(ended.id().toString());
    assertThat(service.myRegistrations(actor(OTHER), 25, 0, true)).isEmpty();
    assertThat(service.myRegistrations(new Actor(VOL, ORG2, true, false), 25, 0, false)).isEmpty();
  }

  @Test
  void signupGuidance_confirmedBookings_returnsOnlyCallerConflictsAndAllowsBackToBack() throws Exception {
    UUID booked = fixture(2, 10), overlapping = fixture(2, 10), adjacent = fixture(2, 11);
    Browser volunteer = login("volunteer"), other = login("other");
    var result = gql(volunteer, signup(booked, UUID.randomUUID()), Map.of());
    String registration = result.at("/data/signup/id").asText();
    assertThat(
            gql(volunteer, guidance(eventForShift(booked)), Map.of())
                .at("/data/signupGuidance/0/registrationId")
                .asText())
        .isEqualTo(registration);
    assertThat(
            gql(volunteer, guidance(eventForShift(overlapping)), Map.of())
                .at("/data/signupGuidance/0/conflict")
                .asBoolean())
        .isTrue();
    var ownOnly = gql(other, guidance(eventForShift(booked)), Map.of());
    assertThat(ownOnly.at("/data/signupGuidance/0/registrationId").isNull()).isTrue();
    assertThat(ownOnly.at("/data/signupGuidance/0/conflict").asBoolean()).isFalse();
    assertThat(
            gql(volunteer, guidance(eventForShift(adjacent)), Map.of())
                .at("/data/signupGuidance/0/conflict")
                .asBoolean())
        .isFalse();
    assertThat(gql(volunteer, signup(overlapping, UUID.randomUUID()), Map.of()).toString())
        .contains("OVERLAP", "You already have a shift at this time");
    gql(volunteer, "mutation {cancelRegistration(id:\"" + registration + "\"){id}}", Map.of());
    assertThat(
            gql(volunteer, guidance(eventForShift(overlapping)), Map.of())
                .at("/data/signupGuidance/0/conflict")
                .asBoolean())
        .isFalse();
    assertThat(
            gql(volunteer, guidance(eventForShift(booked)), Map.of())
                .at("/data/signupGuidance/0/registrationId")
                .isNull())
        .isTrue();
  }

  @Test
  void signupGuidance_unavailableEvent_enforcesVisibilityAndOrganizationScope() throws Exception {
    UUID event = eventForShift(fixture(2, 10));
    Browser volunteer = login("volunteer");
    db.update("UPDATE event SET visibility='HIDDEN' WHERE id=?", event);
    assertThat(gql(volunteer, guidance(event), Map.of()).toString()).contains("FORBIDDEN").doesNotContain("shiftId");
    assertThat(gql(volunteer, guidance(UUID.randomUUID()), Map.of()).toString()).contains("NOT_FOUND");
    assertThatThrownBy(() -> service.signupGuidance(new Actor(OWNER, ORG2, true, false), event))
        .isInstanceOf(DomainException.class);
    UUID series = UUID.randomUUID();
    db.update("INSERT INTO event_series(id,organization_id) VALUES (?,?)", series, ORG2);
    db.update("UPDATE event SET visibility='PRIVATE',organization_id=?,series_id=? WHERE id=?", ORG2, series, event);
    assertThat(gql(volunteer, guidance(event), Map.of()).toString()).contains("FORBIDDEN");
  }

  @Test
  void signup_competingGraphqlRequests_confirmsOnlyOneLastPlace() throws Exception {
    UUID shift = fixture(1, 10);
    Browser a = login("volunteer"), b = login("other");
    var results =
        race(
            () -> gql(a, signup(shift, UUID.randomUUID()), Map.of()),
            () -> gql(b, signup(shift, UUID.randomUUID()), Map.of()));
    assertSingleWinner(results, "signup", "FULL");
    assertThat(db.queryForObject("SELECT count(*) FROM registration WHERE status='CONFIRMED'", Integer.class))
        .isEqualTo(1);
  }

  @Test
  void signup_retriedRequest_returnsSameAssignmentAndDoesNotResurrectCancellation() throws Exception {
    UUID shift = fixture(2, 10), request = UUID.randomUUID();
    Browser browser = login("volunteer");
    var first = gql(browser, signup(shift, request), Map.of());
    var second = gql(browser, signup(shift, request), Map.of());
    assertThat(second).isEqualTo(first);
    String id = first.at("/data/signup/id").asText();
    var cancelled = gql(browser, "mutation {cancelRegistration(id:\"" + id + "\"){status}}", Map.of());
    assertThat(cancelled.toString()).contains("CANCELLED");
    assertThat(gql(browser, signup(shift, request), Map.of()).at("/data/signup/status").asText())
        .isEqualTo("CANCELLED");
  }

  @Test
  void signup_concurrentOverlappingEvents_preventsDoubleCommitment() throws Exception {
    UUID a = fixture(2, 10), b = fixture(2, 10);
    Browser one = login("volunteer"), two = login("volunteer");
    var results =
        race(
            () -> gql(one, signup(a, UUID.randomUUID()), Map.of()),
            () -> gql(two, signup(b, UUID.randomUUID()), Map.of()));
    assertSingleWinner(results, "signup", "OVERLAP");
  }

  @Test
  void access_crossOrganizationAndCoverage_doNotExposeRecords() throws Exception {
    UUID shift = fixture(2, 10);
    Browser volunteer = login("volunteer");
    UUID event =
        service.myRegistrations(actor(VOL), 10, 0).stream()
            .findFirst()
            .map(r -> r.event().id())
            .orElseGet(() ->
                db.queryForObject(
                    "SELECT event_id FROM job j JOIN shift s ON s.job_id=j.id WHERE s.id=?", UUID.class, shift));
    assertThat(
            gql(volunteer, "{coverage(eventId:\"" + event + "\"){participantName event{title}}}", Map.of()).toString())
        .contains("FORBIDDEN")
        .doesNotContain("Organizer Test");
    assertThat(
            gql(volunteer, "{events(organizationId:\"" + ORG2 + "\"){items{title jobs{shifts{capacity}}}}}", Map.of())
                .toString())
        .contains("FORBIDDEN");
    var result = gql(volunteer, "{viewer { id email }}", Map.of());
    assertThat(result.toString()).contains("errors");
  }

  @Test
  void edits_existingAssignmentsAndStaleRevision_rejectUnsafeChanges() {
    UUID shift = fixture(2, 10);
    service.signup(actor(VOL), shift, VOL, UUID.randomUUID(), false);
    UUID event =
        db.queryForObject("SELECT event_id FROM job j JOIN shift s ON s.job_id=j.id WHERE s.id=?", UUID.class, shift);
    var e = service.event(actor(OWNER), event);
    assertThatThrownBy(() ->
            service.saveEvent(
                actor(OWNER),
                new EventInput(e.id(), ORG, e.title(), "", "", e.eventDate(), "UTC", "PRIVATE", true, -1)))
        .isInstanceOf(DomainException.class)
        .hasMessageContaining("Reload");
    var job = e.jobs().getFirst();
    assertThatThrownBy(
            () -> service.saveJob(actor(OWNER), new JobInput(job.id(), event, "Renamed", "", "", job.revision())))
        .hasMessageContaining("Remove confirmed");
    assertThatThrownBy(
            () -> service.cancel(actor(OTHER), service.myRegistrations(actor(VOL), 10, 0).getFirst().id(), false))
        .isInstanceOf(DomainException.class);
  }

  @Test
  void saveShift_BookedEvent_AllowsAdditionsAndCapacityWithoutMovingBookings() {
    var owner = actor(OWNER);
    var shift = fixture(2, 10);
    var row = service.signup(actor(VOL), shift, VOL, UUID.randomUUID(), false);
    service.signup(actor(OTHER), shift, OTHER, UUID.randomUUID(), false);
    var event = row.event();
    var job = event.jobs().getFirst();
    var slot = row.shift();
    var date = event.eventDate();
    var extra = service.saveShift(owner, new ShiftInput(null, job.id(), date + "T13:00:00Z", date + "T14:00:00Z", 3));
    var another = service.saveJob(owner, new JobInput(null, event.id(), "Cleanup", "", ""));
    assertThat(another.name()).isEqualTo("Cleanup");
    assertThatThrownBy(() ->
            service.saveShift(
                owner, new ShiftInput(shift, job.id(), slot.startsAt(), slot.endsAt(), 1, slot.revision())))
        .hasMessageContaining("Capacity");
    var resized =
        service.saveShift(owner, new ShiftInput(shift, job.id(), slot.startsAt(), slot.endsAt(), 3, slot.revision()));
    assertThat(resized.remaining()).isOne();
    assertThatThrownBy(() -> service.deleteShift(owner, shift, resized.revision())).hasMessageContaining("confirmed");
    assertThatThrownBy(() ->
            service.deleteJob(
                owner,
                job.id(),
                job.revision(),
                List.of(new ShiftRevision(shift, resized.revision()), new ShiftRevision(extra.id(), extra.revision()))))
        .hasMessageContaining("confirmed");
    assertThat(service.deleteShift(owner, extra.id(), extra.revision())).isTrue();
    assertThat(service.myRegistrations(actor(VOL), 10, 0).getFirst().booked()).isEqualTo(row.booked());
    assertThat(service.signupGuidance(actor(VOL), event.id())).hasSize(1);
  }

  @Test
  void deleteJob_ChangedSchedule_RejectsStaleAndUnauthorizedRemovalAndKeepsHistory() {
    var owner = actor(OWNER);
    UUID shift = fixture(2, 10), request = UUID.randomUUID();
    var row = service.signup(actor(VOL), shift, VOL, request, false);
    var event = row.event();
    var job = event.jobs().getFirst();
    var expected = List.of(new ShiftRevision(shift, row.shift().revision()));
    service.cancel(actor(VOL), row.id(), false);
    assertThatThrownBy(() -> service.deleteJob(actor(VOL), job.id(), job.revision(), expected))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> service.deleteShift(new Actor(OWNER, ORG, true, false), shift, 0))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> service.deleteJob(owner, job.id(), job.revision(), List.of()))
        .hasMessageContaining("changed");
    assertThatThrownBy(() -> service.deleteShift(owner, shift, 99)).hasMessageContaining("changed");
    assertThat(service.deleteJob(owner, job.id(), job.revision(), expected)).isTrue();
    assertThat(service.event(owner, event.id()).jobs()).isEmpty();
    assertThatThrownBy(() -> service.signup(actor(VOL), shift, VOL, UUID.randomUUID(), false))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() ->
            service.saveShift(owner, new ShiftInput(null, job.id(), row.shift().startsAt(), row.shift().endsAt(), 2)))
        .isInstanceOf(DomainException.class);
    assertThat(service.signup(actor(VOL), shift, VOL, request, false).status()).isEqualTo("CANCELLED");
    var previous = service.myRegistrations(actor(VOL), 10, 0).getFirst();
    assertThat(previous.shift().id()).isEqualTo(shift);
    assertThat(previous.booked()).isEqualTo(row.booked());
    var copy =
        service.addEventDates(
            owner, event.id(), event.revision(), List.of(LocalDate.parse(event.eventDate()).plusDays(1).toString()));
    assertThat(copy.getFirst().jobs()).isEmpty();
  }

  @Test
  void transport_missingCsrfAndMalformedGraphql_rejectsSafely() throws Exception {
    Browser browser = login("volunteer");
    var response =
        browser
            .client()
            .send(
                HttpRequest.newBuilder(URI.create(url("/graphql")))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"query\":\"{viewer{id}}\"}"))
                    .build(),
                HttpResponse.BodyHandlers.ofString());
    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(gql(browser, "{ definitelyNotAField }", Map.of()).toString())
        .contains("errors")
        .doesNotContain("jdbc:", "password-hash");
    assertThat(gql(browser, "{events(organizationId:\"" + ORG + "\",first:1000){total}}", Map.of()).toString())
        .contains("INVALID_INPUT");
  }

  @Test
  void organizer_assignmentRemovalAndClosedSignup_enforceSameRules() throws Exception {
    UUID shift = fixture(1, 10);
    Browser organizer = login("organizer");
    var result =
        gql(
            organizer,
            "mutation{assignVolunteer(shiftId:\""
                + shift
                + "\",userId:\""
                + VOL
                + "\",requestId:\""
                + UUID.randomUUID()
                + "\"){id status}}",
            Map.of());
    String id = result.at("/data/assignVolunteer/id").asText();
    assertThat(result.toString()).doesNotContain("errors");
    assertThat(gql(organizer, "mutation{removeAssignment(id:\"" + id + "\"){status}}", Map.of()).toString())
        .contains("CANCELLED");
    db.update("UPDATE event SET signup_open=false");
    assertThat(gql(login("other"), signup(shift, UUID.randomUUID()), Map.of()).toString()).contains("CLOSED");
  }

  @Test
  void createPersonalToken_NeverDisabled_RejectsExplicitNullAndDefaultsToFinite() throws Exception {
    fixture(2, 10);
    var browser = login("volunteer");
    var result =
        gql(
            browser,
            """
            mutation { createPersonalToken(name:"Default") { details { expiresAt } } }
            """,
            Map.of());
    assertThat(result.at("/data/createPersonalToken/details/expiresAt").isString()).isTrue();
    var denied =
        gql(
            browser,
            """
            mutation { createPersonalToken(name:"Never", expiresInDays:null) { details { id } } }
            """,
            Map.of());
    assertThat(denied.toString()).contains("INVALID_INPUT");
  }

  @Test
  void agent_readOnlyTokenAndRevocation_limitPermissions() throws Exception {
    UUID shift = fixture(2, 10);
    Browser browser = login("volunteer");
    var grant =
        gql(
            browser,
            "mutation{createAgentToken(organizationId:\""
                + ORG
                + "\",name:\"Test agent\",writeEnabled:false){token details{id}}}",
            Map.of());
    String token = grant.at("/data/createAgentToken/token").asText(),
        id = grant.at("/data/createAgentToken/details/id").asText();
    assertThat(token).startsWith("rb_");
    var client = HttpClient.newHttpClient();
    var response =
        client.send(
            HttpRequest.newBuilder(URI.create(url("/graphql")))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .POST(
                    HttpRequest.BodyPublishers.ofString(
                        json.writeValueAsString(Map.of("query", signup(shift, UUID.randomUUID())))))
                .build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("FORBIDDEN");
    gql(browser, "mutation{revokeAgentToken(id:\"" + id + "\")}", Map.of());
    var revoked =
        client.send(
            HttpRequest.newBuilder(URI.create(url("/graphql")))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"query\":\"{viewer{id}}\"}"))
                .build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(revoked.statusCode()).isEqualTo(401);
    assertThat(db.queryForObject("SELECT token_hash FROM agent_token WHERE id=?", String.class, UUID.fromString(id)))
        .isNotEqualTo(token);
  }

  @Test
  void schema_statusOperation_satisfiesCheckedInContract() {
    ExecutionGraphQlServiceTester.create(execution)
        .document("{appInfo{name stage}}")
        .execute()
        .path("appInfo.stage")
        .entity(String.class)
        .isEqualTo("staffing-pilot");
  }

  @Test
  void signup_backToBackShiftsAndCapacityRelease_remainUsable() throws Exception {
    UUID first = fixture(1, 10), second = fixture(1, 11);
    Browser volunteer = login("volunteer"), other = login("other");
    var a = gql(volunteer, signup(first, UUID.randomUUID()), Map.of());
    assertThat(gql(volunteer, signup(second, UUID.randomUUID()), Map.of()).toString()).doesNotContain("errors");
    String id = a.at("/data/signup/id").asText();
    gql(volunteer, "mutation{cancelRegistration(id:\"" + id + "\"){status}}", Map.of());
    assertThat(gql(other, signup(first, UUID.randomUUID()), Map.of()).toString()).doesNotContain("errors");
  }

  @Test
  void requests_complexityBatchAndAnonymousAccess_areBounded() throws Exception {
    Browser browser = login("volunteer");
    String aliases =
        "{ "
            + IntStream.range(0, 1100).mapToObj(i -> "a" + i + ":appInfo{name}").collect(Collectors.joining(" "))
            + " }";
    assertThat(gql(browser, aliases, Map.of()).toString()).contains("errors");
    HttpClient anonymousClient = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
    String token =
        json.readTree(
                anonymousClient
                    .send(
                        HttpRequest.newBuilder(URI.create(url("/auth/csrf"))).GET().build(),
                        HttpResponse.BodyHandlers.ofString())
                    .body())
            .path("token")
            .asText();
    assertThat(gql(new Browser(anonymousClient, token), "{viewer{id displayName}}", Map.of()).toString())
        .contains("UNAUTHENTICATED")
        .doesNotContain("Synthetic organizer");
    var batch =
        browser
            .client()
            .send(
                HttpRequest.newBuilder(URI.create(url("/graphql")))
                    .header("Content-Type", "application/json")
                    .header("X-CSRF-TOKEN", browser.csrf())
                    .POST(HttpRequest.BodyPublishers.ofString("[{\"query\":\"{appInfo{name}}\"}]"))
                    .build(),
                HttpResponse.BodyHandlers.ofString());
    assertThat(batch.statusCode()).isEqualTo(400);
  }

  @Test
  void cancellation_delayedRetry_doesNotCancelLaterBooking() throws Exception {
    UUID shift = fixture(1, 10);
    Browser browser = login("volunteer");
    var first = gql(browser, signup(shift, UUID.randomUUID()), Map.of());
    String old = first.at("/data/signup/id").asText();
    String cancel = "mutation{cancelRegistration(id:\"" + old + "\"){status}}";
    gql(browser, cancel, Map.of());
    var next = gql(browser, signup(shift, UUID.randomUUID()), Map.of());
    String current = next.at("/data/signup/id").asText();
    assertThat(current).isNotEqualTo(old);
    gql(browser, cancel, Map.of());
    assertThat(db.queryForObject("SELECT status FROM registration WHERE id=?", String.class, UUID.fromString(current)))
        .isEqualTo("CONFIRMED");
  }

  @Test
  void saveEvent_ConfirmedShift_PreservesPlaceUntilReconfirmed() {
    UUID shift = fixture(2, 10);
    service.signup(actor(VOL), shift, VOL, UUID.randomUUID(), false);
    UUID id =
        db.queryForObject("SELECT event_id FROM job j JOIN shift s ON s.job_id=j.id WHERE s.id=?", UUID.class, shift);
    var e = service.event(actor(OWNER), id);
    var moved =
        service.saveEvent(
            actor(OWNER),
            new EventInput(
                e.id(),
                ORG,
                e.title(),
                e.description(),
                e.location(),
                LocalDate.parse(e.eventDate()).plusDays(1).toString(),
                e.timezone(),
                e.visibility(),
                e.signupOpen(),
                e.revision()));
    var booking = service.myRegistrations(actor(VOL), 10, 0).getFirst();
    assertThat(booking.status()).isEqualTo("AWAITING_RECONFIRMATION");
    assertThat(booking.booked().startsAt()).isEqualTo(moved.eventDate() + "T10:00:00Z");
    assertThat(moved.jobs().getFirst().shifts().getFirst().remaining()).isOne();
  }

  private Browser anonymous() throws Exception {
    HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
    String token =
        json.readTree(
                client
                    .send(
                        HttpRequest.newBuilder(URI.create(url("/auth/csrf"))).GET().build(),
                        HttpResponse.BodyHandlers.ofString())
                    .body())
            .get("token")
            .asText();
    return new Browser(client, token);
  }

  private UUID listed(String title, double latitude, double longitude, int days) {
    UUID event = eventForShift(fixture(2, 9));
    db.update(
        "UPDATE event SET title=?, visibility='PUBLIC', discoverable=true, latitude=?, longitude=?,"
            + " event_date=? WHERE id=?",
        title,
        latitude,
        longitude,
        LocalDate.now().plusDays(days),
        event);
    return event;
  }

  private PublicSearchInput search(Double latitude, Double longitude, Double radius) {
    return new PublicSearchInput(
        LocalDate.now().toString(), LocalDate.now().plusDays(90).toString(), latitude, longitude, radius);
  }

  @Test
  void publicEvents_AnonymousBrowsing_ExcludesPrivateHiddenUnlistedAndOutOfWindow() throws Exception {
    UUID privateEvent = eventForShift(fixture(2, 9));
    UUID hidden = eventForShift(fixture(2, 9));
    db.update("UPDATE event SET visibility='HIDDEN',signup_open=false WHERE id=?", hidden);
    UUID unlisted = eventForShift(fixture(2, 9));
    db.update("UPDATE event SET visibility='PUBLIC' WHERE id=?", unlisted);
    UUID first = listed("Public first", 33, -96, 1);
    listed("Public second", 34, -96, 2);
    UUID noCoordinates = listed("Public without coordinates", 33, -96, 3);
    db.update("UPDATE event SET latitude=null,longitude=null WHERE id=?", noCoordinates);
    listed("Outside requested dates", 33, -96, 91);
    var browser = anonymous();
    String query =
        "query($input:PublicSearchInput!,$offset:Int!){publicEvents(input:$input,first:1,offset:$offset){total"
            + " items{id title distanceKm}}}";
    Map<String, Object> input =
        Map.of("fromDate", LocalDate.now().toString(), "throughDate", LocalDate.now().plusDays(90).toString());
    var result = gql(browser, query, Map.of("input", input, "offset", 0));
    assertThat(result.has("errors")).isFalse();
    assertThat(result.at("/data/publicEvents/total").asInt()).isEqualTo(3);
    assertThat(result.at("/data/publicEvents/items/0/id").asText()).isEqualTo(first.toString());
    assertThat(result.at("/data/publicEvents/items/0/distanceKm").isNull()).isTrue();
    assertThat(gql(browser, query, Map.of("input", input, "offset", 2)).at("/data/publicEvents/items/0/id").asText())
        .isEqualTo(noCoordinates.toString());
    String detail = "query($id:ID!){publicEvent(id:$id){id title jobs{name shifts{capacity filled" + " remaining}}}}";
    assertThat(gql(browser, detail, Map.of("id", unlisted.toString())).has("errors")).isFalse();
    for (UUID id : List.of(privateEvent, hidden, UUID.randomUUID())) {
      var unavailable = gql(browser, detail, Map.of("id", id.toString()));
      assertThat(unavailable.at("/errors/0/extensions/code").asText()).isEqualTo("NOT_FOUND");
      assertThat(unavailable.at("/errors/0/message").asText()).isEqualTo("This event is unavailable.");
      assertThat(unavailable.get("data").isNull()).isTrue();
    }
    assertThat(gql(browser, "{viewer{id}}", Map.of()).has("errors")).isTrue();
  }

  @Test
  void publicEvents_DistanceFilterAndPaging_CountsOnlyMatchesAndOrdersNearestFirst() {
    UUID farther = listed("Farther earlier", 0, 1, 1);
    UUID closest = listed("Closest later", 0, 0, 3);
    listed("Outside radius", 0, 1.01, 2);
    UUID noCoordinates = listed("Unlocated", 0, 0, 1);
    db.update("UPDATE event SET latitude=null,longitude=null WHERE id=?", noCoordinates);
    var result = discovery.search(search(0d, 0d, 111.2), 1, 0);
    assertThat(result.total()).isEqualTo(2);
    assertThat(result.items()).extracting(e -> e.id()).containsExactly(closest);
    assertThat(result.items().getFirst().distanceKm()).isCloseTo(0, within(0.001));
    var next = discovery.search(search(0d, 0d, 111.2), 1, 1);
    assertThat(next.total()).isEqualTo(2);
    assertThat(next.items()).extracting(e -> e.id()).containsExactly(farther);
    assertThat(next.items().getFirst().distanceKm()).isCloseTo(111.195, within(0.01));
    assertThat(discovery.search(search(0d, 0d, 111.19), 12, 0).total()).isEqualTo(1);
  }

  @Test
  void publicEvents_DatelinePolesAndDateBoundaries_ReturnsGeographicMatches() {
    UUID across = listed("Across dateline", 0, -179.9, 0);
    UUID pole = listed("North pole", 90, 180, 90);
    listed("Day before", 0, 179.9, -1);
    listed("Day after", 0, 179.9, 91);
    assertThat(discovery.search(search(0d, 179.9, 23d), 12, 0).items()).extracting(e -> e.id()).containsExactly(across);
    assertThat(discovery.search(search(90d, 0d, 0.1), 12, 0).items()).extracting(e -> e.id()).containsExactly(pole);
  }

  @Test
  void publicEvents_InvalidLocationDatesOrPaging_RejectsUnboundedOrMalformedSearches() {
    for (PublicSearchInput input :
        List.of(
            search(91d, 0d, 1d),
            search(0d, 181d, 1d),
            search(0d, null, 1d),
            search(null, null, 1d),
            search(0d, 0d, null),
            search(0d, 0d, 501d),
            search(0d, 0d, 0d),
            search(Double.NaN, 0d, 1d),
            new PublicSearchInput("2026-01-02", "2026-01-01", null, null, null),
            new PublicSearchInput("2026-01-01", "2027-01-02", null, null, null))) {
      assertThatThrownBy(() -> discovery.search(input, 12, 0))
          .isInstanceOfAny(DomainException.class, IllegalArgumentException.class);
    }
    assertThatThrownBy(() -> discovery.search(search(null, null, null), 51, 0)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> discovery.search(search(null, null, null), 12, 10001)).isInstanceOf(DomainException.class);
  }

  @Test
  void saveEvent_DiscoveryPublication_RequiresPublicVisibilityAndValidCoordinatePair() {
    UUID id = eventForShift(fixture(2, 9));
    var e = service.event(actor(OWNER), id);
    assertThat(e.discoverable()).isFalse();
    assertThatThrownBy(() ->
            service.saveEvent(
                actor(OWNER),
                new EventInput(
                    id,
                    ORG,
                    e.title(),
                    e.description(),
                    e.location(),
                    e.eventDate(),
                    e.timezone(),
                    "PRIVATE",
                    true,
                    e.revision(),
                    33d,
                    -96d,
                    true)))
        .isInstanceOf(DomainException.class)
        .hasMessageContaining("Only public");
    assertThatThrownBy(() ->
            service.saveEvent(
                actor(OWNER),
                new EventInput(
                    id,
                    ORG,
                    e.title(),
                    e.description(),
                    e.location(),
                    e.eventDate(),
                    e.timezone(),
                    "PUBLIC",
                    true,
                    e.revision(),
                    33d,
                    null,
                    true)))
        .isInstanceOf(DomainException.class)
        .hasMessageContaining("both latitude");
    var updated =
        service.saveEvent(
            actor(OWNER),
            new EventInput(
                id,
                ORG,
                e.title(),
                e.description(),
                e.location(),
                e.eventDate(),
                e.timezone(),
                "PUBLIC",
                true,
                e.revision(),
                33d,
                -96d,
                true));
    assertThat(updated.discoverable()).isTrue();
    assertThat(updated.latitude()).isEqualTo(33d);
    assertThat(discovery.search(search(33d, -96d, 1d), 12, 0).total()).isEqualTo(1);
    service.saveEvent(
        actor(OWNER),
        new EventInput(
            id,
            ORG,
            e.title(),
            e.description(),
            e.location(),
            e.eventDate(),
            e.timezone(),
            "PRIVATE",
            true,
            updated.revision(),
            33d,
            -96d,
            false));
    assertThat(discovery.search(search(null, null, null), 12, 0).total()).isZero();
    assertThatThrownBy(() -> discovery.event(id))
        .isInstanceOf(DomainException.class)
        .hasMessage("This event is unavailable.");
  }

  @Test
  void publicEvent_Browsing_DoesNotAuthorizeAnonymousSignupOrParticipantQueries() throws Exception {
    UUID event = listed("Public listing", 33, -96, 10);
    UUID shift =
        db.queryForObject("SELECT s.id FROM shift s JOIN job j ON j.id=s.job_id WHERE j.event_id=?", UUID.class, event);
    var browser = anonymous();
    assertThat(gql(browser, signup(shift, UUID.randomUUID()), Map.of()).at("/errors/0/extensions/code").asText())
        .isEqualTo("UNAUTHENTICATED");
    assertThat(
            gql(browser, "{coverage(eventId:\"" + event + "\"){participantName}}", Map.of())
                .at("/errors/0/extensions/code")
                .asText())
        .isEqualTo("UNAUTHENTICATED");
    assertThat(gql(browser, "{publicEvent(id:\"" + event + "\"){participantName}}", Map.of()).has("errors")).isTrue();
  }

  @Autowired EntityManagerFactory entityManagerFactory;

  @Test
  void coverage_FiftyBookings_ReadsOneScheduleWithBoundedQueries() {
    UUID shift = fixture(60, 9), event = eventForShift(shift);
    db.update(
        "insert into shift(id,job_id,starts_at,ends_at,capacity) select"
            + " gen_random_uuid(),job_id,starts_at,ends_at,capacity from shift cross join"
            + " generate_series(1,19) where id=?",
        shift);
    for (int i = 0; i < 50; i++) {
      UUID user = UUID.randomUUID();
      db.update("insert into app_user(id,display_name) values (?,?)", user, "Synthetic " + i);
      db.update("insert into participant values (?,?)", user, user);
      db.update(
          "insert into"
              + " registration(id,participant_id,shift_id,status,booked_job,booked_start,booked_end,booked_zone)"
              + " select gen_random_uuid(),?,id,'CONFIRMED','Welcome team',starts_at,ends_at,'UTC'"
              + " from shift where id=?",
          user,
          shift);
    }
    var stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
    boolean enabled = stats.isStatisticsEnabled();
    stats.setStatisticsEnabled(true);
    try {
      for (int size : List.of(1, 10, 50)) {
        stats.clear();
        var rows = service.coverage(actor(OWNER), event, size, 0);
        assertThat(rows).hasSize(size).allSatisfy(row -> assertThat(row.shift().filled()).isEqualTo(50));
        System.out.printf("Coverage page %d: %d statements%n", size, stats.getPrepareStatementCount());
        assertThat(stats.getPrepareStatementCount()).isLessThanOrEqualTo(20);
      }
    } finally {
      stats.setStatisticsEnabled(enabled);
    }
  }

  @Test
  void saveShift_AfterCancellation_PreservesScheduleAndRejectsStaleEdits() {
    var owner = actor(OWNER);
    var volunteer = actor(VOL);
    UUID shift = fixture(2, 9), event = eventForShift(shift);
    var row = service.signup(volunteer, shift, VOL, UUID.randomUUID(), false);
    service.cancel(volunteer, row.id(), false);
    var job = row.event().jobs().getFirst();
    var changedJob = new JobInput(job.id(), event, "Updated team", "", "", job.revision());
    assertThat(service.saveJob(owner, changedJob).revision()).isOne();
    assertThatThrownBy(() -> service.saveJob(owner, changedJob)).hasMessageContaining("Job changed");
    String date = row.event().eventDate();
    var changed = new ShiftInput(shift, job.id(), date + "T17:00:00Z", date + "T18:00:00Z", 3, row.shift().revision());
    assertThat(service.saveShift(owner, changed).revision()).isOne();
    assertThatThrownBy(() -> service.saveShift(owner, changed)).hasMessageContaining("Shift changed");
    var next = service.signup(volunteer, shift, VOL, UUID.randomUUID(), false);
    assertThat(next.booked().jobName()).isEqualTo("Updated team");
    assertThat(next.booked().startsAt()).isEqualTo(date + "T17:00:00Z");
    var history = service.myRegistrations(volunteer, 10, 0);
    assertThat(history).hasSize(2);
    assertThat(history)
        .filteredOn(r -> r.id().equals(row.id()))
        .singleElement()
        .satisfies(old -> {
          assertThat(old.booked()).isEqualTo(row.booked());
          assertThat(old.booked().jobName()).isEqualTo("Welcome team");
        });
  }

  @Test
  void saveEvent_JavaOffsetZone_RejectsUnsupportedDisplayZone() {
    assertThatThrownBy(() ->
            service.saveEvent(
                actor(OWNER),
                new EventInput(
                    null, ORG, "Test", "", "", LocalDate.now().toString(), "UTC+05:30", "PRIVATE", false, null)))
        .hasMessageContaining("IANA");
  }

  @Autowired ShiftQueue queue;

  private UUID reviewedShift(boolean waiting) {
    UUID id = fixture(1, 12);
    var job = service.event(actor(OWNER), eventForShift(id)).jobs().getFirst();
    service.saveJob(
        actor(OWNER),
        new JobInput(job.id(), job.eventId(), job.name(), "", "", job.revision(), null, new QueueRules(true, waiting)));
    return id;
  }

  @Test
  void join_ApprovalRequired_ProtectsReviewAndAllowsReapplication() {
    UUID id = reviewedShift(false);
    var volunteer = actor(VOL);
    var owner = actor(OWNER);
    var request = UUID.randomUUID();
    assertThatThrownBy(() -> service.signup(volunteer, id, VOL, request, false)).isInstanceOf(DomainException.class);
    var application = queue.join(volunteer, id, request, List.of(), false, null);
    assertThat(queue.join(volunteer, id, request, List.of(), false, null)).isEqualTo(application);
    assertThatThrownBy(() -> queue.join(volunteer, id, UUID.randomUUID(), List.of(), false, null))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> queue.list(actor(OTHER), id, 0)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> queue.update(volunteer, application, Action.APPROVE, false, null))
        .isInstanceOf(DomainException.class);
    assertThat(service.signupGuidance(volunteer, eventForShift(id)).getFirst().queue().pending()).isOne();
    assertThatThrownBy(() -> service.deleteShift(owner, id, 0)).isInstanceOf(DomainException.class);
    queue.update(owner, application, Action.DECLINE, false, null);
    var next = queue.join(volunteer, id, UUID.randomUUID(), List.of(), false, null);
    assertThat(next).isNotEqualTo(application);
    queue.update(volunteer, next, Action.WITHDRAW, false, null);
    var last = queue.join(volunteer, id, UUID.randomUUID(), List.of(), false, null);
    var other = queue.join(actor(OTHER), id, UUID.randomUUID(), List.of(), false, null);
    queue.update(owner, last, Action.APPROVE, false, null);
    assertThatThrownBy(() -> queue.update(owner, other, Action.APPROVE, false, null))
        .isInstanceOf(DomainException.class);
    assertThat(queue.list(actor(OTHER), null, 0).getFirst().status()).isEqualTo(QueueStatus.PENDING);
    assertThat(service.signupGuidance(volunteer, eventForShift(id)).getFirst().registrationId()).isNotNull();
  }

  @Test
  void promote_FullShift_PreservesOrderAndRequiresAgreement() {
    var owner = actor(OWNER);
    UUID id = reviewedShift(true);
    var booking = service.signup(owner, id, OWNER, UUID.randomUUID(), true);
    var first = queue.join(actor(VOL), id, UUID.randomUUID(), List.of(), false, null);
    var second = queue.join(actor(OTHER), id, UUID.randomUUID(), List.of(), false, null);
    queue.update(owner, second, Action.APPROVE, false, null);
    queue.update(owner, first, Action.APPROVE, false, null);
    assertThat(queue.list(actor(OTHER), null, 0).getFirst().position()).isEqualTo(2);
    assertThatThrownBy(() -> queue.update(actor(VOL), first, Action.OPT_IN, false, null))
        .isInstanceOf(DomainException.class);
    service.cancel(owner, booking.id(), false);
    assertThatThrownBy(() -> service.signup(owner, id, VOL, UUID.randomUUID(), true))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> queue.update(owner, first, Action.PROMOTE, false, null))
        .isInstanceOf(DomainException.class);
    queue.update(owner, second, Action.PROMOTE, true, null);
    assertThat(queue.list(actor(VOL), null, 0).getFirst().position()).isOne();
    assertThat(queue.list(actor(OTHER), null, 0)).isEmpty();
  }

  @Test
  void approve_OverlappingBooking_KeepsApplicationPending() {
    var id = reviewedShift(false);
    var owner = actor(OWNER);
    var volunteer = actor(VOL);
    var other = fixture(1, 12);
    service.signup(volunteer, other, VOL, UUID.randomUUID(), false);
    var application = queue.join(volunteer, id, UUID.randomUUID(), List.of(), false, null);
    assertThat(queue.list(owner, id, 0).getFirst().conflict()).isTrue();
    assertThatThrownBy(() -> queue.update(owner, application, Action.APPROVE, false, null))
        .isInstanceOf(DomainException.class);
    assertThat(queue.list(owner, id, 0).getFirst().status()).isEqualTo(QueueStatus.PENDING);
  }

  @Test
  void cancel_ReviewedShift_RechecksImpactAndClosesQueueWithoutTouchingSupplies() {
    var owner = actor(OWNER);
    var shift = reviewedShift(true);
    var event = service.event(owner, eventForShift(shift));
    var item = supplies.save(owner, new SupplyInput(event.id(), null, null, "Table", "", true, 4));
    supplies.commit(actor(VOL), List.of(new SupplySelection(item, 0, 0, event.eventDate())), 2);
    var selection = new Cancellations.Selection(List.of(event.id()), shift);
    assertThatThrownBy(() -> cancellations.preview(actor(VOL), selection)).isInstanceOf(DomainException.class);
    var before = cancellations.preview(owner, selection);
    service.signup(owner, shift, OWNER, UUID.randomUUID(), true);
    var first = queue.join(actor(VOL), shift, UUID.randomUUID(), List.of(), false, null);
    queue.update(owner, first, Action.APPROVE, false, null);
    queue.join(actor(OTHER), shift, UUID.randomUUID(), List.of(), false, null);
    assertThatThrownBy(() -> cancellations.cancel(owner, selection, before.version(), null))
        .isInstanceOf(DomainException.class);
    var impact = cancellations.preview(owner, selection);
    assertThat(impact.registrations()).isOne();
    assertThat(impact.waiting()).isOne();
    assertThat(impact.pending()).isOne();
    assertThat(impact.supplies()).isZero();
    cancellations.cancel(owner, selection, impact.version(), "Rain");
    assertThat(notices.read(actor(VOL), 0).notices().getFirst().reason()).isEqualTo("Rain");
    assertThat(
            db.queryForObject(
                "select count(*) from shift_request where shift_id=? and status='CANCELLED'", Integer.class, shift))
        .isEqualTo(2);
    assertThatThrownBy(() -> service.signup(owner, shift, OWNER, UUID.randomUUID(), true))
        .isInstanceOf(DomainException.class);
    var whole = new Cancellations.Selection(List.of(event.id()), null);
    var remaining = cancellations.preview(owner, whole);
    assertThat(remaining.supplies()).isOne();
    assertThat(remaining.shifts()).isZero();
    assertThat(remaining.emails()).isZero();
    cancellations.cancel(owner, whole, remaining.version(), null);
    assertThat(service.event(owner, event.id()).cancelled()).isTrue();
    assertThat(db.queryForObject("select count(*) from supply_commitment where cancelled", Integer.class)).isOne();
  }

  @Test
  void cancel_SelectedSeriesDates_LeavesOtherDatesAndRejectsUnrelatedEvents() {
    var owner = actor(OWNER);
    var source = service.event(owner, eventForShift(fixture(1, 9)));
    var date = LocalDate.parse(source.eventDate());
    var copies =
        service.addEventDates(
            owner,
            source.id(),
            source.revision(),
            List.of(date.plusDays(1).toString(), date.plusDays(2).toString(), date.plusDays(3).toString()));
    var draft = copies.getLast();
    assertThat(service.deleteDraft(owner, draft.id(), draft.revision())).isTrue();
    for (var copy : copies.subList(0, 2)) {
      service.saveEvent(
          owner,
          new EventInput(
              copy.id(), ORG, copy.title(), "", "", copy.eventDate(), "UTC", "PRIVATE", true, copy.revision()));
    }
    assertThat(cancellations.dates(owner, source.id())).hasSize(3);
    var other = eventForShift(fixture(1, 13));
    assertThatThrownBy(
            () -> cancellations.preview(owner, new Cancellations.Selection(List.of(source.id(), other), null)))
        .isInstanceOf(DomainException.class);
    var selection = new Cancellations.Selection(List.of(source.id(), copies.get(1).id()), null);
    var impact = cancellations.preview(owner, selection);
    cancellations.cancel(owner, selection, impact.version(), null);
    assertThat(cancellations.dates(owner, source.id()))
        .extracting(Cancellations.DateOption::id)
        .containsExactly(copies.getFirst().id());
    assertThatThrownBy(() -> cancellations.cancel(owner, selection, impact.version(), null))
        .isInstanceOf(DomainException.class);
  }

  @Test
  void saveShift_ConflictingMove_HoldsCapacityAndChecksConsentAndCurrentSchedule() {
    var owner = actor(OWNER);
    var volunteer = actor(VOL);
    var shift = fixture(1, 10);
    var row = service.signup(volunteer, shift, VOL, UUID.randomUUID(), false);
    var other = service.signup(volunteer, fixture(1, 9), VOL, UUID.randomUUID(), false);
    var event = row.event();
    var date = event.eventDate();
    var job = row.shift().jobId();
    var moved =
        service.saveShift(
            owner, new ShiftInput(shift, job, date + "T09:00:00Z", row.shift().endsAt(), 1, row.shift().revision()));
    assertThat(moved.remaining()).isZero();
    assertThatThrownBy(() -> service.signup(actor(OTHER), shift, OTHER, UUID.randomUUID(), false))
        .isInstanceOf(DomainException.class);
    assertThat(service.signupGuidance(volunteer, event.id()).getFirst().awaiting()).isTrue();
    assertThat(calendars.download(volunteer, null)).doesNotContain(row.id().toString()).contains(other.id().toString());
    var pending = responses.pending(volunteer, null).getFirst();
    assertThat(pending.conflict()).isTrue();
    assertThat(notices.read(volunteer, 0).notices().getFirst().details())
        .contains("conflicts")
        .doesNotContain(other.id().toString());
    assertThatThrownBy(() -> responses.respond(volunteer, event.id(), List.of(pending.id()), true, false))
        .hasMessageContaining("conflicts");
    assertThatThrownBy(() -> responses.respond(owner, event.id(), List.of(pending.id()), true, true))
        .hasMessageContaining("conflicts");
    service.cancel(volunteer, other.id(), false);
    var next =
        service.saveShift(
            owner, new ShiftInput(shift, job, date + "T09:30:00Z", row.shift().endsAt(), 1, moved.revision()));
    assertThatThrownBy(() -> responses.respond(volunteer, event.id(), List.of(pending.id()), true, false))
        .isInstanceOf(DomainException.class);
    var latest = responses.pending(owner, event.id()).getFirst();
    assertThat(latest.conflict()).isFalse();
    assertThatThrownBy(() -> responses.pending(actor(OTHER), event.id())).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> responses.respond(actor(OTHER), event.id(), List.of(latest.id()), true, true))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> responses.respond(owner, event.id(), List.of(latest.id()), true, false))
        .hasMessageContaining("agreement");
    responses.respond(owner, event.id(), List.of(latest.id()), true, true);
    assertThat(responses.pending(volunteer, null)).isEmpty();
    assertThat(calendars.download(volunteer, row.id())).contains(row.id().toString());
    assertThat(service.myRegistrations(volunteer, 10, 0, false).getFirst().booked().startsAt())
        .isEqualTo(next.startsAt());
  }

  @Test
  void saveEvent_ChangedBoundsAndLocation_OnlyRequestsSuppliesAndAllowsManualRemoval() {
    var owner = actor(OWNER);
    var shift = fixture(1, 10);
    var volunteer = actor(VOL);
    var event = service.signup(volunteer, shift, VOL, UUID.randomUUID(), false).event();
    var item = supplies.save(owner, new SupplyInput(event.id(), null, null, "Chair", "", true, 5));
    supplies.commit(volunteer, List.of(new SupplySelection(item, 0, 0, event.eventDate())), 3);
    var updated =
        service.saveEvent(
            owner,
            new EventInput(
                event.id(),
                ORG,
                event.title(),
                "",
                "Library",
                event.eventDate(),
                "UTC",
                "PRIVATE",
                true,
                event.revision()));
    assertThat(responses.pending(volunteer, null)).isEmpty();
    assertThat(notices.read(volunteer, 0).notices()).hasSize(1);
    assertThat(notices.read(volunteer, 0).notices().getFirst().details())
        .contains("Library")
        .doesNotContain("reconfirm");
    service.saveEvent(
        owner,
        new EventInput(
            event.id(),
            ORG,
            event.title(),
            "",
            "Library",
            event.eventDate(),
            "UTC",
            "PRIVATE",
            true,
            updated.revision(),
            null,
            null,
            false,
            event.eventDate() + "T08:00:00Z",
            event.endsAt()));
    assertThat(service.myRegistrations(volunteer, 10, 0).getFirst().status()).isEqualTo("CONFIRMED");
    assertThat(responses.pending(volunteer, null)).hasSize(1);
    assertThat(supplies.list(owner, event.id()).getFirst().remaining()).isEqualTo(2);
    responses.respond(owner, event.id(), List.of(responses.pending(volunteer, null).getFirst().id()), false, false);
    assertThat(supplies.list(owner, event.id()).getFirst().remaining()).isEqualTo(5);
  }

  @Test
  void saveEvent_DateChange_ClosesRequestsAndKeepsOnlyOutstandingReservations() {
    var owner = actor(OWNER);
    var shift = reviewedShift(true);
    var event = service.signup(owner, shift, OWNER, UUID.randomUUID(), true).event();
    var first = queue.join(actor(VOL), shift, UUID.randomUUID(), List.of(), false, null);
    queue.update(owner, first, Action.APPROVE, false, null);
    queue.join(actor(OTHER), shift, UUID.randomUUID(), List.of(), false, null);
    var item = supplies.save(owner, new SupplyInput(event.id(), null, null, "Water", "", false, 3));
    supplies.commit(owner, List.of(new SupplySelection(item, 0, 0, event.eventDate())), 2);
    var date = LocalDate.parse(event.eventDate()).plusDays(1);
    var moved =
        service.saveEvent(
            owner,
            new EventInput(
                event.id(),
                ORG,
                event.title(),
                "",
                event.location(),
                date.toString(),
                "UTC",
                "PRIVATE",
                true,
                event.revision()));
    assertThat(queue.list(actor(VOL), null, 0)).isEmpty();
    assertThat(queue.list(actor(OTHER), null, 0)).isEmpty();
    assertThat(notices.read(owner, 0).notices()).hasSize(1);
    var pending = responses.pending(owner, null);
    assertThat(pending).hasSize(2);
    responses.respond(owner, event.id(), pending.stream().map(Pending::id).toList(), true, false);
    assertThat(responses.pending(owner, null)).isEmpty();
    var second =
        service.saveEvent(
            owner,
            new EventInput(
                event.id(),
                ORG,
                event.title(),
                "",
                event.location(),
                date.plusDays(1).toString(),
                "UTC",
                "PRIVATE",
                true,
                moved.revision()));
    var requests = responses.pending(owner, null);
    assertThat(requests).hasSize(2);
    responses.respond(
        owner,
        event.id(),
        List.of(requests.stream().filter(r -> r.commitment().equals("Welcome team")).findFirst().orElseThrow().id()),
        false,
        false);
    service.saveEvent(
        owner,
        new EventInput(
            event.id(),
            ORG,
            event.title(),
            "",
            event.location(),
            date.plusDays(2).toString(),
            "UTC",
            "PRIVATE",
            true,
            second.revision()));
    assertThat(responses.pending(owner, null)).extracting(Pending::commitment).containsExactly("2 × Water");
  }

  @Test
  void adjustStaffing_WaitlistedReplacement_RequiresAgreementAndPreservesQueue() {
    var owner = actor(OWNER);
    var shift = reviewedShift(true);
    var booking = service.signup(owner, shift, OWNER, UUID.randomUUID(), true);
    var first = queue.join(actor(VOL), shift, UUID.randomUUID(), List.of(), false, null);
    var second = queue.join(actor(OTHER), shift, UUID.randomUUID(), List.of(), false, null);
    queue.update(owner, first, Action.APPROVE, false, null);
    queue.update(owner, second, Action.APPROVE, false, null);
    var target = new Target(booking.event().id(), shift, null);
    assertThatThrownBy(() -> adjustments.roster(actor(VOL), target)).isInstanceOf(DomainException.class);
    var version = adjustments.roster(owner, target).version();
    var changes = List.of(new Change(booking.id(), 0, null, OTHER));
    assertThatThrownBy(() -> adjustments.apply(owner, new Plan(target, version, 1, changes, false)))
        .isInstanceOfSatisfying(
            DomainException.class, error -> assertThat(error.errorCode()).isEqualTo(DomainErrorCode.INVALID_INPUT));
    assertThat(adjustments.roster(owner, target).version()).isEqualTo(version);
    assertThat(queue.list(actor(OTHER), null, 0).getFirst().position()).isEqualTo(2);
    var plan = new Plan(target, version, 1, changes, true);
    assertThatThrownBy(() -> adjustments.apply(actor(VOL), plan)).isInstanceOf(DomainException.class);
    adjustments.apply(owner, plan);
    assertThatThrownBy(() -> adjustments.apply(owner, plan)).hasMessageContaining("changed");
    assertThat(queue.list(actor(VOL), null, 0).getFirst().position()).isOne();
    assertThat(queue.list(actor(OTHER), null, 0)).isEmpty();
    assertThat(service.signupGuidance(actor(OTHER), target.eventId()).getFirst().registrationId()).isNotNull();
    assertThat(notices.read(owner, 0).notices()).hasSize(1);
    assertThat(notices.read(actor(OTHER), 0).notices()).hasSize(1);
    assertThat(notices.read(actor(VOL), 0).notices()).isEmpty();
    assertThat(
            db.queryForObject(
                "SELECT actor_id FROM staffing_adjustment WHERE original_id=? AND replacement_id IS NOT NULL",
                UUID.class,
                booking.id()))
        .isEqualTo(OWNER);
  }

  @Test
  void adjustStaffing_ConflictingTransfer_RollsBackBeforeMovingToOverlappingDestination() {
    var owner = actor(OWNER);
    var shift = fixture(1, 9);
    var booking = service.signup(actor(VOL), shift, VOL, UUID.randomUUID(), false);
    var other = fixture(1, 9);
    service.signup(actor(OTHER), other, OTHER, UUID.randomUUID(), false);
    var event = booking.event();
    var destination =
        service.saveShift(
            owner,
            new ShiftInput(
                null, booking.shift().jobId(), event.eventDate() + "T09:30:00Z", event.eventDate() + "T10:30:00Z", 1));
    var target = new Target(event.id(), shift, null);
    var version = adjustments.roster(owner, target).version();
    for (var change : List.of(new Change(booking.id(), 0, null, OTHER), new Change(booking.id(), 0, other, null))) {
      assertThatThrownBy(() -> adjustments.apply(owner, new Plan(target, version, 1, List.of(change), true)))
          .isInstanceOf(DomainException.class);
      assertThat(adjustments.roster(owner, target).places().getFirst().id()).isEqualTo(booking.id());
      assertThat(notices.read(actor(VOL), 0).notices()).isEmpty();
    }
    adjustments.apply(
        owner, new Plan(target, version, 1, List.of(new Change(booking.id(), 0, destination.id(), null)), true));
    assertThat(adjustments.roster(owner, target).places()).isEmpty();
    assertThat(adjustments.roster(owner, new Target(event.id(), destination.id(), null)).places()).hasSize(1);
    assertThat(notices.read(actor(VOL), 0).notices())
        .singleElement()
        .satisfies(n -> assertThat(n.details()).contains("Released from", "Confirmed for"));
  }

  @Test
  void adjustStaffing_ProvisionalPlaces_ReleasesOnlySelectedAndRejectsInvalidTotals() {
    var owner = actor(OWNER);
    var shift = fixture(3, 9);
    var booking = service.signup(actor(VOL), shift, VOL, UUID.randomUUID(), false);
    var kept = service.signup(actor(OTHER), shift, OTHER, UUID.randomUUID(), false);
    var event = booking.event();
    service.saveShift(
        owner,
        new ShiftInput(
            shift,
            booking.shift().jobId(),
            event.eventDate() + "T09:15:00Z",
            booking.shift().endsAt(),
            3,
            booking.shift().revision()));
    var target = new Target(event.id(), shift, null);
    var version = adjustments.roster(owner, target).version();
    var release = new Change(booking.id(), 0, null, null);
    for (var invalid :
        List.of(
            new Plan(target, version, 0, List.of(release), false),
            new Plan(target, version, 2, List.of(release), false),
            new Plan(target, version, 1, List.of(release, release), false))) {
      assertThatThrownBy(() -> adjustments.apply(owner, invalid)).isInstanceOf(DomainException.class);
    }
    adjustments.apply(owner, new Plan(target, version, 1, List.of(release), false));
    var roster = adjustments.roster(owner, target);
    assertThat(roster.capacity()).isOne();
    assertThat(roster.places())
        .singleElement()
        .satisfies(p -> {
          assertThat(p.awaiting()).isTrue();
          assertThat(p.id()).isEqualTo(kept.id());
        });
    assertThat(responses.pending(actor(VOL), null)).isEmpty();
  }

  @Test
  void adjustStaffing_SupplyReductions_ChecksStaleAmountsAndPreservesHistory() {
    var owner = actor(OWNER);
    var event = service.event(owner, eventForShift(fixture(1, 9)));
    var item = supplies.save(owner, new SupplyInput(event.id(), null, null, "Chairs", "", true, 8));
    var dates = List.of(new SupplySelection(item, 0, 0, event.eventDate()));
    supplies.commit(actor(VOL), dates, 4);
    supplies.commit(actor(OTHER), dates, 2);
    var target = new Target(event.id(), null, item);
    var roster = adjustments.roster(owner, target);
    var changes = roster.places().stream().map(p -> new Change(p.id(), p.quantity() == 4 ? 3 : 0, null, null)).toList();
    supplies.commit(actor(OTHER), List.of(new SupplySelection(item, 0, 2, event.eventDate())), 1);
    assertThatThrownBy(() -> adjustments.apply(owner, new Plan(target, roster.version(), 3, changes, false)))
        .hasMessageContaining("changed");
    adjustments.apply(owner, new Plan(target, adjustments.roster(owner, target).version(), 3, changes, false));
    var result = adjustments.roster(owner, target);
    assertThat(result.capacity()).isEqualTo(3);
    assertThat(result.places()).extracting(StaffingAdjustments.Place::quantity).containsExactly(3);
    assertThat(
            db.queryForObject(
                "SELECT sum(previous_quantity) FROM staffing_adjustment WHERE supply_id=?", Integer.class, item))
        .isEqualTo(5);
    assertThat(notices.read(actor(OTHER), 0).notices().getFirst().details()).contains("1 to 0");
  }

  @Test
  void adjustStaffing_ConcurrentReplacements_CommitsOnlyOneTransfer() throws Exception {
    var owner = actor(OWNER);
    var shift = fixture(1, 9);
    var booking = service.signup(owner, shift, OWNER, UUID.randomUUID(), true);
    var target = new Target(booking.event().id(), shift, null);
    var version = adjustments.roster(owner, target).version();
    var first = new Plan(target, version, 1, List.of(new Change(booking.id(), 0, null, VOL)), true);
    var second = new Plan(target, version, 1, List.of(new Change(booking.id(), 0, null, OTHER)), true);
    var results =
        race(
            () -> ConcurrentRequests.attempt("CONFLICT", () -> adjustments.apply(owner, first)),
            () -> ConcurrentRequests.attempt("CONFLICT", () -> adjustments.apply(owner, second)));
    assertThat(results).containsExactlyInAnyOrder(true, false);
    assertThat(adjustments.roster(owner, target).places()).hasSize(1);
    assertThat(db.queryForObject("SELECT count(*) FROM staffing_adjustment", Integer.class)).isOne();
    assertThat(db.queryForObject("SELECT count(*) FROM cancellation_notice", Integer.class)).isEqualTo(2);
  }

  @Test
  void eventPrint_ActiveAndCancelledReservations_RestrictsAccessAndOmitsClosedRows() {
    var owner = actor(OWNER);
    var shift = reviewedShift(true);
    var event = service.event(owner, eventForShift(shift));
    var target = event.id();
    var booking = service.signup(owner, shift, OWNER, UUID.randomUUID(), true);
    var request = queue.join(actor(VOL), shift, UUID.randomUUID(), List.of(), false, null);
    queue.update(owner, request, Action.APPROVE, false, null);
    queue.join(actor(OTHER), shift, UUID.randomUUID(), List.of(), false, null);
    var chairs = supplies.save(owner, new SupplyInput(target, null, null, "Chairs", "", true, 6));
    supplies.commit(actor(VOL), List.of(new SupplySelection(chairs, 0, 0, event.eventDate())), 4);
    assertThatThrownBy(() -> print.snapshot(actor(VOL), target)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> print.snapshot(new Actor(OWNER, ORG2, true, false), target))
        .isInstanceOf(DomainException.class);
    var snapshot = print.snapshot(owner, target);
    assertThat(snapshot.shifts().getFirst().volunteers())
        .extracting(EventPrint.Person::name)
        .containsExactly("Organizer Test");
    assertThat(snapshot.supplies().getFirst().contributions().getFirst().quantity()).isEqualTo(4);
    assertThat(snapshot.supplies().getFirst().durable()).isTrue();
    service.cancel(owner, booking.id(), false);
    assertThat(print.snapshot(owner, target).shifts().getFirst().volunteers()).isEmpty();
    var selection = new Cancellations.Selection(List.of(target), shift);
    cancellations.cancel(owner, selection, cancellations.preview(owner, selection).version(), null);
    assertThat(print.snapshot(owner, target).shifts()).isEmpty();
    var whole = new Cancellations.Selection(List.of(target), null);
    cancellations.cancel(owner, whole, cancellations.preview(owner, whole).version(), null);
    assertThatThrownBy(() -> print.snapshot(owner, target)).isInstanceOf(DomainException.class);
  }

  @Test
  void eventPrint_OverFiftyReservations_IncludesAllProvisionalPlaces() {
    var owner = actor(OWNER);
    var shift = fixture(60, 9);
    var event = service.event(owner, eventForShift(shift));
    var job = event.jobs().getFirst();
    for (int i = 0; i < 51; i++) {
      UUID user = UUID.randomUUID();
      db.update("insert into app_user(id,display_name) values (?,?)", user, "Roster " + i);
      db.update("insert into participant values (?,?)", user, user);
      db.update(
          "insert into registration(id,participant_id,shift_id,status,booked_job,booked_start,booked_end,booked_zone)"
              + " select gen_random_uuid(),?,id,'CONFIRMED','Welcome team',starts_at,ends_at,'UTC'"
              + " from shift where id=?",
          user,
          shift);
    }
    service.saveShift(
        owner,
        new ShiftInput(
            shift,
            job.id(),
            event.eventDate() + "T09:15:00Z",
            event.eventDate() + "T10:00:00Z",
            60,
            job.shifts().getFirst().revision()));
    var snapshot = print.snapshot(owner, event.id());
    assertThat(snapshot.shifts().getFirst().volunteers()).hasSize(51).allMatch(EventPrint.Person::awaiting);
    assertThat(snapshot.supplies()).isEmpty();
  }

  private static final String SUBSCRIBE =
      "mutation($url:String!, $key:String){subscribePush(endpoint:$url,returnKey:$key)}";
  private static final String ENDPOINT = "https://fcm.googleapis.com/fcm/send/example";

  private void subscribe(Browser browser, String url) throws Exception {
    assertThat(gql(browser, SUBSCRIBE, Map.of("url", url)).at("/data/subscribePush").asBoolean()).isTrue();
  }

  private PushDeliveryWorker worker(WebPush sender) {
    return new PushDeliveryWorker(
        pushDevices, pushDeliveries, repositories, access, sender, transactions, new SimpleMeterRegistry());
  }

  @Test
  void subscribePush_MultipleBrowsers_IsolatesDevicesAndCascadesLogout() throws Exception {
    var first = login("volunteer");
    var second = login("volunteer");
    subscribe(first, ENDPOINT);
    subscribe(second, ENDPOINT + "2");
    assertThat(
            gql(first, "query($url:String!){pushSettings(endpoint:$url){subscribed devices}}", Map.of("url", ENDPOINT))
                .at("/data/pushSettings/subscribed")
                .asBoolean())
        .isTrue();
    assertThat(gql(login("other"), SUBSCRIBE, Map.of("url", ENDPOINT)).has("errors")).isTrue();
    var shift = fixture(2, 9);
    UUID request = UUID.randomUUID();
    service.signup(actor(OWNER), shift, VOL, request, true);
    service.signup(actor(OWNER), shift, VOL, request, true);
    assertThat(pushDeliveries.count()).isEqualTo(2);
    assertThat(
            first
                .client()
                .send(
                    HttpRequest.newBuilder(URI.create(url("/auth/logout")))
                        .header("X-CSRF-TOKEN", first.csrf())
                        .POST(HttpRequest.BodyPublishers.noBody())
                        .build(),
                    HttpResponse.BodyHandlers.discarding())
                .statusCode())
        .isEqualTo(204);
    assertThat(pushDevices.count()).isOne();
    assertThat(pushDeliveries.count()).isOne();
    gql(second, "mutation {unsubscribePush(all:true)}", Map.of());
    assertThat(pushDevices.count()).isZero();
    assertThat(pushDeliveries.count()).isZero();
  }

  @Test
  void deliver_ApprovalAndPromotion_DeduplicatesAndRetriesWithoutEmail() throws Exception {
    subscribe(login("volunteer"), ENDPOINT);
    var shift = reviewedShift(true);
    var pending = queue.join(actor(VOL), shift, UUID.randomUUID(), List.of(), false, null);
    assertThat(pushDeliveries.count()).isZero();
    queue.update(actor(OWNER), pending, Action.APPROVE, false, null);
    assertThat(pushDeliveries.count()).isOne();
    var sender = mock(WebPush.class);
    when(sender.send(any(), any())).thenReturn(503, 201, 410);
    var worker = worker(sender);
    worker.deliver();
    assertThat(pushDeliveries.findAll().getFirst().getAttempts()).isOne();
    worker.deliver();
    assertThat(pushDeliveries.count()).isOne();
    db.update("update push_delivery set due_at=now()");
    worker.deliver();
    assertThat(pushDeliveries.count()).isZero();
    var selection = new Cancellations.Selection(List.of(eventForShift(shift)), null);
    cancellations.cancel(actor(OWNER), selection, cancellations.preview(actor(OWNER), selection).version(), null);
    assertThat(pushDeliveries.count()).isOne();
    worker.deliver();
    assertThat(pushDevices.count()).isZero();
  }

  @Test
  void enqueue_SelfServiceOrRollback_LeavesNoPendingDelivery() throws Exception {
    subscribe(login("volunteer"), ENDPOINT);
    var shift = fixture(1, 9);
    var row = service.signup(actor(VOL), shift, VOL, UUID.randomUUID(), false);
    service.cancel(actor(VOL), row.id(), false);
    assertThat(pushDeliveries.count()).isZero();
    transactions.executeWithoutResult(status -> {
      service.signup(actor(OWNER), shift, VOL, UUID.randomUUID(), true);
      status.setRollbackOnly();
    });
    assertThat(pushDeliveries.count()).isZero();
  }

  @Test
  void deliver_GuestLosesAccess_SuppressesPendingAlert() throws Exception {
    var browser = login("organizer");
    var shift = fixture(1, 9);
    var event = eventForShift(shift);
    var guest = UUID.randomUUID();
    var key = Accounts.secret();
    db.update("insert into app_user(id,display_name) values (?,?)", guest, "Guest");
    db.update("insert into participant values (?,?)", guest, guest);
    db.update(
        "insert into guest_access(user_id,event_id,token_hash) values (?,?,?)",
        guest,
        event,
        SecurityConfig.digest(key));
    db.update("insert into event_attendee(event_id,user_id) values (?,?)", event, guest);
    assertThat(gql(browser, SUBSCRIBE, Map.of("url", ENDPOINT, "key", key)).at("/data/subscribePush").asBoolean())
        .isTrue();
    service.signup(actor(OWNER), shift, guest, UUID.randomUUID(), true);
    assertThat(pushDeliveries.count()).isOne();
    db.update("delete from event_attendee where user_id=?", guest);
    var sender = mock(WebPush.class);
    worker(sender).deliver();
    verifyNoInteractions(sender);
    assertThat(pushDeliveries.count()).isZero();
  }

  private String guestFor(UUID shift) {
    var key = Accounts.secret();
    guests.begin(
        invitations.create(actor(OWNER), eventForShift(shift), true).token(), "Visiting volunteer", key, "test");
    return key;
  }

  private JsonNode review(Browser browser, String key) throws Exception {
    return gql(
        browser,
        "query($key:String!){guestImportPreview(returnKey:$key){version commitments conflicts dates futureDates}}",
        Map.of("key", key));
  }

  private JsonNode transfer(Browser browser, String key, String version, boolean confirmed) throws Exception {
    return gql(
        browser,
        """
        mutation($key:String!,$version:String!,$confirmed:Boolean!){
        importGuestCommitments(returnKey:$key,version:$version,confirmed:$confirmed)}
        """,
        Map.of("key", key, "version", version, "confirmed", confirmed));
  }

  @Test
  void importGuestCommitments_ConfirmedReview_MovesHistoryCombinesSuppliesAndRetiresLink() throws Exception {
    var shift = fixture(2, 9);
    var event = service.event(actor(OWNER), eventForShift(shift));
    var key = guestFor(shift);
    var guest = guests.supplyActor(key);
    var cancelled = guests.signup(key, shift, UUID.randomUUID());
    guests.cancel(key, cancelled.id());
    var booked = guests.signup(key, shift, UUID.randomUUID());
    var item = supplies.save(actor(OWNER), new SupplyInput(event.id(), null, null, "Tables", "", true, 5));
    var selection = List.of(new SupplySelection(item, 0, 0, event.eventDate()));
    supplies.commit(guest, selection, 2);
    supplies.commit(actor(VOL), selection, 1);
    var browser = login("volunteer");
    var result = review(browser, key);
    assertThat(result.has("errors")).as(result.toString()).isFalse();
    var preview = result.at("/data/guestImportPreview");
    assertThat(preview.get("commitments").toString()).contains("combined total 3", "CANCELLED", "CONFIRMED");
    assertThat(preview.get("futureDates").asBoolean()).isTrue();
    String version = preview.get("version").asText();
    assertThat(transfer(browser, key, version, false).has("errors")).isTrue();
    assertThat(transfer(browser, key, version, true).at("/data/importGuestCommitments").asBoolean()).isTrue();
    assertThat(repositories.registrations().findByParticipantUserId(VOL))
        .extracting(r -> r.getId())
        .containsExactlyInAnyOrder(cancelled.id(), booked.id());
    assertThat(repositories.commitments().findByUserId(VOL)).extracting(c -> c.getQuantity()).containsExactly(3);
    assertThat(repositories.attendees().findByIdUserId(guest.id())).isEmpty();
    assertThat(repositories.attendees().findByIdUserId(VOL)).hasSize(1);
    assertThat(db.queryForObject("SELECT guest_name FROM guest_conversion WHERE account_id=?", String.class, VOL))
        .isEqualTo("Visiting volunteer");
    assertThatThrownBy(() -> guests.supplyActor(key)).isInstanceOf(DomainException.class);
    assertThat(transfer(browser, key, version, true).has("errors")).isTrue();
    var current = service.event(actor(OWNER), event.id());
    service.addEventDates(
        actor(OWNER),
        event.id(),
        current.revision(),
        List.of(LocalDate.parse(event.eventDate()).plusDays(1).toString()));
    assertThat(repositories.attendees().findByIdUserId(VOL)).hasSize(2);
  }

  @Test
  void importGuestCommitments_ConflictingAccountOrStaleGrant_RequiresFreshReviewWithoutRestoringAccess()
      throws Exception {
    var shift = fixture(2, 9);
    var key = guestFor(shift);
    var guest = guests.supplyActor(key);
    guests.signup(key, shift, UUID.randomUUID());
    var browser = login("volunteer");
    var version = review(browser, key).at("/data/guestImportPreview/version").asText();
    var other = service.signup(actor(VOL), fixture(1, 9), VOL, UUID.randomUUID(), false);
    var conflicts = review(browser, key).at("/data/guestImportPreview");
    assertThat(conflicts.get("conflicts").toString()).contains("overlaps");
    assertThat(transfer(browser, key, conflicts.get("version").asText(), true).has("errors")).isTrue();
    service.cancel(actor(VOL), other.id(), false);
    var duplicate = service.signup(actor(VOL), shift, VOL, UUID.randomUUID(), false);
    assertThat(review(browser, key).at("/data/guestImportPreview/conflicts").toString()).contains("Already booked");
    service.cancel(actor(VOL), duplicate.id(), false);
    invitations.remove(actor(OWNER), eventForShift(shift), guest.id());
    assertThat(transfer(browser, key, version, true).has("errors")).isTrue();
    assertThat(repositories.registrations().findByParticipantUserId(guest.id())).hasSize(1);
    var updated = review(browser, key).at("/data/guestImportPreview");
    assertThat(updated.get("futureDates").asBoolean()).isFalse();
    assertThat(
            transfer(browser, key, updated.get("version").asText(), true)
                .at("/data/importGuestCommitments")
                .asBoolean())
        .isTrue();
    assertThat(repositories.attendees().findByIdUserId(VOL)).isEmpty();
  }

  @Test
  void importGuestCommitments_ApprovedWaitlist_KeepsPositionWithoutAutomaticPromotion() throws Exception {
    var shift = reviewedShift(true);
    service.signup(actor(OWNER), shift, OWNER, UUID.randomUUID(), true);
    var key = guestFor(shift);
    var first = queue.join(guests.supplyActor(key), shift, UUID.randomUUID(), List.of(), false, null);
    var second = queue.join(actor(OTHER), shift, UUID.randomUUID(), List.of(), false, null);
    queue.update(actor(OWNER), first, Action.APPROVE, false, null);
    queue.update(actor(OWNER), second, Action.APPROVE, false, null);
    var browser = login("volunteer");
    var preview = review(browser, key).at("/data/guestImportPreview");
    assertThat(preview.get("commitments").toString()).contains("WAITLISTED");
    assertThat(
            transfer(browser, key, preview.get("version").asText(), true)
                .at("/data/importGuestCommitments")
                .asBoolean())
        .isTrue();
    assertThat(queue.list(actor(VOL), null, 0).getFirst().position()).isEqualTo(1);
    assertThat(queue.list(actor(OTHER), null, 0).getFirst().position()).isEqualTo(2);
  }

  @Test
  void guestImportPreview_ExpiredSignInOrGuestKey_RejectsAccess() throws Exception {
    var key = guestFor(fixture(1, 9));
    var browser = login("volunteer");
    db.update("UPDATE browser_sign_in SET signed_in_at=now()-interval '11 minutes' WHERE user_id=?", VOL);
    assertThat(review(browser, key).has("errors")).isTrue();
    db.update(
        "UPDATE guest_access SET email_tag='synthetic',expires_at=now()-interval '1 minute' WHERE user_id=?",
        guests.supplyActor(key).id());
    assertThat(review(login("volunteer"), key).has("errors")).isTrue();
  }

  @Autowired ManagedGuests managed;

  private Assignment byName(UUID shift, String name) {
    return new Assignment(eventForShift(shift), UUID.randomUUID(), name, null, shift, List.of(), null, null);
  }

  @Test
  void assignManagedGuest_DuplicateNamesAndRetry_SeparatePeopleAndRespectCapacity() throws Exception {
    var shift = fixture(2, 9);
    var request = byName(shift, "Same name");
    var owner = actor(OWNER);
    assertThatThrownBy(() -> managed.assign(actor(VOL), request)).isInstanceOf(DomainException.class);
    var results = race(() -> managed.assign(owner, request), () -> managed.assign(owner, request));
    assertThat(results.getFirst()).isEqualTo(results.getLast());
    var second = managed.assign(owner, byName(shift, "Same name"));
    assertThat(second).isNotEqualTo(results.getFirst());
    assertThat(managed.matches(owner, request.eventId(), "same NAME", false))
        .extracting(p -> p.id())
        .containsExactlyInAnyOrder(second, results.getFirst());
    assertThatThrownBy(() -> managed.assign(owner, byName(shift, "Over capacity"))).isInstanceOf(DomainException.class);
    assertThat(repositories.guests().count()).isEqualTo(2);
    var event = service.event(owner, request.eventId());
    var overlap =
        service.saveShift(
            owner,
            new ShiftInput(
                null,
                event.jobs().getFirst().id(),
                event.eventDate() + "T09:30:00Z",
                event.eventDate() + "T10:30:00Z",
                2));
    assertThatThrownBy(() -> service.signup(owner, overlap.id(), second, UUID.randomUUID(), true))
        .hasMessageContaining("already has a shift");
    var current = service.event(owner, event.id());
    service.addEventDates(
        owner, event.id(), current.revision(), List.of(LocalDate.parse(event.eventDate()).plusDays(2).toString()));
    assertThat(repositories.attendees().findByIdUserId(second)).hasSize(2);
  }

  @Test
  void claimGuest_ConcurrentClaims_OneWinnerKeepsBookingsAndCanImport() throws Exception {
    var shift = fixture(1, 9);
    var event = eventForShift(shift);
    var owner = actor(OWNER);
    var guest = managed.assign(owner, byName(shift, "Guest"));
    assertThatThrownBy(() -> managed.issue(actor(VOL), event, guest, false)).isInstanceOf(DomainException.class);
    var original = managed.issue(owner, event, guest, false);
    var link = managed.issue(owner, event, guest, false);
    assertThatThrownBy(() -> managed.preview(original)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> guests.supplyActor(link)).isInstanceOf(DomainException.class);
    var first = Accounts.secret();
    var second = Accounts.secret();
    var results =
        race(
            () -> ConcurrentRequests.attempt("NOT_FOUND", () -> managed.claim(link, first, null, null, "test")),
            () -> ConcurrentRequests.attempt("NOT_FOUND", () -> managed.claim(link, second, null, null, "test")));
    assertThat(results).containsExactlyInAnyOrder(true, false);
    var key = results.getFirst() ? first : second;
    assertThat(guests.portal(key, 10, 0).registrations()).hasSize(1);
    assertThatThrownBy(() -> managed.issue(owner, event, guest, false)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> managed.preview(link)).isInstanceOf(DomainException.class);
    var browser = login("volunteer");
    var version = review(browser, key).at("/data/guestImportPreview/version").asText();
    assertThat(transfer(browser, key, version, true).at("/data/importGuestCommitments").asBoolean()).isTrue();
    assertThat(repositories.registrations().findByParticipantUserId(VOL)).hasSize(1);
  }

  @Test
  void assignManagedGuest_SuppliesAndShift_ReuseIdentityAndValidateOptionalAnswers() {
    var shift = fixture(1, 9);
    var owner = actor(OWNER);
    var event = service.event(owner, eventForShift(shift));
    var job = event.jobs().getFirst();
    var saved =
        service.saveJob(
            owner,
            new JobInput(
                job.id(),
                event.id(),
                job.name(),
                "",
                "",
                job.revision(),
                List.of(
                    new Question(null, "Can you drive?", QuestionKind.YES_NO, List.of()),
                    new Question(null, "Other notes?", QuestionKind.SHORT_TEXT, List.of()))));
    var item = supplies.save(owner, new SupplyInput(event.id(), null, null, "Chairs", "", true, 3));
    var selection = new SupplySelection(item, 0, 0, event.eventDate());
    var guest =
        managed.assign(
            owner, new Assignment(event.id(), UUID.randomUUID(), "Helper", null, null, List.of(), selection, 2));
    assertThatThrownBy(() ->
            managed.assign(
                owner, new Assignment(event.id(), UUID.randomUUID(), "Another", null, null, List.of(), selection, 2)))
        .hasMessageContaining("Not enough remaining");
    assertThat(repositories.guests().count()).isOne();
    var answers = List.of(new AnswerInput(saved.questions().getFirst().id(), List.of("Yes")));
    managed.assign(owner, new Assignment(event.id(), UUID.randomUUID(), null, guest, shift, answers, null, null));
    assertThat(service.coverage(owner, event.id(), 10, 0).getFirst().answers()).hasSize(1);
    assertThat(supplies.list(owner, event.id()).getFirst().remaining()).isOne();
    var updated = new SupplySelection(item, 0, 2, event.eventDate());
    managed.assign(owner, new Assignment(event.id(), UUID.randomUUID(), null, guest, null, List.of(), updated, 0));
    assertThat(supplies.list(owner, event.id()).getFirst().remaining()).isEqualTo(3);
  }

  @Test
  void guestClaimLink_DateManager_RestrictsAuthorityAndRejectsRevocation() {
    var shift = fixture(3, 9);
    var event = eventForShift(shift);
    var seriesGuest = managed.assign(actor(OWNER), byName(shift, "Series"));
    db.update("INSERT INTO event_manager(event_id,user_id) VALUES (?,?)", event, VOL);
    try {
      var manager = actor(VOL);
      assertThatThrownBy(() -> managed.issue(manager, event, seriesGuest, false)).isInstanceOf(DomainException.class);
      var local = managed.assign(manager, byName(shift, "Single date"));
      var revoked = managed.issue(manager, event, local, false);
      managed.issue(manager, event, local, true);
      assertThatThrownBy(() -> managed.preview(revoked)).isInstanceOf(DomainException.class);
      var link = managed.issue(manager, event, local, false);
      assertThat(managed.preview(link).series()).isFalse();
      invitations.remove(actor(OWNER), event, local);
      assertThatThrownBy(() -> managed.claim(link, Accounts.secret(), null, null, "test"))
          .isInstanceOf(DomainException.class);
    } finally {
      db.update("DELETE FROM event_manager WHERE event_id=?", event);
    }
  }

  @Autowired RetentionService retention;

  private void endDaysAgo(UUID event, int days) {
    db.update(
        "UPDATE event SET starts_at=now()-(?+1)*interval '1 day',ends_at=now()-?*interval '1 day' WHERE id=?",
        days,
        days,
        event);
  }

  private List<AnswerInput> answerFor(UUID shift, boolean review) {
    var event = service.event(actor(OWNER), eventForShift(shift));
    var job = event.jobs().getFirst();
    var saved =
        service.saveJob(
            actor(OWNER),
            new JobInput(
                job.id(),
                event.id(),
                job.name(),
                "",
                "",
                job.revision(),
                List.of(new Question(null, "Training?", QuestionKind.YES_NO, List.of())),
                new QueueRules(review, true)));
    return List.of(new AnswerInput(saved.questions().getFirst().id(), List.of("Yes")));
  }

  @Test
  void cleanup_RequestLifecycle_ErasesAnswersAndPreservesDecisions() {
    var shift = fixture(1, 9);
    var answers = answerFor(shift, true);
    var volunteer = actor(VOL);
    var owner = actor(OWNER);
    var withdrawn = queue.join(volunteer, shift, UUID.randomUUID(), answers, false, null);
    queue.update(volunteer, withdrawn, Action.WITHDRAW, false, null);
    assertThat(queue.list(owner, shift, 0).getFirst().answers()).isEmpty();
    var declined = queue.join(volunteer, shift, UUID.randomUUID(), answers, false, null);
    queue.update(owner, declined, Action.DECLINE, false, null);
    assertThat(queue.list(volunteer, null, 0).getFirst().answers()).hasSize(1);
    db.update("UPDATE shift_request SET resolved_at=now()-interval '30 days' WHERE id=?", declined);
    assertThat(queue.list(volunteer, null, 0).getFirst().answers()).isEmpty();
    var approved = queue.join(volunteer, shift, UUID.randomUUID(), answers, false, null);
    queue.update(owner, approved, Action.APPROVE, false, null);
    var booking = service.coverage(owner, eventForShift(shift), 10, 0).getFirst();
    assertThat(booking.answers()).hasSize(1);
    assertThat(db.queryForObject("SELECT count(*) FROM shift_request WHERE answers='[]'", Integer.class)).isEqualTo(2);
    assertThat(service.cancel(volunteer, booking.id(), false).answers()).isEmpty();
    assertThat(db.queryForObject("SELECT answers FROM registration WHERE id=?", String.class, booking.id()))
        .isEqualTo("[]");
    retention.cleanup();
    assertThat(db.queryForObject("SELECT count(*) FROM shift_request WHERE answers='[]'", Integer.class)).isEqualTo(3);
    assertThat(queue.list(owner, shift, 0))
        .extracting(ShiftQueue.Entry::status)
        .containsExactlyInAnyOrder(QueueStatus.WITHDRAWN, QueueStatus.DECLINED, QueueStatus.CONFIRMED);
  }

  @Test
  void cleanup_EndedEvent_HidesExpiredAnswersAndKeepsUnrelatedReceipts() {
    var shift = fixture(1, 9);
    var answers = answerFor(shift, false);
    var registration = service.signup(actor(VOL), shift, VOL, UUID.randomUUID(), false, answers);
    queue.join(actor(OTHER), shift, UUID.randomUUID(), answers, false, null);
    var event = eventForShift(shift);
    var request = UUID.randomUUID();
    db.update(
        "INSERT INTO mutation_receipt(user_id,request_id,fingerprint,result_id) VALUES (?,?,?,?)",
        OWNER,
        request,
        "unclassified",
        UUID.randomUUID());
    endDaysAgo(event, 89);
    retention.cleanup();
    assertThat(repositories.receipts().count()).isEqualTo(3);
    assertThat(service.coverage(actor(OWNER), event, 10, 0).getFirst().answers()).hasSize(1);
    endDaysAgo(event, 90);
    assertThat(service.coverage(actor(OWNER), event, 10, 0).getFirst().answers()).isEmpty();
    assertThat(queue.list(actor(OWNER), shift, 0).getFirst().answers()).isEmpty();
    retention.cleanup();
    assertThat(db.queryForObject("SELECT answers FROM registration WHERE id=?", String.class, registration.id()))
        .isEqualTo("[]");
    assertThat(db.queryForObject("SELECT answers FROM shift_request WHERE shift_id=?", String.class, shift))
        .isEqualTo("[]");
    assertThat(repositories.receipts().findAll()).extracting(r -> r.getId().getRequestId()).containsExactly(request);
  }

  @Test
  void cleanup_ExpiredGuests_RetiresCredentialsAndKeepsHistoricalCounts() {
    var shift = fixture(3, 9);
    var event = eventForShift(shift);
    var key = guestFor(shift);
    var id = guests.supplyActor(key).id();
    guests.signup(key, shift, UUID.randomUUID());
    var offline = managed.assign(actor(OWNER), byName(shift, "Offline"));
    var token = managed.issue(actor(OWNER), event, offline, false);
    var supply = supplies.save(actor(OWNER), new SupplyInput(event, null, null, "Chairs", "", true, 3));
    supplies.commit(
        guests.supplyActor(key),
        List.of(new SupplySelection(supply, 0, 0, service.event(actor(OWNER), event).eventDate())),
        2);
    db.update("UPDATE guest_access SET email_tag='synthetic',expires_at=now()+interval '1 hour' WHERE user_id=?", id);
    endDaysAgo(event, 364);
    retention.cleanup();
    assertThat(guests.supplyActor(key).id()).isEqualTo(id);
    endDaysAgo(event, 365);
    assertThatThrownBy(() -> guests.supplyActor(key)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> managed.preview(token)).isInstanceOf(DomainException.class);
    retention.cleanup();
    retention.cleanup();
    assertThat(repositories.guests().findByEmailTagOrderByCreatedAtDesc("synthetic")).isEmpty();
    assertThat(repositories.attendees().findByIdUserId(id)).isEmpty();
    assertThat(repositories.guests().findAll()).allMatch(g -> g.isAnonymized() && g.isExpired() && !g.isManaged());
    assertThat(service.coverage(actor(OWNER), event, 10, 0))
        .extracting(row -> row.participantName())
        .containsExactly("Former guest", "Former guest");
    assertThat(repositories.commitments().findByUserId(id).getFirst().getQuantity()).isEqualTo(2);
  }

  @Test
  void cleanup_LaterSeriesDate_KeepsGuestUntilLastAssociatedDateExpires() {
    var shift = fixture(2, 9);
    var key = guestFor(shift);
    var guest = guests.supplyActor(key);
    var event = service.event(actor(OWNER), eventForShift(shift));
    var next =
        service
            .addEventDates(
                actor(OWNER),
                event.id(),
                event.revision(),
                List.of(LocalDate.parse(event.eventDate()).plusDays(1).toString()))
            .getFirst();
    endDaysAgo(event.id(), 366);
    retention.cleanup();
    assertThat(guests.supplyActor(key).id()).isEqualTo(guest.id());
    endDaysAgo(next.id(), 365);
    retention.cleanup();
    assertThat(repositories.guests().findById(guest.id()).orElseThrow().isAnonymized()).isTrue();
  }

  @Test
  void cleanup_OperationalHistory_DrainsBatchesAndPreservesActiveCredentials() {
    var shift = fixture(1, 9);
    var invitation = invitations.create(actor(OWNER), eventForShift(shift), true);
    db.update("UPDATE event_invitation SET expires_at=now()-interval '1 day' WHERE id=?", invitation.invitation().id());
    db.update(
        """
        INSERT INTO cancellation_notice(id,operation_id,user_id,organization_id,created_at,details)
        SELECT gen_random_uuid(),gen_random_uuid(),?,?,now()-interval '90 days','expired' FROM generate_series(1,105)
        """,
        VOL,
        ORG);
    db.update(
        "INSERT INTO cancellation_notice(id,operation_id,user_id,organization_id,created_at,details) "
            + "VALUES (gen_random_uuid(),gen_random_uuid(),?,?,now(),'current')",
        VOL,
        ORG);
    db.update(
        "INSERT INTO browser_sign_in(token_hash,user_id,auth_version,signed_in_at,renewed_at) "
            + "VALUES ('stale',?,0,now()-interval '401 days',now()-interval '401 days')",
        VOL);
    db.update(
        """
        INSERT INTO agent_token(id,user_id,name,token_hash,write_enabled,revoked,revoked_at)
        VALUES (gen_random_uuid(),?,'old','old',false,true,now()-interval '91 days'),
        (gen_random_uuid(),?,'recent','recent',false,true,now()),
        (gen_random_uuid(),?,'active','active',false,false,null)
        """,
        VOL,
        VOL,
        VOL);
    assertThat(notices.read(actor(VOL), 0).notices()).hasSize(1);
    retention.cleanup();
    assertThat(db.queryForObject("SELECT count(*) FROM cancellation_notice", Integer.class)).isOne();
    assertThat(repositories.browserSignIns().existsById("stale")).isFalse();
    assertThat(repositories.tokens().findByUserId(VOL))
        .extracting(t -> t.getName())
        .containsExactlyInAnyOrder("active", "recent");
    assertThat(repositories.eventInvitations().findById(invitation.invitation().id()).orElseThrow().getTokenHash())
        .isNull();
  }

  @Autowired Accounts deletionAccounts;

  private JsonNode deletionPreview(Browser browser) throws Exception {
    return gql(browser, "{accountDeletionPreview{administrator version shifts requests supplies}}", Map.of())
        .at("/data/accountDeletionPreview");
  }

  private JsonNode deleteAccount(Browser browser, JsonNode preview) throws Exception {
    return gql(
        browser,
        "mutation($version:String!){deleteAccount(version:$version,confirmation:\"DELETE\")}",
        Map.of("version", preview.get("version").asText()));
  }

  @Test
  void deleteAccount_ConfiguredAdministrator_RequiresDeploymentChange() throws Exception {
    var browser = login("other");
    var preview = deletionPreview(browser);
    assertThat(preview.get("administrator").asBoolean()).isTrue();
    assertThat(deleteAccount(browser, preview).toString()).contains("FORBIDDEN");
    assertThat(repositories.credentials().existsById(OTHER)).isTrue();
  }

  @Test
  void deleteAccount_ImportedAndOngoingCommitments_ReleasesOpenPlacesAndRedactsHistory() throws Exception {
    var username = "delete_" + UUID.randomUUID().toString().substring(0, 10);
    var id = deletionAccounts.register(username, "Departing volunteer", PASSWORD, "deletion").id();
    var browser = login(username);
    var shift = fixture(2, 9);
    var event = service.event(actor(OWNER), eventForShift(shift));
    var key = guestFor(shift);
    var guest = guests.supplyActor(key);
    var booking = guests.signup(key, shift, UUID.randomUUID());
    var item = supplies.save(actor(OWNER), new SupplyInput(event.id(), null, null, "Tables", "", true, 5));
    supplies.commit(guest, List.of(new SupplySelection(item, 0, 0, event.eventDate())), 2);
    var version = review(browser, key).at("/data/guestImportPreview/version").asText();
    assertThat(transfer(browser, key, version, true).at("/data/importGuestCommitments").asBoolean()).isTrue();
    var previous = deletionPreview(browser);
    var other = fixture(1, 13);
    var answers = answerFor(other, true);
    invitations.accept(actor(id), invitations.create(actor(OWNER), eventForShift(other), false).token());
    var request = queue.join(actor(id), other, UUID.randomUUID(), answers, false, null);
    var past = fixture(1, 15);
    var prior = answerFor(past, false);
    invitations.accept(actor(id), invitations.create(actor(OWNER), eventForShift(past), false).token());
    var history = service.signup(actor(id), past, id, UUID.randomUUID(), false, prior);
    db.update(
        "UPDATE registration SET booked_start=now()-interval '2 hours',booked_end=now()-interval '1 hour' WHERE id=?",
        history.id());
    db.update(
        "UPDATE registration SET booked_start=now()-interval '1 hour',response_id=gen_random_uuid() WHERE id=?",
        booking.id());
    assertThat(deleteAccount(browser, previous).toString()).contains("CONFLICT");
    var preview = deletionPreview(browser);
    assertThat(preview.get("shifts").asInt()).isOne();
    assertThat(preview.get("requests").asInt()).isOne();
    assertThat(preview.get("supplies").asInt()).isOne();
    var result = deleteAccount(browser, preview);
    assertThat(result.at("/data/deleteAccount").asBoolean()).as(result.toString()).isTrue();
    assertThat(repositories.attendees().findByIdUserId(id)).isEmpty();
    assertThat(repositories.commitments().findByUserId(id)).isEmpty();
    assertThat(db.queryForObject("SELECT status FROM registration WHERE id=?", String.class, booking.id()))
        .isEqualTo("CANCELLED");
    assertThat(
            db.queryForObject(
                "SELECT status FROM registration WHERE id=? AND answers='[]'", String.class, history.id()))
        .isEqualTo("CONFIRMED");
    assertThat(db.queryForObject("SELECT status FROM shift_request WHERE id=? AND answers='[]'", String.class, request))
        .isEqualTo("WITHDRAWN");
    assertThat(db.queryForObject("SELECT guest_name FROM guest_conversion WHERE account_id=?", String.class, id))
        .isEqualTo("Former guest");
    assertThat(repositories.users().findById(guest.id()).orElseThrow().getDisplayName()).isEqualTo("Former guest");
    assertThat(db.queryForObject("SELECT count(*) FROM cancellation_notice", Integer.class)).isZero();
  }
}
