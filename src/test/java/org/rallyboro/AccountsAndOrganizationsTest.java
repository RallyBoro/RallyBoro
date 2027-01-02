package org.rallyboro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.rallyboro.ConcurrentRequests.assertSingleWinner;
import static org.rallyboro.ConcurrentRequests.attempt;
import static org.rallyboro.ConcurrentRequests.race;

import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.rallyboro.billing.PersonalTransfers;
import org.rallyboro.billing.PersonalTransfers.Selection;
import org.rallyboro.organization.Organizations;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.RsvpEntity.Answer;
import org.rallyboro.persistence.RsvpRules;
import org.rallyboro.persistence.WorkspaceTransferEntity.Kind;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.security.Accounts;
import org.rallyboro.security.AgentTokens;
import org.rallyboro.security.SecurityConfig;
import org.rallyboro.staffing.Calendars;
import org.rallyboro.staffing.DomainException;
import org.rallyboro.staffing.EventInvitations;
import org.rallyboro.staffing.EventPrint;
import org.rallyboro.staffing.ManagedGuests;
import org.rallyboro.staffing.MemberInvitations;
import org.rallyboro.staffing.Models.EventInput;
import org.rallyboro.staffing.Models.JobInput;
import org.rallyboro.staffing.Models.ShiftInput;
import org.rallyboro.staffing.Rsvps;
import org.rallyboro.staffing.StaffingService;
import org.rallyboro.staffing.Supplies;
import org.rallyboro.staffing.Supplies.SupplyInput;
import org.rallyboro.staffing.Supplies.SupplySelection;
import org.rallyboro.staffing.Templates;
import org.rallyboro.staffing.Templates.TemplateInput;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "rallyboro.personal-hosting-enabled=true",
      "rallyboro.rsvps-enabled=true",
      "rallyboro.managed-guests-enabled=true",
      "rallyboro.templates-enabled=true",
      "rallyboro.account-attempts-per-minute=1000",
      "rallyboro.api-key-lifetimes=7,30,90,never",
      "rallyboro.api-key-default-lifetime=never"
    })
class AccountsAndOrganizationsTest extends PostgresIntegrationTest {
  @Autowired JdbcTemplate db;
  @Autowired Rsvps rsvps;

  private Rsvps.Input response(Person person, UUID eventId, Answer answer, int guests) {
    var day = rsvps.summary(person.actor(), eventId).dates().getFirst();
    return new Rsvps.Input(
        List.of(new Rsvps.Selection(eventId, day.revision(), day.mine() == null ? null : day.mine().version())),
        answer,
        guests,
        null);
  }

  private int openAttendance(Person host, UUID id, int capacity) {
    var draft = staffing.event(host.actor(), id);
    return staffing
        .saveEvent(
            host.actor(),
            new EventInput(
                id,
                draft.organizationId(),
                draft.title(),
                "",
                "",
                draft.eventDate(),
                "UTC",
                "PRIVATE",
                true,
                draft.revision(),
                null,
                null,
                false,
                null,
                null,
                new RsvpRules(true, true, 3, capacity)))
        .revision();
  }

  @Test
  void signup_MultipleShifts_PreservesPartyAndRequiresDroppingEveryShiftBeforeDeclining(@Autowired EventPrint print) {
    var host = registeredPerson();
    var person = registeredPerson();
    var id = event(host, null, "Dinner");
    var date = staffing.event(host.actor(), id).eventDate();
    var job = staffing.saveJob(host.actor(), new JobInput(null, id, "Setup", "", ""));
    var first =
        staffing.saveShift(host.actor(), new ShiftInput(null, job.id(), date + "T10:00:00Z", date + "T11:00:00Z", 2));
    var second =
        staffing.saveShift(host.actor(), new ShiftInput(null, job.id(), date + "T12:00:00Z", date + "T13:00:00Z", 2));
    openAttendance(host, id, 4);
    eventInvitations.accept(person.actor(), eventInvitations.create(host.actor(), id).token());
    var maybe = response(person, id, Answer.MAYBE, 2);
    rsvps.respond(person.actor(), maybe);
    assertThat(rsvps.summary(host.actor(), id).remaining()).isEqualTo(4);
    var one = staffing.signup(person.actor(), first.id(), person.id(), UUID.randomUUID(), false);
    assertThat(rsvps.summary(person.actor(), id).mine().answer()).isEqualTo(Answer.ATTENDING);
    assertThat(rsvps.summary(person.actor(), id).people()).isEmpty();
    assertThat(rsvps.summary(host.actor(), id).attending()).isEqualTo(3);
    assertThatThrownBy(() -> rsvps.respond(person.actor(), maybe)).isInstanceOf(DomainException.class);
    rsvps.respond(person.actor(), response(person, id, Answer.ATTENDING, 3));
    var two = staffing.signup(person.actor(), second.id(), person.id(), UUID.randomUUID(), false);
    assertThat(rsvps.summary(host.actor(), id).remaining()).isZero();
    assertThat(print.snapshot(host.actor(), id).rsvps()).hasSize(1);
    assertThatThrownBy(() -> openAttendance(host, id, 3)).isInstanceOf(DomainException.class);
    staffing.cancel(person.actor(), one.id(), false);
    var decline = response(person, id, Answer.DECLINED, 0);
    assertThatThrownBy(() -> rsvps.respond(person.actor(), decline)).hasMessageContaining("Drop confirmed shifts");
    staffing.cancel(person.actor(), two.id(), false);
    assertThat(calendars.download(person.actor(), null)).contains("SUMMARY:Dinner");
    rsvps.respond(person.actor(), decline);
    assertThat(rsvps.summary(host.actor(), id).remaining()).isEqualTo(4);
    assertThat(calendars.download(person.actor(), null)).doesNotContain("SUMMARY:Dinner");
  }

  @Test
  void respond_LastPlace_OnlyOnePartyCanReserveIt() throws Exception {
    var host = registeredPerson();
    var person = registeredPerson();
    var id = event(host, organization(host), "Potluck");
    openAttendance(host, id, 2);
    assertThatThrownBy(() -> rsvps.summary(person.actor(), id)).isInstanceOf(DomainException.class);
    eventInvitations.accept(person.actor(), eventInvitations.create(host.actor(), id).token());
    var a = response(host, id, Answer.ATTENDING, 1);
    var b = response(person, id, Answer.ATTENDING, 1);
    assertThat(
            race(
                () -> attempt("FULL", () -> rsvps.respond(host.actor(), a)),
                () -> attempt("FULL", () -> rsvps.respond(person.actor(), b))))
        .containsExactlyInAnyOrder(true, false);
    assertThat(rsvps.summary(host.actor(), id).attending()).isEqualTo(2);
  }

  @Test
  void respond_SeriesSelection_ReservesAtomicallyAndFlagsOnlyMovedDate(@Autowired ManagedGuests managed) {
    var host = registeredPerson();
    var org = organization(host);
    var id = event(host, org, "Picnic");
    int revision = openAttendance(host, id, 4);
    var copy =
        staffing.addEventDates(host.actor(), id, revision, List.of(LocalDate.now().plusDays(17).toString())).getFirst();
    assertThat(copy.rsvpRules().capacity()).isEqualTo(4);
    int other = openAttendance(host, copy.id(), 2);
    var request = UUID.randomUUID();
    var guest = managed.addRsvp(host.actor(), copy.id(), other, "Alex", Answer.ATTENDING, 0, request);
    assertThat(managed.addRsvp(host.actor(), copy.id(), other, "Alex", Answer.ATTENDING, 0, request)).isEqualTo(guest);
    var dates =
        rsvps.summary(host.actor(), id).dates().stream()
            .map(d -> new Rsvps.Selection(d.eventId(), d.revision(), null))
            .toList();
    assertThat(dates).hasSize(2);
    assertThatThrownBy(() -> rsvps.respond(host.actor(), new Rsvps.Input(dates, Answer.ATTENDING, 1, null)))
        .isInstanceOf(DomainException.class);
    assertThat(rsvps.summary(host.actor(), id).mine()).isNull();
    rsvps.respond(host.actor(), new Rsvps.Input(dates, Answer.ATTENDING, 0, null));
    var event = staffing.event(host.actor(), id);
    staffing.saveEvent(
        host.actor(),
        new EventInput(
            id,
            org,
            "Picnic",
            "",
            "",
            LocalDate.now().plusDays(11).toString(),
            "UTC",
            "PRIVATE",
            true,
            event.revision()));
    assertThat(rsvps.summary(host.actor(), id).mine().awaiting()).isTrue();
    assertThat(rsvps.summary(host.actor(), copy.id()).mine().awaiting()).isFalse();
    assertThat(rsvps.summary(host.actor(), id).remaining()).isEqualTo(3);
    rsvps.respond(host.actor(), response(host, id, Answer.ATTENDING, 0));
    assertThat(rsvps.summary(host.actor(), id).mine().awaiting()).isFalse();
  }

  @Autowired PersistenceRepositories data;
  @Autowired Environment environment;
  @Autowired Accounts accounts;
  @Autowired Calendars calendars;
  @Autowired Organizations organizations;
  @Autowired StaffingService staffing;
  @Autowired Access access;
  @Autowired AgentTokens tokens;
  @Autowired EventInvitations eventInvitations;
  private final ObjectMapper json = new ObjectMapper();
  private static final String PASSWORD = "synthetic-password-only";
  private static final String NEW_PASSWORD = "replacement-synthetic-password";

  private record Browser(HttpClient client, String csrf) {}

  private record Person(String username, UUID id, String recoveryKey, Browser browser) {
    Actor actor() {
      return new Actor(id, null, false, true);
    }
  }

  private String url(String path) {
    return "http://localhost:" + environment.getProperty("local.server.port") + path;
  }

  private Browser browser() throws Exception {
    HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
    return new Browser(client, csrf(client));
  }

  private String csrf(HttpClient client) throws Exception {
    return json.readTree(
            client
                .send(
                    HttpRequest.newBuilder(URI.create(url("/auth/csrf"))).GET().build(),
                    HttpResponse.BodyHandlers.ofString())
                .body())
        .get("token")
        .asText();
  }

  private int loginStatus(Browser browser, String username, String password) throws Exception {
    return browser
        .client()
        .send(
            HttpRequest.newBuilder(URI.create(url("/auth/login")))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("X-CSRF-TOKEN", browser.csrf())
                .POST(HttpRequest.BodyPublishers.ofString("username=" + username + "&password=" + password))
                .build(),
            HttpResponse.BodyHandlers.ofString())
        .statusCode();
  }

  private Browser login(String username, String password) throws Exception {
    var browser = browser();
    assertThat(loginStatus(browser, username, password)).isEqualTo(204);
    return new Browser(browser.client(), csrf(browser.client()));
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

  private Person person() throws Exception {
    var person = registeredPerson();
    return new Person(person.username(), person.id(), person.recoveryKey(), login(person.username(), PASSWORD));
  }

  private Person registeredPerson() {
    String name = "user_" + UUID.randomUUID().toString().replace("-", "");
    var created = accounts.register(name, "Synthetic member", PASSWORD, "direct-tests");
    return new Person(name, created.id(), created.recoveryKey(), null);
  }

  private UUID organization(Person person) {
    return organizations.create(person.actor(), "Synthetic organization").id();
  }

  private UUID event(Person owner, UUID org, String title) {
    return staffing
        .saveEvent(
            owner.actor(),
            new EventInput(
                null, org, title, "", "", LocalDate.now().plusDays(10).toString(), "UTC", "HIDDEN", false, null))
        .id();
  }

  @Test
  void saveEvent_ConcurrentFirstPersonalDrafts_ShareOneWorkspaceWithoutMembership() throws Exception {
    var host = registeredPerson();
    assertThat(staffing.viewer(host.actor()).personalWorkspaceId()).isNull();
    var ids = race(() -> event(host, null, "Lunch"), () -> event(host, null, "Dinner"));
    var workspace = staffing.viewer(host.actor()).personalWorkspaceId();
    assertThat(workspace).isNotNull();
    assertThat(staffing.viewer(host.actor()).memberships()).isEmpty();
    assertThat(staffing.events(host.actor(), workspace, 10, 0).items())
        .allSatisfy(row -> {
          assertThat(row.organizationName()).isEqualTo("Synthetic member");
          assertThat(row.signupOpen()).isFalse();
          assertThat(row.visibility()).isEqualTo("HIDDEN");
        })
        .extracting(row -> row.id())
        .containsExactlyInAnyOrderElementsOf(ids);
    assertThatThrownBy(() -> organizations.invite(host.actor(), workspace, false, false, null))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> staffing.members(host.actor(), workspace, 10, 0)).isInstanceOf(DomainException.class);
    var key = new Actor(host.id(), null, true, true);
    assertThat(staffing.viewer(key).personalHostingEnabled()).isFalse();
    assertThatThrownBy(() -> staffing.events(key, workspace, 10, 0)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() ->
            staffing.saveEvent(
                host.actor(),
                new EventInput(null, workspace, "Party", "", "", "2030-01-01", "UTC", "PUBLIC", false, null)))
        .isInstanceOf(DomainException.class);
  }

  @Test
  void setPersonalCohost_InvitedAccount_GrantsOnlyOneEventAndRevokesIssuedLinks() {
    var host = registeredPerson();
    var helper = registeredPerson();
    var id = event(host, null, "Potluck");
    var other = event(host, null, "Dinner");
    var draft = staffing.event(host.actor(), id);
    var workspace = draft.organizationId();
    staffing.saveEvent(
        host.actor(),
        new EventInput(
            id, workspace, draft.title(), "", "", draft.eventDate(), "UTC", "PRIVATE", true, draft.revision()));
    assertThatThrownBy(() -> eventInvitations.cohost(host.actor(), id, helper.id(), true))
        .isInstanceOf(DomainException.class);
    eventInvitations.accept(helper.actor(), eventInvitations.create(host.actor(), id).token());
    eventInvitations.cohost(host.actor(), id, helper.id(), true);
    assertThat(staffing.event(helper.actor(), id).canManage()).isTrue();
    assertThat(access.manageEvent(helper.actor(), other, workspace)).isFalse();
    assertThat(access.organizer(helper.actor(), workspace)).isFalse();
    assertThatThrownBy(() -> eventInvitations.cohost(helper.actor(), id, helper.id(), false))
        .isInstanceOf(DomainException.class);
    var issued = eventInvitations.create(helper.actor(), id);
    eventInvitations.cohost(host.actor(), id, helper.id(), false);
    assertThat(staffing.event(helper.actor(), id).canManage()).isFalse();
    eventInvitations.cohost(host.actor(), id, helper.id(), true);
    assertThatThrownBy(() -> eventInvitations.accept(registeredPerson().actor(), issued.token()))
        .isInstanceOf(DomainException.class);
  }

  @Test
  void deleteAccount_PersonalHost_ReviewsAndCancelsUpcomingEvents() throws Exception {
    var host = person();
    var id = event(host, null, "Dinner");
    var draft = staffing.event(host.actor(), id);
    var stale = deletionVersion(host);
    staffing.saveEvent(
        host.actor(),
        new EventInput(
            id,
            draft.organizationId(),
            draft.title(),
            "",
            "",
            draft.eventDate(),
            "UTC",
            "PRIVATE",
            true,
            draft.revision()));
    assertThat(deleteAccount(host, stale, "DELETE").at("/data/deleteAccount").asBoolean(false)).isFalse();
    assertThat(
            gql(host.browser(), "{accountDeletionPreview{personalEvents}}", Map.of())
                .at("/data/accountDeletionPreview/personalEvents")
                .asInt())
        .isEqualTo(1);
    assertThat(deleteAccount(host, deletionVersion(host), "DELETE").at("/data/deleteAccount").asBoolean()).isTrue();
    assertThat(data.events().findById(id).orElseThrow().isCancelled()).isTrue();
    assertThat(data.organizations().findById(draft.organizationId()).orElseThrow().getName()).isEqualTo("Former host");
  }

  @Test
  void deleteAccount_PersonalPurchases_RequiresCurrentAcknowledgedReview() throws Exception {
    var host = person();
    event(host, null, "Dinner");
    var workspace = staffing.viewer(host.actor()).personalWorkspaceId();
    var stale = deletionVersion(host);
    db.update("UPDATE organization SET event_credits=2, pass_expires_at=now()+interval '1 day' WHERE id=?", workspace);
    db.update(
        """
        INSERT INTO purchase(id, organization_id, purchaser_id, product_type, quantity,
                             amount_cents, currency, status, created_at)
        VALUES(?,?,?,'EVENT_CREDITS',1,100,'USD','PENDING',now())
        """,
        UUID.randomUUID(),
        workspace,
        host.id());
    var review =
        gql(
                host.browser(),
                "{accountDeletionPreview{version personalBilling{credits passExpiresAt pendingPurchases}}}",
                Map.of())
            .at("/data/accountDeletionPreview");
    assertThat(review.at("/personalBilling/credits").asInt()).isEqualTo(2);
    assertThat(review.at("/personalBilling/passExpiresAt").asText()).isNotBlank();
    assertThat(review.at("/personalBilling/pendingPurchases").asInt()).isEqualTo(1);
    var version = review.get("version").asText();
    assertThat(deleteAccount(host, version, "DELETE").toString()).contains("INVALID_INPUT");
    String confirm =
        """
        mutation($version:String!){deleteAccount(version:$version,confirmation:"DELETE",acknowledgeBilling:true)}
        """;
    assertThat(gql(host.browser(), confirm, Map.of("version", stale)).toString()).contains("CONFLICT");
    assertThat(gql(host.browser(), confirm, Map.of("version", version)).at("/data/deleteAccount").asBoolean()).isTrue();
    assertThat(data.organizations().findById(workspace).orElseThrow().getName()).isEqualTo("Former host");
  }

  @Test
  void confirm_PersonalSeries_PreservesInvitationsSignupSuppliesAndIndependentTemplate(
      @Autowired PersonalTransfers transfers, @Autowired Supplies supplies, @Autowired Templates templates) {
    var host = registeredPerson();
    var person = registeredPerson();
    var destination = organization(host);
    var id = event(host, null, "Dinner");
    var draft = staffing.event(host.actor(), id);
    var source = draft.organizationId();
    var date = draft.eventDate();
    var job = staffing.saveJob(host.actor(), new JobInput(null, id, "Setup", "", ""));
    var shift =
        staffing.saveShift(host.actor(), new ShiftInput(null, job.id(), date + "T10:00:00Z", date + "T11:00:00Z", 2));
    var supply = supplies.save(host.actor(), new SupplyInput(id, null, null, "Tables", "", true, 3));
    var published =
        staffing.saveEvent(
            host.actor(), new EventInput(id, source, "Dinner", "", "", date, "UTC", "PRIVATE", true, draft.revision()));
    var invited = eventInvitations.create(host.actor(), id);
    eventInvitations.accept(person.actor(), invited.token());
    eventInvitations.cohost(host.actor(), id, person.id(), true);
    var link = eventInvitations.share(person.actor(), id, true, null, null);
    var booking = staffing.signup(person.actor(), shift.id(), person.id(), UUID.randomUUID(), false);
    supplies.commit(person.actor(), List.of(new SupplySelection(supply, 0, 0, date)), 2);
    var move = new Selection(Kind.EVENT, destination, id, null, 0);
    var stale = transfers.preview(host.actor(), move);
    var next =
        staffing
            .addEventDates(
                host.actor(), id, published.revision(), List.of(LocalDate.parse(date).plusDays(1).toString()))
            .getFirst();
    assertThatThrownBy(() -> transfers.confirm(host.actor(), move, stale.version(), UUID.randomUUID()))
        .isInstanceOf(DomainException.class);
    var original = templates.save(host.actor(), new TemplateInput(source, null, null, "Meal", "", id, true));
    var copy = new Selection(Kind.TEMPLATE, destination, null, original.id(), 0);
    transfers.confirm(host.actor(), copy, transfers.preview(host.actor(), copy).version(), UUID.randomUUID());
    var clone = templates.list(host.actor(), destination).getFirst();
    assertThat(clone.id()).isNotEqualTo(original.id());
    templates.delete(host.actor(), destination, clone.id(), clone.revision());
    assertThat(templates.list(host.actor(), source)).containsExactly(original);
    var review = transfers.preview(host.actor(), move);
    assertThat(review.events()).hasSize(2);
    transfers.confirm(host.actor(), move, review.version(), UUID.randomUUID());
    assertThat(staffing.event(host.actor(), next.id()).organizationId()).isEqualTo(destination);
    assertThat(staffing.event(person.actor(), id).canManage()).isFalse();
    assertThat(access.member(person.actor(), destination)).isFalse();
    assertThat(staffing.coverage(host.actor(), id, 10, 0).getFirst().id()).isEqualTo(booking.id());
    assertThat(supplies.list(person.actor(), id).getFirst().mine()).isEqualTo(2);
    assertThat(eventInvitations.accept(registeredPerson().actor(), link.token()).id()).isEqualTo(id);
    assertThatThrownBy(() -> transfers.preview(host.actor(), move)).isInstanceOf(DomainException.class);
  }

  @Test
  void confirm_RevokedOrganizerPermission_LeavesPersonalEventInPlace(@Autowired PersonalTransfers transfers) {
    var owner = registeredPerson();
    var host = registeredPerson();
    var org = organization(owner);
    organizations.accept(host.actor(), organizations.invite(owner.actor(), org, false, true, null).token());
    var id = event(host, null, "Dinner");
    var move = new Selection(Kind.EVENT, org, id, null, 0);
    var review = transfers.preview(host.actor(), move);
    organizations.membership(owner.actor(), org, host.id(), false, false, false);
    organizations.eventManager(owner.actor(), event(owner, org, "Other"), host.id(), true);
    assertThatThrownBy(() -> transfers.confirm(host.actor(), move, review.version(), UUID.randomUUID()))
        .isInstanceOf(DomainException.class);
    assertThat(staffing.event(host.actor(), id).organizationId())
        .isEqualTo(staffing.viewer(host.actor()).personalWorkspaceId());
  }

  private JsonNode accept(Browser browser, String token) throws Exception {
    return gql(browser, "mutation($token:String!){acceptInvitation(token:$token){id}}", Map.of("token", token));
  }

  private JsonNode recover(Browser browser, Person person, String key) throws Exception {
    return gql(
        browser,
        "mutation($username:String!,$key:String!,$password:String!){"
            + "recoverAccount(username:$username,recoveryKey:$key,newPassword:$password)}",
        Map.of("username", person.username(), "key", key, "password", NEW_PASSWORD));
  }

  @Test
  void registerAccount_newUsername_createsStableIdentityWithoutOrganization() throws Exception {
    var anonymous = browser();
    String name = "new_" + UUID.randomUUID().toString().replace("-", "");
    var result =
        gql(
            anonymous,
            "mutation($u:String!,$p:String!){registerAccount(username:$u,displayName:\"New"
                + " member\",password:$p){id recoveryKey}}",
            Map.of("u", name, "p", PASSWORD));
    assertThat(result.has("errors")).isFalse();
    UUID id = UUID.fromString(result.at("/data/registerAccount/id").asText());
    assertThat(id.version()).isEqualTo(4);
    var loggedIn = login(name.toUpperCase(), PASSWORD);
    var viewer = gql(loggedIn, "{viewer{id memberships{organizationId}}}", Map.of());
    assertThat(viewer.at("/data/viewer/id").asText()).isEqualTo(id.toString());
    assertThat(viewer.at("/data/viewer/memberships").size()).isZero();
    var credential = db.queryForMap("SELECT * FROM local_credential WHERE user_id=?", id);
    assertThat(credential.get("password_hash").toString()).startsWith("$2").doesNotContain(PASSWORD);
    assertThat(credential.get("recovery_hash")).isNotEqualTo(result.at("/data/registerAccount/recoveryKey").asText());
    assertThat(
            gql(
                    browser(),
                    "mutation($u:String!,$p:String!){"
                        + "registerAccount(username:$u,displayName:\"Other\",password:$p){id}}",
                    Map.of("u", name.toUpperCase(), "p", PASSWORD))
                .toString())
        .contains("CONFLICT");
    assertThat(gql(loggedIn, "mutation{createOrganization(name:\"My organization\"){id}}", Map.of()).has("errors"))
        .isFalse();
    assertThat(
            gql(loggedIn, "{viewer{memberships{canManage canOrganize}}}", Map.of())
                .at("/data/viewer/memberships/0/canManage")
                .asBoolean())
        .isTrue();
  }

  @Test
  void registerAccount_invalidCredentialsAndMissingCsrf_rejectsWithoutPartialUser() throws Exception {
    int before = db.queryForObject("SELECT count(*) FROM app_user", Integer.class);
    var result =
        gql(
            browser(),
            "mutation{registerAccount(username:\"bad" + " name\",displayName:\"Name\",password:\"short\"){id}}",
            Map.of());
    assertThat(result.toString()).contains("INVALID_INPUT");
    assertThat(db.queryForObject("SELECT count(*) FROM app_user", Integer.class)).isEqualTo(before);
    String query = "mutation{registerAccount(username:\"valid_name\",displayName:\"Name\",password:\"short\"){id}}";
    assertThat(gql(browser(), query, Map.of()).toString()).contains("INVALID_INPUT");
    var response =
        HttpClient.newHttpClient()
            .send(
                HttpRequest.newBuilder(URI.create(url("/graphql")))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("query", query))))
                    .build(),
                HttpResponse.BodyHandlers.ofString());
    assertThat(response.statusCode()).isEqualTo(403);
  }

  @Test
  void login_ServletSessionLost_RestoresBrowserUntilExplicitLogout() throws Exception {
    var person = person();
    var client = person.browser().client();
    var store = ((CookieManager) client.cookieHandler().orElseThrow()).getCookieStore();
    var cookie = store.getCookies().stream().filter(c -> c.getName().equals("RB_SIGN_IN")).findFirst().orElseThrow();
    assertThat(cookie.isHttpOnly()).isTrue();
    assertThat(cookie.getMaxAge()).isPositive();
    var copy = (HttpCookie) cookie.clone();
    db.update(
        "update browser_sign_in set signed_in_at = now() - interval '2 days', "
            + "renewed_at = now() - interval '2 days' where user_id = ?",
        person.id());
    store.removeAll();
    store.add(URI.create(url("/")), cookie);
    var restored = new Browser(client, csrf(client));
    assertThat(gql(restored, "{viewer{id}}", Map.of()).at("/data/viewer/id").asText())
        .isEqualTo(person.id().toString());
    assertThat(
            db.queryForObject(
                "select renewed_at > signed_in_at + interval '1 day' " + "from browser_sign_in where user_id = ?",
                Boolean.class,
                person.id()))
        .isTrue();
    var disconnect =
        client.send(
            HttpRequest.newBuilder(URI.create(url("/auth/social/disconnect")))
                .header("X-CSRF-TOKEN", restored.csrf())
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("id=" + UUID.randomUUID()))
                .build(),
            HttpResponse.BodyHandlers.discarding());
    assertThat(disconnect.statusCode()).isEqualTo(401);
    var logout =
        client.send(
            HttpRequest.newBuilder(URI.create(url("/auth/logout")))
                .header("X-CSRF-TOKEN", restored.csrf())
                .POST(HttpRequest.BodyPublishers.noBody())
                .build(),
            HttpResponse.BodyHandlers.discarding());
    assertThat(logout.statusCode()).isEqualTo(204);
    assertThat(store.getCookies()).noneMatch(c -> c.getName().equals("RB_SIGN_IN"));
    store.add(URI.create(url("/")), copy);
    assertThat(gql(new Browser(client, csrf(client)), "{viewer{id}}", Map.of()).toString()).contains("UNAUTHENTICATED");
  }

  @Test
  void recoverAccount_validKey_rotatesKeyAndInvalidatesSessionsAndTokens() throws Exception {
    Person person = person();
    UUID org = organization(person);
    tokens.create(person.actor(), org, "Synthetic token", true);
    var reset = recover(browser(), person, person.recoveryKey());
    assertThat(reset.has("errors")).isFalse();
    String replacement = reset.at("/data/recoverAccount").asText();
    assertThat(replacement).hasSize(43).isNotEqualTo(person.recoveryKey());
    assertThat(gql(person.browser(), "{viewer{id}}", Map.of()).toString()).contains("UNAUTHENTICATED");
    assertThat(
            db.queryForObject(
                "SELECT count(*) FROM agent_token WHERE user_id=? AND NOT revoked", Integer.class, person.id()))
        .isZero();
    assertThat(loginStatus(browser(), person.username(), PASSWORD)).isEqualTo(401);
    assertThat(gql(login(person.username(), NEW_PASSWORD), "{viewer{id}}", Map.of()).at("/data/viewer/id").asText())
        .isEqualTo(person.id().toString());
    assertThat(recover(browser(), person, person.recoveryKey()).toString()).contains("FORBIDDEN");
  }

  @Test
  void recoverAccount_concurrentSameKey_allowsOnlyOneReset() throws Exception {
    Person person = registeredPerson();
    Browser first = browser(), second = browser();
    var results =
        race(() -> recover(first, person, person.recoveryKey()), () -> recover(second, person, person.recoveryKey()));
    assertSingleWinner(results, "recoverAccount", "FORBIDDEN");
  }

  @Test
  void changePassword_wrongThenCorrectPassword_requiresProofAndInvalidatesOldSession() throws Exception {
    Person person = person();
    String query = "mutation($old:String!,$next:String!){changePassword(currentPassword:$old,newPassword:$next)}";
    assertThat(gql(person.browser(), query, Map.of("old", "incorrect", "next", NEW_PASSWORD)).toString())
        .contains("FORBIDDEN");
    assertThat(gql(person.browser(), query, Map.of("old", PASSWORD, "next", NEW_PASSWORD)).has("errors")).isFalse();
    assertThat(gql(person.browser(), "{viewer{id}}", Map.of()).toString()).contains("UNAUTHENTICATED");
    assertThat(loginStatus(browser(), person.username(), NEW_PASSWORD)).isEqualTo(204);
  }

  @Test
  void rotateRecoveryKey_currentPassword_replacesKeyAndPreservesAccount() throws Exception {
    Person person = person();
    var rotated =
        gql(person.browser(), "mutation($p:String!){rotateRecoveryKey(currentPassword:$p)}", Map.of("p", PASSWORD));
    assertThat(rotated.has("errors")).isFalse();
    String key = rotated.at("/data/rotateRecoveryKey").asText();
    assertThat(key).hasSize(43).isNotEqualTo(person.recoveryKey());
    assertThat(gql(person.browser(), "{viewer{id}}", Map.of()).at("/data/viewer/id").asText())
        .isEqualTo(person.id().toString());
    assertThat(recover(browser(), person, person.recoveryKey()).toString()).contains("FORBIDDEN");
    assertThat(recover(browser(), person, key).has("errors")).isFalse();
  }

  @Test
  void accountLimits_repeatedInvalidRequestsAndDisabledAccounts_rejectBeforeWriting() {
    var limited = new Accounts(data, TestPasswords.ENCODER, true, 1, 10, false, Optional.empty());
    assertThatThrownBy(() -> limited.register("bad name", "Name", PASSWORD, "same-address"))
        .hasMessageContaining("Username");
    assertThatThrownBy(() -> limited.register("valid_name", "Name", PASSWORD, "same-address"))
        .hasMessageContaining("Too many");
    assertThatThrownBy(() -> limited.requestVerification(null, "first@example.test", "same-address"))
        .hasMessageContaining("Email recovery is disabled");
    assertThatThrownBy(() -> limited.recover("valid_name", null, PASSWORD, "same-address"))
        .hasMessageContaining("Invalid username or recovery key");
    assertThatThrownBy(() -> limited.requestReset("valid_name", "same-address")).hasMessageContaining("Too many");
    var disabled = new Accounts(data, TestPasswords.ENCODER, false, 10, 10, false, Optional.empty());
    assertThatThrownBy(() -> disabled.register("valid_name", "Name", PASSWORD, "address"))
        .hasMessageContaining("disabled");
    assertThatThrownBy(() ->
            accounts.register(
                "utf8_" + UUID.randomUUID().toString().replace("-", ""), "Name", "😀".repeat(19), "boundary"))
        .hasMessageContaining("too long");
  }

  @Test
  void acceptInvitation_ConcurrentGroupMembers_GrantsOnlyVolunteerAccessOncePerMember() throws Exception {
    var owner = registeredPerson();
    var first = person();
    var second = person();
    var org = organization(owner);
    var grant = organizations.createShareLink(owner.actor(), org, null, null);
    assertThat(grant.invitation().expiresAt()).isNull();
    assertThat(grant.invitation().reusable()).isTrue();
    assertThat(organizations.invitations(owner.actor(), org, 25, 0)).isEmpty();
    assertThat(organizations.preview(first.actor(), grant.token()).organizationId()).isEqualTo(org);
    assertThat(access.member(first.actor(), org)).isFalse();
    var results = race(() -> accept(first.browser(), grant.token()), () -> accept(second.browser(), grant.token()));
    assertThat(results)
        .allSatisfy(result -> assertThat(result.at("/data/acceptInvitation/id").asText()).isEqualTo(org.toString()));
    for (var member : List.of(first, second)) {
      organizations.accept(member.actor(), grant.token());
      assertThat(access.member(member.actor(), org)).isTrue();
      assertThat(access.organizer(member.actor(), org)).isFalse();
    }
    organizations.accept(owner.actor(), grant.token());
    assertThat(organizations.ownership(owner.actor(), org).viewerIsOwner()).isTrue();
    assertThat(organizations.audit(owner.actor(), org, 25, 0))
        .filteredOn(entry -> entry.action().equals("ORGANIZATION_LINK_ACCEPTED"))
        .hasSize(2);
    assertThat(organizations.shareLink(owner.actor(), org).status()).isEqualTo("AVAILABLE");
    assertThatThrownBy(() -> organizations.shareLink(first.actor(), org)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> organizations.createShareLink(first.actor(), org, 7, null))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> organizations.createShareLink(new Actor(owner.id(), org, true, true), org, 7, null))
        .isInstanceOf(DomainException.class);
  }

  @Test
  void membership_RemovedMember_CannotRejoinThroughAlreadyDistributedGroupLink() {
    var owner = registeredPerson();
    var volunteer = registeredPerson();
    var org = organization(owner);
    var link = organizations.createShareLink(owner.actor(), org, 7, null);
    organizations.accept(volunteer.actor(), organizations.invite(owner.actor(), org, false, false, null).token());
    organizations.membership(owner.actor(), org, volunteer.id(), false, false, true);
    assertThatThrownBy(() -> organizations.preview(volunteer.actor(), link.token()))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> organizations.accept(volunteer.actor(), link.token())).isInstanceOf(DomainException.class);
    var next = organizations.createShareLink(owner.actor(), org, null, link.invitation().id());
    organizations.accept(volunteer.actor(), next.token());
    organizations.membership(owner.actor(), org, volunteer.id(), false, false, true);
    assertThatThrownBy(() -> organizations.accept(volunteer.actor(), next.token())).isInstanceOf(DomainException.class);
    assertThat(access.member(volunteer.actor(), org)).isFalse();
  }

  @Test
  void createShareLink_ConcurrentReplacement_RejectsStaleChangesAndKeepsExistingMembers() throws Exception {
    var owner = registeredPerson();
    var member = registeredPerson();
    var org = organization(owner);
    var first = organizations.createShareLink(owner.actor(), org, 1, null);
    organizations.accept(member.actor(), first.token());
    var id = first.invitation().id();
    var results =
        race(
            () -> attempt("CONFLICT", () -> organizations.createShareLink(owner.actor(), org, 7, id)),
            () -> attempt("CONFLICT", () -> organizations.createShareLink(owner.actor(), org, 30, id)));
    assertThat(results).containsExactlyInAnyOrder(true, false);
    assertThatThrownBy(() -> organizations.accept(member.actor(), first.token())).isInstanceOf(DomainException.class);
    var current = organizations.shareLink(owner.actor(), org);
    assertThat(current.id()).isNotEqualTo(id);
    organizations.revoke(owner.actor(), org, current.id());
    assertThat(organizations.shareLink(owner.actor(), org)).isNull();
    assertThat(access.member(member.actor(), org)).isTrue();
  }

  @Test
  void createShareLink_ExpiryOrLossOfAuthority_RequiresFreshLink() {
    var owner = registeredPerson();
    var manager = registeredPerson();
    var volunteer = registeredPerson();
    var org = organization(owner);
    organizations.accept(manager.actor(), organizations.invite(owner.actor(), org, true, false, null).token());
    for (int days : List.of(0, 366)) {
      assertThatThrownBy(() -> organizations.createShareLink(owner.actor(), org, days, null))
          .isInstanceOf(DomainException.class);
    }
    var expired = organizations.createShareLink(owner.actor(), org, 365, null);
    db.update(
        "UPDATE organization_invitation SET expires_at=now()-interval '1 second' WHERE id=?",
        expired.invitation().id());
    assertThat(organizations.shareLink(owner.actor(), org).status()).isEqualTo("EXPIRED");
    assertThatThrownBy(() -> organizations.accept(volunteer.actor(), expired.token()))
        .isInstanceOf(DomainException.class);
    var replacement = organizations.createShareLink(manager.actor(), org, null, expired.invitation().id());
    organizations.membership(owner.actor(), org, manager.id(), false, false, false);
    organizations.membership(owner.actor(), org, manager.id(), true, false, false);
    assertThatThrownBy(() -> organizations.accept(volunteer.actor(), replacement.token()))
        .isInstanceOf(DomainException.class);
    assertThat(organizations.shareLink(owner.actor(), org)).isNull();
  }

  @Test
  void acceptInvitation_concurrentDifferentAccounts_consumesOnceWithoutAutomaticMembership() throws Exception {
    Person owner = registeredPerson(), a = person(), b = person();
    UUID org = organization(owner);
    assertThat(access.member(a.actor(), org)).isFalse();
    var invitation = organizations.invite(owner.actor(), org, false, false, null);
    assertThat(
            db.queryForObject(
                "SELECT token_hash FROM organization_invitation WHERE id=?",
                String.class,
                invitation.invitation().id()))
        .isNotEqualTo(invitation.token());
    assertThat(
            gql(browser(), "query($t:String!){invitation(token:$t){organizationName}}", Map.of("t", invitation.token()))
                .toString())
        .doesNotContain("Synthetic organization");
    var results = race(() -> accept(a.browser(), invitation.token()), () -> accept(b.browser(), invitation.token()));
    assertSingleWinner(results, "acceptInvitation", "NOT_FOUND");
    Person winner = results.getFirst().has("errors") ? b : a;
    Person rejected = winner == a ? b : a;
    assertThat(accept(winner.browser(), invitation.token()).has("errors")).isFalse();
    assertThat(access.organizer(winner.actor(), org)).isFalse();
    assertThat(access.member(rejected.actor(), org)).isFalse();
  }

  @Test
  void acceptInvitation_revokedExpiredOrFormerManager_rejectsWithoutGrantingAccess() throws Exception {
    Person owner = registeredPerson(), guest = person(), manager = registeredPerson();
    UUID org = organization(owner);
    var revoked = organizations.invite(owner.actor(), org, false, true, null);
    organizations.revoke(owner.actor(), org, revoked.invitation().id());
    assertThat(accept(guest.browser(), revoked.token()).toString()).contains("NOT_FOUND");
    var expired = organizations.invite(owner.actor(), org, false, true, null);
    db.update(
        "UPDATE organization_invitation SET expires_at=now()-interval '1 second' WHERE id=?",
        expired.invitation().id());
    assertThat(accept(guest.browser(), expired.token()).toString()).contains("NOT_FOUND");
    organizations.accept(manager.actor(), organizations.invite(owner.actor(), org, true, true, null).token());
    var inactive = organizations.invite(manager.actor(), org, true, true, null);
    organizations.membership(owner.actor(), org, manager.id(), false, false, false);
    assertThat(accept(guest.browser(), inactive.token()).toString()).contains("NOT_FOUND");
    organizations.membership(owner.actor(), org, manager.id(), true, true, false);
    assertThat(accept(guest.browser(), inactive.token()).toString()).contains("NOT_FOUND");
    assertThat(access.member(guest.actor(), org)).isFalse();
  }

  private JsonNode ownership(Person actor, UUID org, Person target, String action) throws Exception {
    return gql(
        actor.browser(),
        "mutation($org:ID!,$user:ID!,$action:OwnershipAction!){"
            + "changeOwnership(organizationId:$org,userId:$user,action:$action)}",
        Map.of("org", org, "user", target.id(), "action", action));
  }

  @Test
  void changeOwnership_EqualOwners_CanReplaceCreatorAndTransferBack() throws Exception {
    var creator = person();
    var backup = person();
    var org = organization(creator);
    organizations.accept(backup.actor(), organizations.invite(creator.actor(), org, true, false, null).token());
    assertThat(ownership(creator, org, backup, "ADD").has("errors")).isFalse();
    assertThat(organizations.ownership(backup.actor(), org).ownerCount()).isEqualTo(2);
    assertThatThrownBy(() -> organizations.membership(creator.actor(), org, backup.id(), false, false, true))
        .isInstanceOf(DomainException.class);
    assertThat(ownership(backup, org, creator, "REMOVE").has("errors")).isFalse();
    assertThat(organizations.ownership(creator.actor(), org).viewerIsOwner()).isFalse();
    assertThat(ownership(creator, org, creator, "ADD").toString()).contains("FORBIDDEN");
    assertThat(ownership(backup, org, creator, "TRANSFER").has("errors")).isFalse();
    assertThat(organizations.ownership(creator.actor(), org)).isEqualTo(new Organizations.Ownership(true, 1));
    assertThat(organizations.ownership(backup.actor(), org).viewerIsOwner()).isFalse();
    assertThat(organizations.audit(creator.actor(), org, 25, 0))
        .extracting(Organizations.AuditEntry::action)
        .containsOnlyOnce("ORGANIZATION_CREATED")
        .contains("OWNER_ADDED", "OWNER_REMOVED");
  }

  @Test
  void changeOwnership_UnauthorizedOrStaleSession_LeavesOwnerInPlace() throws Exception {
    var creator = person();
    var member = person();
    var org = organization(creator);
    organizations.accept(member.actor(), organizations.invite(creator.actor(), org, false, false, null).token());
    assertThat(ownership(creator, org, member, "TRANSFER").toString()).contains("CONFLICT");
    organizations.membership(creator.actor(), org, member.id(), true, false, false);
    assertThatThrownBy(() -> organizations.membership(member.actor(), org, creator.id(), false, false, false))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() ->
            organizations.changeOwnership(
                new Actor(creator.id(), org, true, true), "", org, member.id(), Organizations.OwnershipAction.ADD))
        .isInstanceOf(DomainException.class);
    db.update("UPDATE browser_sign_in SET signed_in_at=now()-interval '10 minutes' WHERE user_id=?", creator.id());
    assertThat(ownership(creator, org, member, "ADD").toString()).contains("UNAUTHENTICATED");
    assertThat(organizations.ownership(creator.actor(), org)).isEqualTo(new Organizations.Ownership(true, 1));
  }

  @Test
  void changeOwnership_ConcurrentResignations_PreservesOneOwner() throws Exception {
    var first = person();
    var second = person();
    var org = organization(first);
    organizations.accept(second.actor(), organizations.invite(first.actor(), org, true, false, null).token());
    assertThat(ownership(first, org, second, "ADD").has("errors")).isFalse();
    assertSingleWinner(
        race(() -> ownership(first, org, first, "REMOVE"), () -> ownership(second, org, second, "REMOVE")),
        "changeOwnership",
        "CONFLICT");
    assertThat(organizations.ownership(first.actor(), org).ownerCount()).isOne();
    assertThat(data.memberships().countByIdOrganizationIdAndCanManageTrue(org)).isEqualTo(2);
  }

  @Test
  void membership_concurrentManagerDemotions_preservesLastManager() throws Exception {
    Person a = person(), b = person();
    UUID org = organization(a);
    organizations.accept(b.actor(), organizations.invite(a.actor(), org, true, true, null).token());
    String query =
        "mutation($org:ID!,$user:ID!){"
            + "setMembershipPermissions(organizationId:$org,userId:$user,canManage:false,canOrganize:false)}";
    var results =
        race(
            () -> gql(a.browser(), query, Map.of("org", org, "user", a.id())),
            () -> gql(b.browser(), query, Map.of("org", org, "user", b.id())));
    assertSingleWinner(results, "setMembershipPermissions", "CONFLICT");
    assertThat(
            db.queryForObject(
                "SELECT count(*) FROM membership WHERE organization_id=? AND can_manage", Integer.class, org))
        .isEqualTo(1);
  }

  @Test
  void eventGrant_oneEvent_doesNotGrantOrganizationOrOtherEventManagement() throws Exception {
    Person owner = registeredPerson(), guest = registeredPerson();
    UUID org = organization(owner),
        selected = event(owner, org, "Assigned event"),
        other = event(owner, org, "Other event");
    organizations.accept(guest.actor(), organizations.invite(owner.actor(), org, false, false, selected).token());
    assertThat(staffing.event(guest.actor(), selected).canManage()).isTrue();
    assertThat(staffing.events(guest.actor(), org, 25, 0).items()).extracting(e -> e.id()).containsExactly(selected);
    assertThatThrownBy(() -> staffing.event(guest.actor(), other)).hasMessageContaining("access");
    assertThatThrownBy(() -> event(guest, org, "Not authorized")).hasMessageContaining("access");
    assertThatThrownBy(() -> organizations.invite(guest.actor(), org, true, true, null)).hasMessageContaining("access");
    var e = staffing.event(guest.actor(), selected);
    assertThat(
            staffing
                .saveEvent(
                    guest.actor(),
                    new EventInput(
                        e.id(), org, "Renamed", "", "", e.eventDate(), "UTC", "PRIVATE", false, e.revision()))
                .title())
        .isEqualTo("Renamed");
    organizations.eventManager(owner.actor(), selected, guest.id(), false);
    assertThat(staffing.event(guest.actor(), selected).canManage()).isFalse();
    assertThatThrownBy(() -> staffing.coverage(guest.actor(), selected, 25, 0)).hasMessageContaining("access");
  }

  @Test
  void removeMember_existingRegistration_revokesAccessButPreservesSelfCancellation() throws Exception {
    Person owner = registeredPerson(), guest = person();
    UUID org = organization(owner);
    var membershipInvitation = organizations.invite(owner.actor(), org, false, false, null);
    organizations.accept(guest.actor(), membershipInvitation.token());
    UUID event = event(owner, org, "Staffed event");
    var e = staffing.event(owner.actor(), event);
    var job = staffing.saveJob(owner.actor(), new JobInput(null, event, "Job", "", ""));
    UUID shift =
        staffing
            .saveShift(
                owner.actor(),
                new ShiftInput(null, job.id(), e.eventDate() + "T10:00:00Z", e.eventDate() + "T11:00:00Z", 2))
            .id();
    staffing.saveEvent(
        owner.actor(),
        new EventInput(e.id(), org, e.title(), "", "", e.eventDate(), "UTC", "PRIVATE", true, e.revision()));
    var registration = staffing.signup(guest.actor(), shift, guest.id(), UUID.randomUUID(), false);
    tokens.create(guest.actor(), org, "Synthetic scoped token", true);
    organizations.membership(owner.actor(), org, guest.id(), false, false, true);
    assertThat(access.member(guest.actor(), org)).isFalse();
    assertThat(accept(guest.browser(), membershipInvitation.token()).toString()).contains("NOT_FOUND");
    assertThat(
            db.queryForObject(
                "SELECT count(*) FROM agent_token WHERE user_id=? AND NOT revoked", Integer.class, guest.id()))
        .isZero();
    assertThat(staffing.myRegistrations(guest.actor(), 25, 0)).hasSize(1);
    assertThat(staffing.cancel(guest.actor(), registration.id(), false).status()).isEqualTo("CANCELLED");
    assertThatThrownBy(() -> staffing.signup(guest.actor(), shift, guest.id(), UUID.randomUUID(), false))
        .hasMessageContaining("access");
  }

  @Test
  void organizationPermissions_unrelatedUserAndAgent_cannotEscalateOrCrossScope() throws Exception {
    Person owner = registeredPerson(), other = registeredPerson();
    UUID org = organization(owner), otherOrg = organization(other);
    assertThatThrownBy(() -> organizations.invite(other.actor(), org, true, true, null)).hasMessageContaining("access");
    assertThatThrownBy(() -> organizations.audit(other.actor(), org, 25, 0)).hasMessageContaining("access");
    assertThatThrownBy(() -> organizations.create(new Actor(owner.id(), org, true, true), "Agent organization"))
        .hasMessageContaining("access");
    assertThatThrownBy(() -> organizations.invite(new Actor(owner.id(), org, true, true), org, true, true, null))
        .hasMessageContaining("access");
    assertThat(access.organizer(new Actor(owner.id(), otherOrg, true, true), org)).isFalse();
    assertThatThrownBy(() -> organizations.membership(owner.actor(), org, owner.id(), false, false, true))
        .hasMessageContaining("at least one");
    assertThat(organizations.audit(owner.actor(), org, 25, 0)).isNotEmpty();
    assertThatThrownBy(() -> organizations.invitations(owner.actor(), org, 1000, 0)).hasMessageContaining("page size");
  }

  private UUID privateEvent(Person owner, UUID org, String title, int capacity) {
    UUID id = event(owner, org, title);
    var original = staffing.event(owner.actor(), id);
    staffing.saveEvent(
        owner.actor(),
        new EventInput(
            id,
            org,
            title,
            "Private event details",
            "Private hall",
            original.eventDate(),
            "UTC",
            "PRIVATE",
            false,
            original.revision()));
    UUID job = staffing.saveJob(owner.actor(), new JobInput(null, id, "Welcome team", "", "Training required")).id();
    for (String[] times :
        List.of(new String[] {"T09:00:00Z", "T10:00:00Z"}, new String[] {"T09:30:00Z", "T10:30:00Z"})) {
      staffing.saveShift(
          owner.actor(),
          new ShiftInput(null, job, original.eventDate() + times[0], original.eventDate() + times[1], capacity));
    }
    var updated = staffing.event(owner.actor(), id);
    staffing.saveEvent(
        owner.actor(),
        new EventInput(
            id,
            org,
            title,
            updated.description(),
            updated.location(),
            updated.eventDate(),
            "UTC",
            "PRIVATE",
            true,
            updated.revision()));
    return id;
  }

  private UUID firstShift(Person owner, UUID event) {
    return staffing.event(owner.actor(), event).jobs().getFirst().shifts().getFirst().id();
  }

  private JsonNode acceptEvent(Browser browser, String token) throws Exception {
    return gql(
        browser,
        "mutation($token:String!){acceptEventInvitation(token:$token){id canManage" + " canParticipate}}",
        Map.of("token", token));
  }

  @Test
  void eventInvitation_ExternalAccount_GrantsOnlyOneEventWithoutOrganizationMembership() throws Exception {
    var owner = registeredPerson();
    var guest = person();
    var other = registeredPerson();
    UUID org = organization(owner);
    UUID event = privateEvent(owner, org, "Invited private event", 2),
        unrelated = privateEvent(owner, org, "Unrelated private event", 2);
    var invitation = eventInvitations.create(owner.actor(), event);
    assertThat(invitation.token()).hasSize(43);
    assertThat(
            db.queryForObject(
                "SELECT token_hash FROM event_invitation WHERE id=?", String.class, invitation.invitation().id()))
        .isEqualTo(SecurityConfig.digest(invitation.token()));
    var anon =
        gql(
            browser(),
            "query($token:String!){eventInvitation(token:$token){title organizationName}}",
            Map.of("token", invitation.token()));
    assertThat(anon.at("/errors/0/extensions/code").asText()).isEqualTo("UNAUTHENTICATED");
    assertThat(anon.toString()).doesNotContain("Invited private event", "Private hall");
    assertThat(eventInvitations.preview(guest.actor(), invitation.token()).title()).isEqualTo("Invited private event");
    var accepted = acceptEvent(guest.browser(), invitation.token());
    assertThat(accepted.has("errors")).isFalse();
    assertThat(accepted.at("/data/acceptEventInvitation/canParticipate").asBoolean()).isTrue();
    assertThat(accepted.at("/data/acceptEventInvitation/canManage").asBoolean()).isFalse();
    assertThat(staffing.viewer(guest.actor()).memberships()).isEmpty();
    assertThat(db.queryForObject("SELECT count(*) FROM event_manager WHERE user_id=?", Integer.class, guest.id()))
        .isZero();
    assertThat(eventInvitations.accept(guest.actor(), invitation.token()).id()).isEqualTo(event);
    assertThatThrownBy(() -> eventInvitations.accept(other.actor(), invitation.token()))
        .isInstanceOf(DomainException.class);
    assertThat(staffing.invitedEvents(guest.actor(), 12, 0).items()).extracting(e -> e.id()).containsExactly(event);
    assertThatThrownBy(() -> staffing.event(guest.actor(), unrelated)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> staffing.events(guest.actor(), org, 12, 0)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> staffing.coverage(guest.actor(), event, 25, 0)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> staffing.members(guest.actor(), org, 25, 0)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> eventInvitations.create(guest.actor(), event)).isInstanceOf(DomainException.class);
    assertThat(staffing.assignmentCandidates(owner.actor(), event, 100, 0))
        .extracting(p -> p.id())
        .contains(guest.id(), owner.id());
    assertThat(staffing.assignmentCandidates(owner.actor(), unrelated, 100, 0))
        .extracting(p -> p.id())
        .doesNotContain(guest.id());
  }

  @Test
  void signup_InvitedAttendees_EnforcesCapacityOverlapAndRetryReceipts() throws Exception {
    var owner = registeredPerson();
    var first = registeredPerson();
    var second = registeredPerson();
    UUID org = organization(owner), event = privateEvent(owner, org, "Capacity test", 1);
    for (var user : List.of(first, second)) {
      eventInvitations.accept(user.actor(), eventInvitations.create(owner.actor(), event).token());
    }
    var shifts = staffing.event(owner.actor(), event).jobs().getFirst().shifts();
    UUID request = UUID.randomUUID();
    var booked = staffing.signup(first.actor(), shifts.getFirst().id(), first.id(), request, false);
    assertThat(staffing.signup(first.actor(), shifts.getFirst().id(), first.id(), request, false).id())
        .isEqualTo(booked.id());
    assertThatThrownBy(
            () -> staffing.signup(second.actor(), shifts.getFirst().id(), second.id(), UUID.randomUUID(), false))
        .isInstanceOf(DomainException.class)
        .hasMessageContaining("full");
    assertThatThrownBy(
            () -> staffing.signup(first.actor(), shifts.getLast().id(), first.id(), UUID.randomUUID(), false))
        .isInstanceOf(DomainException.class)
        .hasMessageContaining("already have a shift");
    var assigned = staffing.signup(owner.actor(), shifts.getLast().id(), second.id(), UUID.randomUUID(), true);
    assertThat(assigned.status()).isEqualTo("CONFIRMED");
  }

  @Test
  void removeEventAttendee_ExistingBooking_BlocksNewSignupWithoutDeletingHistory() throws Exception {
    var owner = registeredPerson();
    var guest = registeredPerson();
    UUID org = organization(owner), event = privateEvent(owner, org, "Revocable attendee", 2);
    var invitation = eventInvitations.create(owner.actor(), event);
    eventInvitations.accept(guest.actor(), invitation.token());
    var booked = staffing.signup(guest.actor(), firstShift(owner, event), guest.id(), UUID.randomUUID(), false);
    eventInvitations.remove(owner.actor(), event, guest.id());
    assertThat(staffing.event(guest.actor(), event).canParticipate()).isFalse();
    assertThat(staffing.invitedEvents(guest.actor(), 12, 0).total()).isZero();
    assertThat(staffing.coverage(owner.actor(), event, 25, 0)).hasSize(1);
    assertThatThrownBy(() -> eventInvitations.accept(guest.actor(), invitation.token()))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> staffing.signup(guest.actor(), booked.shift().id(), guest.id(), UUID.randomUUID(), false))
        .isInstanceOf(DomainException.class);
    assertThat(staffing.cancel(guest.actor(), booked.id(), false).status()).isEqualTo("CANCELLED");
    assertThat(staffing.myRegistrations(guest.actor(), 25, 0)).hasSize(1);
    assertThat(staffing.event(guest.actor(), event).canParticipate()).isFalse();
  }

  @Test
  void eventInvitation_ExpiredRevokedHiddenOrClosed_RespectsVisibilityAndSignupState() throws Exception {
    var owner = registeredPerson();
    var guest = registeredPerson();
    UUID org = organization(owner), event = privateEvent(owner, org, "Invitation state", 2);
    var revoked = eventInvitations.create(owner.actor(), event);
    eventInvitations.revoke(owner.actor(), event, revoked.invitation().id());
    assertThatThrownBy(() -> eventInvitations.accept(guest.actor(), revoked.token()))
        .isInstanceOf(DomainException.class);
    var expired = eventInvitations.create(owner.actor(), event);
    db.update("UPDATE event_invitation SET expires_at=now()-interval '1 second' WHERE id=?", expired.invitation().id());
    assertThatThrownBy(() -> eventInvitations.preview(guest.actor(), expired.token()))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> eventInvitations.accept(guest.actor(), expired.token()))
        .isInstanceOf(DomainException.class);
    var hidden = eventInvitations.create(owner.actor(), event);
    db.update("UPDATE event SET visibility='HIDDEN',signup_open=false WHERE id=?", event);
    assertThatThrownBy(() -> eventInvitations.create(owner.actor(), event)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> eventInvitations.preview(guest.actor(), hidden.token()))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> eventInvitations.accept(guest.actor(), hidden.token()))
        .isInstanceOf(DomainException.class);
    db.update("UPDATE event SET visibility='PRIVATE' WHERE id=?", event);
    eventInvitations.accept(guest.actor(), hidden.token());
    assertThat(staffing.event(guest.actor(), event).signupOpen()).isFalse();
    assertThatThrownBy(
            () -> staffing.signup(guest.actor(), firstShift(owner, event), guest.id(), UUID.randomUUID(), false))
        .isInstanceOf(DomainException.class)
        .hasMessageContaining("closed");
    db.update("UPDATE event SET visibility='HIDDEN' WHERE id=?", event);
    assertThat(staffing.invitedEvents(guest.actor(), 12, 0).total()).isZero();
    assertThatThrownBy(() -> staffing.event(guest.actor(), event)).isInstanceOf(DomainException.class);
  }

  @Test
  void eventInvitation_IssuerAuthorityRemovedThenRestored_DoesNotRevivePendingLinks() throws Exception {
    var owner = registeredPerson();
    var manager = registeredPerson();
    var guest = registeredPerson();
    UUID org = organization(owner), event = privateEvent(owner, org, "Scoped manager", 2);
    organizations.accept(manager.actor(), organizations.invite(owner.actor(), org, false, false, event).token());
    var invitation = eventInvitations.create(manager.actor(), event);
    organizations.eventManager(owner.actor(), event, manager.id(), false);
    organizations.eventManager(owner.actor(), event, manager.id(), true);
    assertThatThrownBy(() -> eventInvitations.accept(guest.actor(), invitation.token()))
        .isInstanceOf(DomainException.class);
    assertThat(
            db.queryForObject(
                "SELECT revoked FROM event_invitation WHERE id=?", Boolean.class, invitation.invitation().id()))
        .isTrue();
    var accepted = eventInvitations.create(manager.actor(), event);
    eventInvitations.accept(guest.actor(), accepted.token());
    var unused = eventInvitations.create(manager.actor(), event);
    organizations.membership(owner.actor(), org, manager.id(), false, false, true);
    assertThatThrownBy(() -> eventInvitations.preview(guest.actor(), unused.token()))
        .isInstanceOf(DomainException.class);
    assertThat(staffing.event(guest.actor(), event).canParticipate()).isTrue();
  }

  @Test
  void eventInvitation_OrganizationOrganizerDemoted_RegrantDoesNotResurrectInvitation() throws Exception {
    var owner = registeredPerson();
    var manager = registeredPerson();
    var guest = registeredPerson();
    UUID org = organization(owner), event = privateEvent(owner, org, "Organizer permissions", 2);
    organizations.accept(manager.actor(), organizations.invite(owner.actor(), org, false, true, null).token());
    var invitation = eventInvitations.create(manager.actor(), event);
    organizations.membership(owner.actor(), org, manager.id(), false, false, false);
    organizations.membership(owner.actor(), org, manager.id(), false, true, false);
    assertThatThrownBy(() -> eventInvitations.accept(guest.actor(), invitation.token()))
        .isInstanceOf(DomainException.class);
  }

  @Test
  void eventInvitation_ExistingMember_DoesNotCreateIndependentAttendeeGrant() throws Exception {
    var owner = registeredPerson();
    var member = registeredPerson();
    UUID org = organization(owner), event = privateEvent(owner, org, "Existing membership", 2);
    organizations.accept(member.actor(), organizations.invite(owner.actor(), org, false, false, null).token());
    var invitation = eventInvitations.create(owner.actor(), event);
    eventInvitations.accept(member.actor(), invitation.token());
    assertThat(eventInvitations.attendees(owner.actor(), event, 25, 0)).isEmpty();
    organizations.membership(owner.actor(), org, member.id(), false, false, true);
    assertThatThrownBy(() -> eventInvitations.accept(member.actor(), invitation.token()))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> staffing.event(member.actor(), event)).isInstanceOf(DomainException.class);
  }

  @Test
  void acceptEventInvitation_ConcurrentAccounts_OnlyOneAccountReceivesGrant() throws Exception {
    var owner = registeredPerson();
    var one = registeredPerson();
    var two = registeredPerson();
    UUID org = organization(owner), event = privateEvent(owner, org, "Single use", 2);
    var invitation = eventInvitations.create(owner.actor(), event);
    assertThat(
            race(
                () -> attempt("NOT_FOUND", () -> eventInvitations.accept(one.actor(), invitation.token())),
                () -> attempt("NOT_FOUND", () -> eventInvitations.accept(two.actor(), invitation.token()))))
        .containsExactlyInAnyOrder(true, false);
    assertThat(db.queryForObject("SELECT count(*) FROM event_attendee WHERE event_id=?", Integer.class, event))
        .isEqualTo(1);
  }

  @Test
  void acceptEventInvitation_ConcurrentAuthorityLoss_SerializesGrantWithPermissionChange() throws Exception {
    var owner = registeredPerson();
    var manager = registeredPerson();
    var guest = registeredPerson();
    UUID org = organization(owner), event = privateEvent(owner, org, "Permission race", 2);
    organizations.accept(manager.actor(), organizations.invite(owner.actor(), org, false, false, event).token());
    var invitation = eventInvitations.create(manager.actor(), event);
    var result =
        race(
            () -> attempt("NOT_FOUND", () -> eventInvitations.accept(guest.actor(), invitation.token())),
            () -> organizations.eventManager(owner.actor(), event, manager.id(), false));
    assertThat(result.getLast()).isTrue();
    assertThat(staffing.invitedEvents(guest.actor(), 12, 0).total()).isEqualTo(result.getFirst() ? 1 : 0);
    assertThatThrownBy(() -> eventInvitations.accept(owner.actor(), invitation.token()))
        .isInstanceOf(DomainException.class);
  }

  @Test
  void removeEventAttendee_ConcurrentSignup_SerializesAccessButPreservesCompletedBooking() throws Exception {
    var owner = registeredPerson();
    var guest = registeredPerson();
    UUID org = organization(owner), event = privateEvent(owner, org, "Signup removal race", 2);
    eventInvitations.accept(guest.actor(), eventInvitations.create(owner.actor(), event).token());
    UUID shift = firstShift(owner, event);
    var result =
        race(
            () ->
                attempt("FORBIDDEN", () -> staffing.signup(guest.actor(), shift, guest.id(), UUID.randomUUID(), false)),
            () -> eventInvitations.remove(owner.actor(), event, guest.id()));
    assertThat(result.getLast()).isTrue();
    assertThat(staffing.myRegistrations(guest.actor(), 25, 0)).hasSize(result.getFirst() ? 1 : 0);
    assertThat(staffing.invitedEvents(guest.actor(), 12, 0).total()).isZero();
    assertThatThrownBy(() -> staffing.signup(guest.actor(), shift, guest.id(), UUID.randomUUID(), false))
        .isInstanceOf(DomainException.class);
  }

  @Test
  void eventInvitation_AgentsAndInvalidPaging_CannotAdministerTransferableAccess() throws Exception {
    var owner = person();
    var guest = registeredPerson();
    UUID org = organization(owner), event = privateEvent(owner, org, "Agent boundaries", 2);
    var invitation = eventInvitations.create(owner.actor(), event);
    Actor agent = new Actor(owner.id(), org, true, true);
    assertThatThrownBy(() -> eventInvitations.create(agent, event)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> eventInvitations.preview(agent, invitation.token())).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> eventInvitations.accept(agent, invitation.token())).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> eventInvitations.list(agent, event, 25, 0)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> eventInvitations.revoke(agent, event, invitation.invitation().id()))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> eventInvitations.remove(agent, event, guest.id())).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> eventInvitations.list(owner.actor(), event, 0, 0)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> staffing.invitedEvents(guest.actor(), 12, 10001)).isInstanceOf(DomainException.class);
    eventInvitations.accept(guest.actor(), invitation.token());
    assertThatThrownBy(() -> staffing.event(new Actor(guest.id(), UUID.randomUUID(), true, true), event))
        .isInstanceOf(DomainException.class);
    assertThat(
            gql(owner.browser(), "query($id:ID!){eventInvitations(eventId:$id){token}}", Map.of("id", event.toString()))
                .has("errors"))
        .isTrue();
  }

  @Test
  void registerAccount_ConfiguredLength_ValidatesUnicodeAndUtf8Bounds() throws Exception {
    assertThat(
            gql(browser(), "{appInfo{minimumPasswordLength}}", Map.of())
                .at("/data/appInfo/minimumPasswordLength")
                .asInt())
        .isEqualTo(10);
    assertThatThrownBy(() -> accounts.register("short_unicode", "Example", "😀".repeat(9), "test"))
        .hasMessageContaining("10 characters");
    accounts.register("ten_unicode", "Example", "😀".repeat(10), "test");
    accounts.register("full_utf8", "Example", "é".repeat(36), "test");
    assertThatThrownBy(() -> accounts.register("long_unicode", "Example", "é".repeat(37), "test"))
        .hasMessageContaining("too long");
    var custom = new Accounts(data, TestPasswords.ENCODER, true, 10, 12, false, Optional.empty());
    assertThatThrownBy(() -> custom.register("custom_length", "Example", "a".repeat(11), "test"))
        .hasMessageContaining("12 characters");
  }

  @Test
  void createAgentToken_SessionResolvedBeforePasswordReset_RejectsStaleIssuance() throws Exception {
    var person = registeredPerson();
    var org = organization(person);
    var prior = new Actor(person.id(), null, false, true, 0);
    var token = tokens.create(prior, org, "Before recovery", true);
    accounts.recover(person.username(), person.recoveryKey(), NEW_PASSWORD, "test");
    assertThat(tokens.authenticate(token.token())).isNull();
    assertThatThrownBy(() -> tokens.create(prior, org, "Late", true)).hasMessageContaining("sign in again");
    var current = new Actor(person.id(), null, false, true, 1);
    accounts.changePassword(current, NEW_PASSWORD, PASSWORD, "test");
    assertThatThrownBy(() -> tokens.create(current, org, "Late", true)).hasMessageContaining("sign in again");
  }

  @Test
  void createAgentToken_ConcurrentFinalSlot_EnforcesQuotaAcrossOrganizations() throws Exception {
    var person = registeredPerson();
    var org = organization(person);
    var other = organization(person);
    for (int i = 0; i < 9; i++) {
      tokens.create(person.actor(), org, "Test", false);
    }
    assertThat(
            race(
                () -> attempt("LIMIT_EXCEEDED", () -> tokens.create(person.actor(), org, "Final", false)),
                () -> attempt("LIMIT_EXCEEDED", () -> tokens.create(person.actor(), other, "Final", false))))
        .containsExactlyInAnyOrder(true, false);
    assertThat(tokens.list(person.actor(), 0, 0)).hasSize(10);
  }

  @Test
  void list_OlderActiveTokenWithRevokedHistory_RemainsVisibleAndRevocable() throws Exception {
    var person = registeredPerson();
    var org = organization(person);
    var active = tokens.create(person.actor(), org, "Same name", false);
    db.update(
        "INSERT INTO"
            + " agent_token(id,user_id,organization_id,name,token_hash,write_enabled,expires_at,revoked)"
            + " SELECT gen_random_uuid(),?,?,'Same"
            + " name',gen_random_uuid()::text,false,now()+interval '8 days',true FROM"
            + " generate_series(1,102)",
        person.id(),
        org);
    var page = tokens.list(person.actor(), 0, 25);
    assertThat(page).hasSize(26);
    assertThat(page.getFirst()).isEqualTo(active.details());
    assertThat(tokens.list(person.actor(), 100, 25)).hasSize(3);
    tokens.revoke(person.actor(), active.details().id());
    assertThat(tokens.list(person.actor(), 0, 0)).isEmpty();
  }

  @Test
  void createAgentToken_ConcurrentRemovalAndRejoin_DoesNotReactivateToken() throws Exception {
    var owner = registeredPerson();
    var member = registeredPerson();
    var org = organization(owner);
    organizations.accept(member.actor(), organizations.invite(owner.actor(), org, false, false, null).token());
    var outcome =
        race(
            () -> attempt("FORBIDDEN", () -> tokens.create(member.actor(), org, "Concurrent token", true)),
            () -> organizations.membership(owner.actor(), org, member.id(), false, false, true));
    assertThat(outcome.getLast()).isTrue();
    organizations.accept(member.actor(), organizations.invite(owner.actor(), org, false, false, null).token());
    assertThat(tokens.list(member.actor(), 0, 0)).isEmpty();
  }

  @Test
  void members_OrganizationManagementImplied_ShowsIndependentGrants() throws Exception {
    var owner = registeredPerson();
    var member = registeredPerson();
    var org = organization(owner);
    var id = event(owner, org, "Example");
    organizations.accept(member.actor(), organizations.invite(owner.actor(), org, true, false, null).token());
    organizations.eventManager(owner.actor(), id, member.id(), true);
    var person =
        staffing.members(owner.actor(), org, 25, 0).stream()
            .filter(row -> row.id().equals(member.id()))
            .findFirst()
            .orElseThrow();
    assertThat(person.canOrganize()).isTrue();
    assertThat(person.directOrganizer()).isFalse();
    assertThat(person.eventGrantCount()).isOne();
    assertThat(person.reference()).isEqualTo(staffing.viewer(member.actor()).memberships().getFirst().reference());
    organizations.membership(owner.actor(), org, member.id(), false, false, false);
    assertThat(access.organizer(member.actor(), org)).isFalse();
    assertThat(access.manageEvent(member.actor(), id, org)).isTrue();
  }

  @Test
  void authenticate_ExpiredKeyAlongsideNeverKey_RejectsOnlyExpiredKey() throws Exception {
    var owner = registeredPerson();
    var org = organization(owner);
    var finite = tokens.create(owner.actor(), org, "Finite", false, 7);
    var permanent = tokens.create(owner.actor(), org, "Never", false, null);
    db.update("UPDATE agent_token SET expires_at=now() WHERE id=?", finite.details().id());
    assertThat(tokens.authenticate(finite.token())).isNull();
    assertThat(tokens.authenticate(permanent.token())).isNotNull();
    var page = tokens.list(owner.actor(), 0, 1);
    assertThat(page).extracting("id").containsExactly(permanent.details().id(), finite.details().id());
    assertThat(page.getLast().expired()).isTrue();
  }

  @Test
  void createPersonalToken_NeverDefault_ListsAuthenticatesAndRevokesKey() throws Exception {
    var owner = person();
    var result =
        gql(
            owner.browser(),
            """
            mutation {
              createPersonalToken(name:"Default") { token details { id expiresAt expired } }
              explicit: createPersonalToken(name:"Explicit", expiresInDays:null) { details { expiresAt } }
              finite: createPersonalToken(name:"Finite", expiresInDays:30) { details { expiresAt } }
            }
            """,
            Map.of());
    var grant = result.at("/data/createPersonalToken");
    assertThat(grant.at("/details/expiresAt").isNull()).isTrue();
    assertThat(grant.at("/details/expired").booleanValue()).isFalse();
    assertThat(result.at("/data/explicit/details/expiresAt").isNull()).isTrue();
    assertThat(result.at("/data/finite/details/expiresAt").isString()).isTrue();
    String raw = grant.get("token").asText();
    assertThat(tokens.authenticate(raw)).isNotNull();
    assertThat(tokens.list(owner.actor(), 0, 0)).hasSize(3);
    tokens.revoke(owner.actor(), UUID.fromString(grant.at("/details/id").asText()));
    assertThat(tokens.authenticate(raw)).isNull();
    assertThat(tokens.list(owner.actor(), 0, 0)).hasSize(2);
    assertThat(tokens.list(owner.actor(), 0, 1).getLast().revoked()).isTrue();
  }

  @Test
  void createPersonalToken_OrganizerOwner_OnlyVolunteerOperationsAllowed() throws Exception {
    var owner = registeredPerson();
    var read = tokens.create(owner.actor(), null, "Planner", false, 30);
    assertThat(read.details().organizationId()).isNull();
    assertThatThrownBy(() -> tokens.create(owner.actor(), null, "Too long", false, 365))
        .isInstanceOf(DomainException.class);
    var agent = tokens.authenticate(read.token());
    assertThat(agent.personalKey()).isTrue();
    assertThat(tokens.list(owner.actor(), 0, 0).getFirst().lastUsedAt()).isNotNull();
    UUID org = organization(owner);
    UUID event = privateEvent(owner, org, "Private", 2), shift = firstShift(owner, event);
    assertThat(staffing.event(agent, event).canManage()).isFalse();
    assertThatThrownBy(() -> staffing.signup(agent, shift, owner.id(), UUID.randomUUID(), false))
        .isInstanceOf(DomainException.class);
    var write = tokens.create(owner.actor(), null, "Scheduling", true, 7);
    var actor = tokens.authenticate(write.token());
    assertThatThrownBy(() -> staffing.members(actor, org, 10, 0)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> staffing.coverage(actor, event, 10, 0)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> staffing.signup(actor, shift, owner.id(), UUID.randomUUID(), true))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> tokens.create(actor, org, "Nested", true)).isInstanceOf(DomainException.class);
    var booking = staffing.signup(actor, shift, owner.id(), UUID.randomUUID(), false);
    staffing.cancel(actor, booking.id(), false);
    tokens.revoke(owner.actor(), write.details().id());
    assertThat(tokens.authenticate(write.token())).isNull();
  }

  @Test
  void addEventDates_OrganizerKey_CopiesStructureAndGroupsOnlyVisibleDates() throws Exception {
    var owner = registeredPerson();
    var invited = registeredPerson();
    var org = organization(owner);
    var id = privateEvent(owner, org, "Concessions", 4);
    var original = staffing.event(owner.actor(), id);
    var date = LocalDate.parse(original.eventDate());
    var days = List.of(date.plusDays(7).toString(), date.plusDays(14).toString());
    var organizer = tokens.authenticate(tokens.create(owner.actor(), org, "Planner", true).token());
    var personal = tokens.authenticate(tokens.create(owner.actor(), null, "Volunteer", true).token());
    assertThatThrownBy(() -> staffing.addEventDates(personal, id, original.revision(), days))
        .isInstanceOf(DomainException.class);
    staffing.signup(owner.actor(), firstShift(owner, id), owner.id(), UUID.randomUUID(), false);
    eventInvitations.accept(invited.actor(), eventInvitations.create(owner.actor(), id).token());
    var copies = staffing.addEventDates(organizer, id, original.revision(), days);
    assertThat(copies)
        .hasSize(2)
        .allSatisfy(copy -> {
          assertThat(copy.seriesId()).isEqualTo(original.seriesId());
          assertThat(copy.visibility()).isEqualTo("HIDDEN");
          assertThat(copy.signupOpen()).isFalse();
          assertThat(copy.discoverable()).isFalse();
          var shift = copy.jobs().getFirst().shifts().getFirst();
          assertThat(shift.startsAt()).isEqualTo(copy.eventDate() + "T09:00:00Z");
          assertThat(shift.capacity()).isEqualTo(4);
          assertThat(shift.filled()).isZero();
        });
    event(owner, org, "Winter Concert");
    var groups = staffing.events(organizer, org, 1, 0, false, true, null);
    assertThat(groups.total()).isEqualTo(2);
    assertThat(groups.items()).hasSize(1);
    assertThat(staffing.events(organizer, org, 12, 0, false, true, original.seriesId()).series().getFirst().dates())
        .isEqualTo(3);
    assertThat(staffing.events(personal, org, 12, 0, false, true, null).series().getFirst().dates()).isOne();
    assertThat(staffing.invitedEvents(invited.actor(), 12, 0, false, true, null).series().getFirst().dates()).isOne();
    assertThatThrownBy(() -> staffing.addEventDates(organizer, id, original.revision(), days))
        .isInstanceOf(DomainException.class);
    assertThat(staffing.events(organizer, org, 12, 0, false, false, original.seriesId()).total()).isEqualTo(3);
  }

  @Test
  void addEventDates_DaylightSavingChange_KeepsWallTimesAndRejectsClockGaps() throws Exception {
    var owner = registeredPerson();
    var org = organization(owner);
    var event =
        staffing.saveEvent(
            owner.actor(),
            new EventInput(null, org, "Market", "", "", "2030-03-03", "America/Chicago", "HIDDEN", false, null));
    var job = staffing.saveJob(owner.actor(), new JobInput(null, event.id(), "Setup", "", ""));
    staffing.saveShift(
        owner.actor(), new ShiftInput(null, job.id(), "2030-03-03T08:30:00Z", "2030-03-03T09:30:00Z", 1));
    assertThatThrownBy(() ->
            staffing.addEventDates(owner.actor(), event.id(), event.revision(), List.of("2030-03-04", "2030-03-10")))
        .isInstanceOf(DomainException.class);
    assertThat(staffing.events(owner.actor(), org, 12, 0).total()).isOne();
    var copy = staffing.addEventDates(owner.actor(), event.id(), event.revision(), List.of("2030-03-17")).getFirst();
    assertThat(copy.jobs().getFirst().shifts().getFirst().startsAt()).isEqualTo("2030-03-17T07:30:00Z");
  }

  private HttpResponse<String> feed(String token) throws Exception {
    return HttpClient.newHttpClient()
        .send(
            HttpRequest.newBuilder(URI.create(url("/calendar/" + token + ".ics"))).GET().build(),
            HttpResponse.BodyHandlers.ofString());
  }

  @Test
  void download_ConfirmedShift_EscapesTextAndRestrictsAccessToOwner() {
    var owner = registeredPerson();
    var stranger = registeredPerson();
    var org = organization(owner);
    String title = "Winter, Concert; " + "音楽".repeat(23);
    var event = privateEvent(owner, org, title, 2);
    var booking = staffing.signup(owner.actor(), firstShift(owner, event), owner.id(), UUID.randomUUID(), false);
    var text = calendars.download(owner.actor(), booking.id());
    assertThat(text)
        .startsWith("BEGIN:VCALENDAR\r\nVERSION:2.0\r\n")
        .contains("UID:" + booking.id() + "@rallyboro.org", "LOCATION:Private hall", "T090000Z\r\n", "T100000Z\r\n")
        .endsWith("END:VCALENDAR\r\n")
        .doesNotContain("Synthetic member", "Private event details", owner.username());
    assertThat(text.replace("\r\n ", "")).contains("SUMMARY:Welcome team — Winter\\, Concert\\; " + "音楽".repeat(23));
    for (var line : text.split("\r\n")) {
      assertThat(line.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(75);
    }
    assertThat(calendars.download(owner.actor(), null)).isEqualTo(text);
    assertThatThrownBy(() -> calendars.download(stranger.actor(), booking.id())).isInstanceOf(DomainException.class);
    var key = tokens.authenticate(tokens.create(owner.actor(), org, "Planner", true).token());
    assertThatThrownBy(() -> calendars.download(key, null)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> calendars.subscribe(key, null)).isInstanceOf(DomainException.class);
    staffing.cancel(owner.actor(), booking.id(), false);
    assertThat(calendars.download(owner.actor(), null)).doesNotContain("BEGIN:VEVENT");
    assertThatThrownBy(() -> calendars.download(owner.actor(), booking.id())).isInstanceOf(DomainException.class);
  }

  @Test
  void subscribe_RotationCancellationAndRecovery_InvalidateOldLinksAndBookings() throws Exception {
    var owner = registeredPerson();
    var event = privateEvent(owner, organization(owner), "Winter Concert", 1);
    var booking = staffing.signup(owner.actor(), firstShift(owner, event), owner.id(), UUID.randomUUID(), false);
    var token = calendars.subscribe(owner.actor(), null);
    var id = calendars.subscription(owner.actor());
    assertThat(id).isNotNull();
    assertThat(db.queryForObject("SELECT calendar_hash FROM app_user WHERE id=?", String.class, owner.id()))
        .isEqualTo(SecurityConfig.digest(token));
    var response = feed(token);
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.headers().firstValue("Content-Type").orElseThrow()).startsWith("text/calendar");
    assertThat(response.headers().firstValue("Cache-Control").orElseThrow()).contains("no-store");
    assertThat(response.body()).contains("Winter Concert").doesNotContain(token);
    assertThatThrownBy(() -> calendars.subscribe(owner.actor(), null)).isInstanceOf(DomainException.class);
    var replacement = calendars.subscribe(owner.actor(), id);
    assertThat(feed(token).statusCode()).isEqualTo(404);
    assertThatThrownBy(() -> calendars.revoke(owner.actor(), id)).isInstanceOf(DomainException.class);
    staffing.cancel(owner.actor(), booking.id(), false);
    assertThat(feed(replacement).body()).contains("BEGIN:VCALENDAR").doesNotContain("Winter Concert");
    calendars.revoke(owner.actor(), calendars.subscription(owner.actor()));
    assertThat(feed(replacement).statusCode()).isEqualTo(404);
    var next = calendars.subscribe(owner.actor(), null);
    accounts.recover(owner.username(), owner.recoveryKey(), NEW_PASSWORD, "test");
    assertThat(feed(next).statusCode()).isEqualTo(404);
  }

  private String deletionVersion(Person person) throws Exception {
    return gql(person.browser(), "{accountDeletionPreview{version}}", Map.of())
        .at("/data/accountDeletionPreview/version")
        .asText();
  }

  private JsonNode deleteAccount(Person person, String version, String confirmation) throws Exception {
    return gql(
        person.browser(),
        "mutation($version:String!,$confirmation:String!){deleteAccount(version:$version,confirmation:$confirmation)}",
        Map.of("version", version, "confirmation", confirmation));
  }

  @Test
  void deleteAccount_Confirmed_RetiresCredentialsAndAllowsIndependentRegistration() throws Exception {
    var person = person();
    var second = login(person.username(), PASSWORD);
    var owner = registeredPerson();
    var org = organization(owner);
    organizations.accept(person.actor(), organizations.invite(owner.actor(), org, true, false, null).token());
    var invitation = organizations.invite(person.actor(), org, false, false, null);
    var link = calendars.subscribe(person.actor(), null);
    tokens.create(person.actor(), org, "Personal integration", true);
    db.update(
        "INSERT INTO external_identity(issuer,subject,user_id,link_id) VALUES ('test',?,?,?)",
        person.username(),
        person.id(),
        UUID.randomUUID());
    var version = deletionVersion(person);
    assertThat(deleteAccount(person, version, "delete").toString()).contains("INVALID_INPUT");
    assertThat(deleteAccount(person, version, "DELETE").at("/data/deleteAccount").asBoolean()).isTrue();
    assertThat(gql(second, "{viewer{id}}", Map.of()).toString()).contains("UNAUTHENTICATED");
    assertThat(loginStatus(browser(), person.username(), PASSWORD)).isEqualTo(401);
    assertThat(calendars.feed(link)).isEmpty();
    assertThat(data.tokens().findByUserId(person.id())).isEmpty();
    assertThat(data.identities().findByUserId(person.id())).isEmpty();
    assertThat(data.memberships().findByIdUserId(person.id())).isEmpty();
    assertThat(data.invitations().findById(invitation.invitation().id()).orElseThrow().isRevoked()).isTrue();
    assertThat(data.users().findById(person.id()).orElseThrow().getDisplayName()).isEqualTo("Former volunteer");
    var replacement = accounts.register(person.username(), "New account", PASSWORD, "direct-tests");
    assertThat(replacement.id()).isNotEqualTo(person.id());
    assertThat(data.memberships().findByIdUserId(replacement.id())).isEmpty();
    assertThat(recover(browser(), person, person.recoveryKey()).toString()).contains("FORBIDDEN");
  }

  @Test
  void deleteAccount_StaleReviewSoleOwnershipOrOldSession_RequiresNewReviewOrSignIn() throws Exception {
    var owner = person();
    var before = deletionVersion(owner);
    var org = organization(owner);
    assertThat(deleteAccount(owner, deletionVersion(owner), "DELETE").toString()).contains("CONFLICT");
    var backup = person();
    organizations.accept(backup.actor(), organizations.invite(owner.actor(), org, true, false, null).token());
    assertThat(ownership(owner, org, backup, "ADD").has("errors")).isFalse();
    assertThat(deleteAccount(owner, before, "DELETE").toString()).contains("CONFLICT");
    db.update("UPDATE browser_sign_in SET signed_in_at=now()-interval '11 minutes' WHERE user_id=?", owner.id());
    assertThat(deleteAccount(owner, deletionVersion(owner), "DELETE").toString()).contains("UNAUTHENTICATED");
    assertThat(organizations.ownership(owner.actor(), org).ownerCount()).isEqualTo(2);
  }

  @Test
  void deleteAccount_ConcurrentCoOwners_LeavesAnActiveOwner() throws Exception {
    var first = person();
    var second = person();
    var org = organization(first);
    organizations.accept(second.actor(), organizations.invite(first.actor(), org, true, false, null).token());
    assertThat(ownership(first, org, second, "ADD").has("errors")).isFalse();
    var a = deletionVersion(first);
    var b = deletionVersion(second);
    assertSingleWinner(
        race(() -> deleteAccount(first, a, "DELETE"), () -> deleteAccount(second, b, "DELETE")),
        "deleteAccount",
        "CONFLICT");
    assertThat(data.memberships().countByIdOrganizationIdAndOwnerTrue(org)).isOne();
    assertThat(data.users().findAllById(List.of(first.id(), second.id())))
        .filteredOn(user -> user.isDeleted())
        .hasSize(1);
  }

  @Test
  void subscribe_MemberEmailDisabled_RejectsConsent(@Autowired MemberInvitations invitations) {
    var actor = registeredPerson().actor();
    var org = organizations.create(actor, "Community").id();
    assertThat(invitations.enabled()).isFalse();
    assertThatThrownBy(() -> invitations.subscribe(actor, org, true)).isInstanceOf(DomainException.class);
  }
}
