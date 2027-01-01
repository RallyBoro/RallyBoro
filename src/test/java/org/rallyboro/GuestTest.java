package org.rallyboro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.rallyboro.ConcurrentRequests.attempt;
import static org.rallyboro.ConcurrentRequests.race;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.rallyboro.organization.Organizations;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.security.AccountUser;
import org.rallyboro.security.Accounts;
import org.rallyboro.security.AgentTokens;
import org.rallyboro.security.SecurityConfig;
import org.rallyboro.staffing.DomainException;
import org.rallyboro.staffing.EventInvitations;
import org.rallyboro.staffing.Guests;
import org.rallyboro.staffing.ManagedGuests;
import org.rallyboro.staffing.ManagedGuests.Assignment;
import org.rallyboro.staffing.Models.AnswerInput;
import org.rallyboro.staffing.Models.EventInput;
import org.rallyboro.staffing.Models.JobInput;
import org.rallyboro.staffing.Models.Question;
import org.rallyboro.staffing.Models.QuestionKind;
import org.rallyboro.staffing.Models.ShiftInput;
import org.rallyboro.staffing.StaffingService;
import org.rallyboro.staffing.Supplies;
import org.rallyboro.staffing.Supplies.SupplyInput;
import org.rallyboro.staffing.Supplies.SupplySelection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"rallyboro.account-attempts-per-minute=1000", "rallyboro.guest-starts-per-minute=1000"})
class GuestTest extends PostgresIntegrationTest {
  @Autowired Accounts accounts;
  @Autowired Organizations organizations;
  @Autowired StaffingService staffing;
  @Autowired EventInvitations invitations;
  @Autowired Guests guests;
  @Autowired Supplies supplies;
  @Autowired Access access;
  @Autowired AgentTokens tokens;
  @Autowired JdbcTemplate db;
  @Autowired Environment environment;
  @Autowired PersistenceRepositories data;
  private final ObjectMapper json = new ObjectMapper();
  private Actor owner;
  private UUID org, event;
  private String username;
  private static final String PASSWORD = "synthetic-guest-owner-password";

  private record Browser(HttpClient client, String csrf) {}

  @BeforeEach
  void setup() {
    username = "owner_" + UUID.randomUUID().toString().replace("-", "");
    UUID id = accounts.register(username, "Synthetic owner", PASSWORD, "test-accounts").id();
    owner = new Actor(id, null, false, true);
    org = organizations.create(owner, "Guest test organization").id();
    event = event("Private guest event");
  }

  private UUID event(String title) {
    String date = LocalDate.now().plusDays(10).toString();
    var created =
        staffing.saveEvent(
            owner,
            new EventInput(null, org, title, "Private details", "Community hall", date, "UTC", "PRIVATE", false, null));
    UUID job = staffing.saveJob(owner, new JobInput(null, created.id(), "Welcome team", "", "Training needed")).id();
    staffing.saveShift(owner, new ShiftInput(null, job, date + "T09:00:00Z", date + "T10:00:00Z", 1));
    staffing.saveShift(owner, new ShiftInput(null, job, date + "T09:30:00Z", date + "T10:30:00Z", 1));
    staffing.saveEvent(
        owner,
        new EventInput(
            created.id(),
            org,
            title,
            created.description(),
            created.location(),
            date,
            "UTC",
            "PRIVATE",
            true,
            created.revision()));
    return created.id();
  }

  private String url(String path) {
    return "http://localhost:" + environment.getProperty("local.server.port") + path;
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

  private Browser browser() throws Exception {
    var client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
    return new Browser(client, csrf(client));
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

  private String guest(String name) {
    String key = Accounts.secret();
    guests.begin(invitations.create(owner, event, true).token(), name, key, "tests");
    return key;
  }

  private UUID guestId(String key) {
    return db.queryForObject(
        "SELECT user_id FROM guest_access WHERE token_hash=?", UUID.class, SecurityConfig.digest(key));
  }

  private List<UUID> shifts() {
    return staffing.event(owner, event).jobs().getFirst().shifts().stream().map(s -> s.id()).toList();
  }

  @Test
  void mySupplies_AttendeeAccessRemoved_GuestCanWithdrawWithoutSeeingPrivateDetails() throws Exception {
    var key = guest("Chairs guest");
    var request = supplies.save(owner, new SupplyInput(event, null, null, "Chairs", "", true, 2));
    var source = staffing.event(owner, event);
    var browser = browser();
    String mutation =
        "mutation($key:String!, $dates:[SupplySelection!]!, $q:Int!)"
            + "{commitSupply(returnKey:$key,dates:$dates,quantity:$q)}";
    var dates = List.of(Map.of("id", request, "eventDate", source.eventDate(), "revision", 0, "previous", 0));
    assertThat(gql(browser, mutation, Map.of("key", key, "dates", dates, "q", 2)).at("/data/commitSupply").asBoolean())
        .isTrue();
    invitations.remove(owner, event, guestId(key));
    var mine =
        gql(browser, "query($key:String!){mySupplies(returnKey:$key){id eventId title quantity}}", Map.of("key", key))
            .at("/data/mySupplies/0");
    assertThat(mine.get("title").isNull()).isTrue();
    assertThat(mine.get("eventId").isNull()).isTrue();
    assertThat(mine.get("quantity").asInt()).isEqualTo(2);
    var withdrawal = List.of(Map.of("id", request, "eventDate", source.eventDate(), "revision", 0, "previous", 2));
    assertThat(
            gql(browser, mutation, Map.of("key", key, "dates", withdrawal, "q", 0))
                .at("/data/commitSupply")
                .asBoolean())
        .isTrue();
    assertThat(supplies.list(owner, event).getFirst().remaining()).isEqualTo(2);
  }

  @Test
  void commitSupply_CompetingGuests_ProtectsQuantityIdentityAndEventTiming() throws Exception {
    var first = guests.supplyActor(guest("First person"));
    var second = guests.supplyActor(guest("Second person"));
    var id = supplies.save(owner, new SupplyInput(event, null, null, "Water", "", false, 3));
    var source = staffing.event(owner, event);
    var selection = List.of(new SupplySelection(id, 0, 0, source.eventDate()));
    assertThat(
            race(
                () -> attempt("INVALID_INPUT", () -> supplies.commit(first, selection, 2)),
                () -> attempt("INVALID_INPUT", () -> supplies.commit(second, selection, 2))))
        .containsExactlyInAnyOrder(true, false);
    assertThat(supplies.list(owner, event).getFirst().remaining()).isEqualTo(1);
    assertThat(supplies.list(owner, event).getFirst().contributors()).hasSize(1);
    assertThat(supplies.list(first, event).getFirst().contributors()).isEmpty();
    assertThatThrownBy(() -> supplies.save(first, new SupplyInput(event, null, null, "Extra", "", false, 1)))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> supplies.list(outsider(), event)).isInstanceOf(DomainException.class);
    staffing.saveEvent(
        owner,
        new EventInput(
            event,
            org,
            "Moved",
            "",
            "",
            LocalDate.now().plusDays(20).toString(),
            "UTC",
            "PRIVATE",
            true,
            source.revision()));
    assertThat(supplies.list(owner, event).getFirst().contributors().getFirst().awaiting()).isTrue();
    assertThat(supplies.list(owner, event).getFirst().remaining()).isOne();
  }

  @Test
  void respondToSchedule_GuestLink_RestrictsChangesToOwnCommitments() throws Exception {
    var key = guest("Chairs guest");
    var other = guest("Other guest");
    var source = staffing.event(owner, event);
    var request = supplies.save(owner, new SupplyInput(event, null, null, "Chairs", "", true, 3));
    supplies.commit(guests.supplyActor(key), List.of(new SupplySelection(request, 0, 0, source.eventDate())), 2);
    guests.signup(key, shifts().getFirst(), UUID.randomUUID());
    staffing.saveEvent(
        owner,
        new EventInput(
            event,
            org,
            "Moved",
            "",
            "",
            LocalDate.now().plusDays(20).toString(),
            "UTC",
            "PRIVATE",
            true,
            source.revision()));
    var browser = browser();
    var pending =
        gql(browser, "query($key:String!){reconfirmations(returnKey:$key){id commitment}}", Map.of("key", key))
            .at("/data/reconfirmations");
    assertThat(pending.size()).isEqualTo(2);
    var ids = List.of(pending.get(0).get("id").asText(), pending.get(1).get("id").asText());
    String mutation =
        "mutation($key:String!,$event:ID!,$ids:[ID!]!){"
            + "respondToSchedule(returnKey:$key,eventId:$event,ids:$ids,confirm:true)}";
    assertThat(gql(browser, mutation, Map.of("key", other, "event", event, "ids", ids)).has("errors")).isTrue();
    assertThat(guests.calendar(key, null)).doesNotContain("BEGIN:VEVENT");
    assertThat(
            gql(browser, mutation, Map.of("key", key, "event", event, "ids", ids))
                .at("/data/respondToSchedule")
                .asBoolean())
        .isTrue();
    assertThat(guests.calendar(key, null)).contains("BEGIN:VEVENT");
    assertThat(supplies.mine(guests.supplyActor(key)).getFirst().awaiting()).isFalse();
  }

  @Test
  void commitSupply_SeriesDates_OnlyDurablesCarryAndWithdrawalIsScoped() {
    var source = staffing.event(owner, event);
    var chairs = supplies.save(owner, new SupplyInput(event, null, null, "Chairs", "", true, 4));
    var water = supplies.save(owner, new SupplyInput(event, null, null, "Water", "", false, 10));
    var copy =
        staffing
            .addEventDates(owner, event, source.revision(), List.of(LocalDate.now().plusDays(12).toString()))
            .getFirst();
    var copied = supplies.list(owner, copy.id());
    var second = copied.getFirst().id();
    var selection =
        List.of(
            new SupplySelection(chairs, 0, 0, source.eventDate()), new SupplySelection(second, 0, 0, copy.eventDate()));
    assertThatThrownBy(() -> supplies.commit(owner, selection, 2)).isInstanceOf(DomainException.class);
    staffing.saveEvent(
        owner,
        new EventInput(
            copy.id(), org, copy.title(), "", "", copy.eventDate(), "UTC", "PRIVATE", true, copy.revision()));
    supplies.save(owner, new SupplyInput(copy.id(), second, 0, "Chairs", "", true, 2));
    var both = List.of(selection.getFirst(), new SupplySelection(second, 1, 0, copy.eventDate()));
    assertThatThrownBy(() -> supplies.commit(owner, both, 3)).isInstanceOf(DomainException.class);
    assertThat(supplies.list(owner, event).getFirst().remaining()).isEqualTo(4);
    supplies.commit(owner, both, 2);
    supplies.commit(owner, both, 2);
    assertThat(supplies.list(owner, event).getFirst().dates()).hasSize(2);
    supplies.commit(owner, List.of(new SupplySelection(second, 1, 2, copy.eventDate())), 0);
    assertThat(supplies.list(owner, copy.id()).getFirst().remaining()).isEqualTo(2);
    assertThat(supplies.list(owner, event).getFirst().mine()).isEqualTo(2);
    assertThatThrownBy(() ->
            supplies.commit(
                owner,
                List.of(
                    new SupplySelection(water, 0, 0, source.eventDate()),
                    new SupplySelection(copied.getLast().id(), 0, 0, copy.eventDate())),
                1))
        .isInstanceOf(DomainException.class);
  }

  @Test
  void guestInvitation_ExplicitlyEnabled_OnlyGuestLinkAllowsAnonymousPreview() throws Exception {
    var account = invitations.create(owner, event);
    var enabled = invitations.create(owner, event, true);
    var browser = browser();
    String query = "query($token:String!){guestInvitation(token:$token){title allowGuests organizationName}}";
    var rejected = gql(browser, query, Map.of("token", account.token()));
    assertThat(rejected.at("/errors/0/extensions/code").asText()).isEqualTo("NOT_FOUND");
    assertThat(rejected.toString()).doesNotContain("Private guest event", "Guest test organization");
    var result = gql(browser, query, Map.of("token", enabled.token()));
    assertThat(result.has("errors")).isFalse();
    assertThat(result.at("/data/guestInvitation/allowGuests").asBoolean()).isTrue();
    assertThat(
            gql(
                    browser,
                    "query($token:String!){eventInvitation(token:$token){title}}",
                    Map.of("token", enabled.token()))
                .at("/errors/0/extensions/code")
                .asText())
        .isEqualTo("UNAUTHENTICATED");
  }

  @Test
  void beginGuestParticipation_ValidKey_CreatesNoLoginOrOrganizationAuthority() throws Exception {
    var invitation = invitations.create(owner, event, true);
    String key = Accounts.secret();
    var browser = browser();
    var result =
        gql(
            browser,
            "mutation($token:String!,$name:String!,$key:String!){"
                + "beginGuestParticipation(token:$token,displayName:$name,returnKey:$key)}",
            Map.of("token", invitation.token(), "name", "Guest person", "key", key));
    assertThat(result.has("errors")).isFalse();
    assertThat(result.at("/data/beginGuestParticipation").asBoolean()).isTrue();
    UUID id = guestId(key);
    assertThat(db.queryForObject("SELECT token_hash FROM guest_access WHERE user_id=?", String.class, id))
        .isEqualTo(SecurityConfig.digest(key));
    for (String table :
        List.of("local_credential", "external_identity", "membership", "event_manager", "agent_token")) {
      assertThat(db.queryForObject("SELECT count(*) FROM " + table + " WHERE user_id=?", Integer.class, id)).isZero();
    }
    assertThat(gql(browser, "{viewer{id}}", Map.of()).at("/errors/0/extensions/code").asText())
        .isEqualTo("UNAUTHENTICATED");
    var fake = new UsernamePasswordAuthenticationToken(new AccountUser(id, 0, "guest", "unused"), "", List.of());
    assertThatThrownBy(() -> access.actor(fake)).isInstanceOf(DomainException.class);
    assertThat(
            gql(browser, "query($key:String!){guestPortal(returnKey:$key){event{canManage}}}", Map.of("key", key))
                .has("errors"))
        .isTrue();
    var bearer =
        browser
            .client()
            .send(
                HttpRequest.newBuilder(URI.create(url("/auth/options")))
                    .header("Authorization", "Bearer " + key)
                    .GET()
                    .build(),
                HttpResponse.BodyHandlers.ofString());
    assertThat(bearer.statusCode()).isEqualTo(401);
  }

  @Test
  void guestSignup_OptionalQuestions_OnlySameGuestCanReuseAnswers() {
    var job = staffing.event(owner, event).jobs().getFirst();
    var question = new Question(null, "Preferred roles", QuestionKind.MULTIPLE_CHOICE, List.of("Welcome", "Cleanup"));
    var updated =
        staffing.saveJob(owner, new JobInput(job.id(), event, job.name(), "", "", job.revision(), List.of(question)));
    var answer = new AnswerInput(updated.questions().getFirst().id(), List.of("Welcome", "Cleanup"));
    var key = guest("Same name");
    var other = guest("Same name");
    var shifts = shifts();
    guests.signup(key, shifts.getFirst(), UUID.randomUUID(), List.of(answer));
    var responses = guests.previousAnswers(key, shifts.getLast());
    assertThat(responses).hasSize(1);
    assertThat(responses.getFirst().values()).isEqualTo(answer.values());
    assertThat(guests.previousAnswers(other, shifts.getLast())).isEmpty();
    assertThat(staffing.coverage(owner, event, 10, 0).getFirst().answers()).isEqualTo(responses);
    assertThatThrownBy(() -> staffing.coverage(guests.supplyActor(other), event, 10, 0))
        .isInstanceOf(DomainException.class);
  }

  @Test
  void guestSignup_CapacityOverlapAndRetries_UsesTheSameParticipantRules() {
    String key = guest("First guest"), other = guest("Second guest");
    UUID shift = shifts().getFirst(), request = UUID.randomUUID();
    var booked = guests.signup(key, shift, request);
    assertThat(guests.signup(key, shift, request).id()).isEqualTo(booked.id());
    assertThatThrownBy(() -> guests.signup(other, shift, UUID.randomUUID()))
        .isInstanceOf(DomainException.class)
        .hasMessageContaining("full");
    assertThatThrownBy(() -> guests.signup(key, shifts().getLast(), UUID.randomUUID()))
        .isInstanceOf(DomainException.class)
        .hasMessageContaining("already have a shift");
    assertThat(guests.portal(key, 25, 0).registrations()).hasSize(1);
    assertThat(guests.portal(key, 25, 0).signupGuidance())
        .anySatisfy(g -> assertThat(g.registrationId()).isEqualTo(booked.id()));
    assertThat(guests.cancel(key, booked.id()).status()).isEqualTo("CANCELLED");
    staffing.deleteShift(owner, shift, booked.shift().revision());
    var portal = guests.portal(key, 25, 0);
    assertThat(portal.registrations().getFirst().shift().id()).isEqualTo(shift);
    assertThat(portal.signupGuidance()).noneMatch(g -> g.shiftId().equals(shift));
    assertThat(guests.signup(key, shift, request).status()).isEqualTo("CANCELLED");
    assertThat(guests.cancel(key, booked.id()).status()).isEqualTo("CANCELLED");
  }

  @Test
  void guestAccess_SameNamesOrOtherEvents_DoesNotMergeOrExposeAnotherIdentity() {
    String one = guest("Same name"), two = guest("Same name");
    assertThat(guestId(one)).isNotEqualTo(guestId(two));
    var first = guests.signup(one, shifts().getFirst(), UUID.randomUUID());
    var second = guests.signup(two, shifts().getLast(), UUID.randomUUID());
    assertThat(guests.portal(one, 25, 0).registrations()).extracting(r -> r.id()).containsExactly(first.id());
    assertThat(guests.portal(two, 25, 0).registrations()).extracting(r -> r.id()).containsExactly(second.id());
    assertThat(guests.calendar(one, first.id())).contains("BEGIN:VEVENT").doesNotContain(one);
    assertThatThrownBy(() -> guests.calendar(one, second.id())).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> guests.cancel(one, second.id()))
        .isInstanceOf(DomainException.class)
        .hasMessage("This guest access is unavailable.");
    UUID other = event("Unrelated private event"),
        otherShift = staffing.event(owner, other).jobs().getFirst().shifts().getFirst().id();
    assertThatThrownBy(() -> guests.signup(one, otherShift, UUID.randomUUID()))
        .isInstanceOf(DomainException.class)
        .hasMessage("This guest access is unavailable.");
    assertThat(staffing.assignmentCandidates(owner, event, 100, 0))
        .filteredOn(p -> p.id().equals(guestId(one)))
        .allSatisfy(p -> assertThat(p.guest()).isTrue());
  }

  @Test
  void guestAccess_RemovedAfterBooking_PreservesOwnHistoryAndCancellation() {
    var invitation = invitations.create(owner, event, true);
    String key = Accounts.secret();
    guests.begin(invitation.token(), "Guest", key, "tests");
    var booked = guests.signup(key, shifts().getFirst(), UUID.randomUUID());
    invitations.remove(owner, event, guestId(key));
    assertThat(guests.portal(key, 25, 0).event().canParticipate()).isFalse();
    assertThatThrownBy(() -> guests.signup(key, shifts().getLast(), UUID.randomUUID()))
        .isInstanceOf(DomainException.class);
    assertThat(guests.begin(invitation.token(), "Changed name", key, "tests")).isTrue();
    assertThat(db.queryForObject("SELECT count(*) FROM event_attendee WHERE user_id=?", Integer.class, guestId(key)))
        .isZero();
    assertThat(guests.portal(key, 25, 0).displayName()).isEqualTo("Guest");
    assertThat(guests.cancel(key, booked.id()).status()).isEqualTo("CANCELLED");
    assertThat(guests.portal(key, 25, 0).registrations()).hasSize(1);
    assertThatThrownBy(() -> guests.begin(invitation.token(), "Guest", Accounts.secret(), "tests"))
        .isInstanceOf(DomainException.class);
  }

  @Test
  void guestAccess_RemovedBeforeBooking_DoesNotRevealEventMetadata() {
    String key = guest("Unbooked guest");
    invitations.remove(owner, event, guestId(key));
    assertThatThrownBy(() -> guests.portal(key, 25, 0)).isInstanceOf(DomainException.class);
  }

  @Test
  void guestInvitation_HiddenExpiredRevokedOrClosed_UsesCurrentStateWithoutReservingCapacity() {
    var hidden = invitations.create(owner, event, true);
    db.update("UPDATE event SET visibility='HIDDEN',signup_open=false WHERE id=?", event);
    assertThatThrownBy(() -> invitations.guestPreview(hidden.token())).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> guests.begin(hidden.token(), "Guest", Accounts.secret(), "tests"))
        .isInstanceOf(DomainException.class);
    db.update("UPDATE event SET visibility='PRIVATE' WHERE id=?", event);
    String key = Accounts.secret();
    guests.begin(hidden.token(), "Guest", key, "tests");
    assertThat(guests.portal(key, 25, 0).registrations()).isEmpty();
    assertThatThrownBy(() -> guests.signup(key, shifts().getFirst(), UUID.randomUUID()))
        .isInstanceOf(DomainException.class)
        .hasMessageContaining("closed");
    var expired = invitations.create(owner, event, true);
    db.update("UPDATE event_invitation SET expires_at=now()-interval '1 second' WHERE id=?", expired.invitation().id());
    assertThatThrownBy(() -> guests.begin(expired.token(), "Guest", Accounts.secret(), "tests"))
        .isInstanceOf(DomainException.class);
    var revoked = invitations.create(owner, event, true);
    invitations.revoke(owner, event, revoked.invitation().id());
    assertThatThrownBy(() -> invitations.guestPreview(revoked.token())).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> guests.begin(revoked.token(), "Guest", Accounts.secret(), "tests"))
        .isInstanceOf(DomainException.class);
  }

  @Test
  void beginGuestParticipation_RetryAndKeyReuse_IsIdempotentWithoutWideningAccess() {
    var invitation = invitations.create(owner, event, true);
    String key = Accounts.secret();
    assertThat(guests.begin(invitation.token(), "Guest", key, "tests")).isTrue();
    UUID id = guestId(key);
    assertThat(guests.begin(invitation.token(), "Guest", key, "tests")).isTrue();
    assertThat(guestId(key)).isEqualTo(id);
    var next = invitations.create(owner, event, true);
    assertThatThrownBy(() -> guests.begin(next.token(), "Guest", key, "tests")).isInstanceOf(DomainException.class);
    assertThat(
            db.queryForObject(
                "SELECT accepted_by FROM event_invitation WHERE id=?", UUID.class, next.invitation().id()))
        .isNull();
    assertThatThrownBy(() -> invitations.guestPreview(invitation.token())).isInstanceOf(DomainException.class);
  }

  @Test
  void beginGuestParticipation_ConcurrentGuests_OnlyOneIdentityConsumesInvitation() throws Exception {
    var invitation = invitations.create(owner, event, true);
    String one = Accounts.secret(), two = Accounts.secret();
    assertThat(
            race(
                () -> attempt("NOT_FOUND", () -> guests.begin(invitation.token(), "First", one, "tests")),
                () -> attempt("NOT_FOUND", () -> guests.begin(invitation.token(), "Second", two, "tests"))))
        .containsExactlyInAnyOrder(true, false);
    assertThat(db.queryForObject("SELECT count(*) FROM guest_access WHERE event_id=?", Integer.class, event))
        .isEqualTo(1);
  }

  @Test
  void beginGuestParticipation_ConcurrentAccountAcceptance_OnlyOneModeConsumesInvitation() throws Exception {
    var invitation = invitations.create(owner, event, true);
    String key = Accounts.secret();
    UUID account =
        accounts
            .register(
                "user_" + UUID.randomUUID().toString().replace("-", ""), "Account volunteer", PASSWORD, "test-accounts")
            .id();
    var result =
        race(
            () -> attempt("NOT_FOUND", () -> guests.begin(invitation.token(), "Guest", key, "tests")),
            () ->
                attempt(
                    "NOT_FOUND", () -> invitations.accept(new Actor(account, null, false, true), invitation.token())));
    assertThat(result).containsExactlyInAnyOrder(true, false);
    assertThat(db.queryForObject("SELECT count(*) FROM guest_access WHERE event_id=?", Integer.class, event))
        .isEqualTo(result.getFirst() ? 1 : 0);
  }

  @Test
  void guestInvitation_IssuerAuthorityRemoved_CannotBeRevivedByRegrant() {
    UUID manager =
        accounts
            .register("manager_" + UUID.randomUUID().toString().replace("-", ""), "Manager", PASSWORD, "test-accounts")
            .id();
    var actor = new Actor(manager, null, false, true);
    organizations.accept(actor, organizations.invite(owner, org, false, true, null).token());
    var invitation = invitations.create(actor, event, true);
    organizations.membership(owner, org, manager, false, false, false);
    organizations.membership(owner, org, manager, false, true, false);
    assertThatThrownBy(() -> guests.begin(invitation.token(), "Guest", Accounts.secret(), "tests"))
        .isInstanceOf(DomainException.class);
  }

  @Test
  void guestAccess_InvalidInputsOrSignedInStart_RejectsUnsafeRequests() throws Exception {
    var invitation = invitations.create(owner, event, true);
    assertThatThrownBy(() -> guests.begin(invitation.token(), "Guest", "invalid", "tests"))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> guests.begin(invitation.token(), " ", Accounts.secret(), "tests"))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> guests.portal(Accounts.secret(), 0, 0)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> guests.portal(Accounts.secret(), 25, 10001)).isInstanceOf(DomainException.class);
    var limited = new Guests(data, invitations, staffing, Optional.empty(), false, 1);
    assertThatThrownBy(() -> limited.begin(invitation.token(), "Guest", "bad", "limited-address"))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> limited.begin(invitation.token(), "Guest", "bad", "limited-address"))
        .isInstanceOf(DomainException.class)
        .hasMessageContaining("Too many guest");
    assertThatThrownBy(() -> limited.requestCode("guest@example.test", null, "limited-address"))
        .hasMessageContaining("Guest email access is disabled");
    assertThatThrownBy(() -> limited.requestCode("guest@example.test", null, "limited-address"))
        .hasMessageContaining("Too many guest");
    var browser = browser();
    var login =
        browser
            .client()
            .send(
                HttpRequest.newBuilder(URI.create(url("/auth/login")))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .header("X-CSRF-TOKEN", browser.csrf())
                    .POST(HttpRequest.BodyPublishers.ofString("username=" + username + "&password=" + PASSWORD))
                    .build(),
                HttpResponse.BodyHandlers.ofString());
    assertThat(login.statusCode()).isEqualTo(204);
    browser = new Browser(browser.client(), csrf(browser.client()));
    var result =
        gql(
            browser,
            "mutation($token:String!,$key:String!){"
                + "beginGuestParticipation(token:$token,displayName:\"Guest\",returnKey:$key)}",
            Map.of("token", invitation.token(), "key", Accounts.secret()));
    assertThat(result.at("/errors/0/extensions/code").asText()).isEqualTo("FORBIDDEN");
  }

  @Test
  void guestAccess_OrganizationAgentCredentials_CannotWidenScopeOrBypassReadOnlyMode() throws Exception {
    String key = guest("Guest");
    var browser = browser();
    String token = tokens.create(owner, org, "Read-only test agent", false).token();
    for (String query :
        List.of(
            "query($key:String!){guestPortal(returnKey:$key){displayName}}",
            "mutation($key:String!){guestSignup(returnKey:$key,shiftId:\""
                + shifts().getFirst()
                + "\",requestId:\""
                + UUID.randomUUID()
                + "\"){id}}")) {
      var response =
          browser
              .client()
              .send(
                  HttpRequest.newBuilder(URI.create(url("/graphql")))
                      .header("Content-Type", "application/json")
                      .header("Authorization", "Bearer " + token)
                      .POST(
                          HttpRequest.BodyPublishers.ofString(
                              json.writeValueAsString(Map.of("query", query, "variables", Map.of("key", key)))))
                      .build(),
                  HttpResponse.BodyHandlers.ofString());
      assertThat(response.statusCode()).isEqualTo(200);
      assertThat(json.readTree(response.body()).at("/errors/0/extensions/code").asText()).isEqualTo("FORBIDDEN");
    }
    assertThat(guests.portal(key, 25, 0).registrations()).isEmpty();
  }

  @Test
  void beginGuestParticipation_ConcurrentSameKeyRetry_DoesNotCreateDuplicateIdentity() throws Exception {
    var invitation = invitations.create(owner, event, true);
    String key = Accounts.secret();
    assertThat(
            race(
                () -> attempt("NOT_FOUND", () -> guests.begin(invitation.token(), "Guest", key, "tests")),
                () -> attempt("NOT_FOUND", () -> guests.begin(invitation.token(), "Guest", key, "tests"))))
        .containsExactly(true, true);
    assertThat(db.queryForObject("SELECT count(*) FROM guest_access WHERE event_id=?", Integer.class, event))
        .isEqualTo(1);
  }

  private Actor outsider() {
    var name = "user_" + UUID.randomUUID().toString().replace("-", "");
    return new Actor(accounts.register(name, "Visitor", PASSWORD, "test-accounts").id(), null, false, true);
  }

  @Test
  void accept_ReusableAccountLink_GrantsIndependentAccessWithoutRestoringRemovedAttendees() {
    var first = outsider();
    var second = outsider();
    var link = invitations.share(owner, event, false, null, null);
    assertThat(link.invitation().expiresAt()).isNull();
    assertThat(invitations.list(owner, event, 25, 0)).isEmpty();
    assertThatThrownBy(() -> invitations.guestPreview(link.token())).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> guests.begin(link.token(), "Visitor", Accounts.secret(), "tests"))
        .isInstanceOf(DomainException.class);
    invitations.accept(first, link.token());
    invitations.accept(first, link.token());
    invitations.accept(second, link.token());
    assertThat(invitations.attendees(owner, event, 25, 0)).hasSize(2);
    assertThat(access.member(first, org)).isFalse();
    invitations.remove(owner, event, first.id());
    assertThatThrownBy(() -> invitations.accept(first, link.token())).isInstanceOf(DomainException.class);
    invitations.revoke(owner, event, link.invitation().id());
    assertThat(invitations.shareLink(owner, event)).isNull();
    assertThat(staffing.event(second, event).canParticipate()).isTrue();
  }

  @Test
  void begin_ConcurrentSharedGuests_RetriesOnceAndPreservesBookingsAfterRevocation() throws Exception {
    var link = invitations.share(owner, event, true, 7, null);
    var a = Accounts.secret();
    var b = Accounts.secret();
    assertThat(
            race(
                () -> guests.begin(link.token(), "Guest", a, "tests"),
                () -> guests.begin(link.token(), "Guest", a, "tests")))
        .containsOnly(true);
    guests.begin(link.token(), "Guest", b, "tests");
    assertThat(invitations.attendees(owner, event, 25, 0)).hasSize(2);
    var booked = guests.signup(a, shifts().getFirst(), UUID.randomUUID());
    invitations.revoke(owner, event, link.invitation().id());
    assertThatThrownBy(() -> invitations.guestPreview(link.token())).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> guests.begin(link.token(), "New", Accounts.secret(), "tests"))
        .isInstanceOf(DomainException.class);
    assertThat(guests.portal(b, 25, 0).event().canParticipate()).isTrue();
    assertThat(guests.cancel(a, booked.id()).status()).isEqualTo("CANCELLED");
  }

  @Test
  void share_CompetingReplacements_OnlyOneWinsAndIndividualInvitationRemainsValid() throws Exception {
    var individual = invitations.create(owner, event, true);
    var link = invitations.share(owner, event, true, null, null);
    var id = link.invitation().id();
    assertThat(
            race(
                () -> attempt("CONFLICT", () -> invitations.share(owner, event, false, 7, id)),
                () -> attempt("CONFLICT", () -> invitations.share(owner, event, true, 30, id))))
        .containsExactlyInAnyOrder(true, false);
    assertThat(invitations.shareLink(owner, event).id()).isNotEqualTo(id);
    assertThatThrownBy(() -> invitations.guestPreview(link.token())).isInstanceOf(DomainException.class);
    assertThat(invitations.guestPreview(individual.token()).reusable()).isFalse();
    assertThatThrownBy(() -> invitations.share(owner, event, true, null, null)).isInstanceOf(DomainException.class);
  }

  @Test
  void share_InvalidLifetimeUnauthorizedOrExpired_DeniesAccess() {
    var visitor = outsider();
    assertThatThrownBy(() -> invitations.share(visitor, event, true, 7, null)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> invitations.share(owner, event, true, 0, null)).isInstanceOf(DomainException.class);
    var link = invitations.share(owner, event, true, 1, null);
    assertThatThrownBy(() -> invitations.shareLink(visitor, event)).isInstanceOf(DomainException.class);
    db.update("UPDATE event_invitation SET expires_at=now()-interval '1 day' WHERE id=?", link.invitation().id());
    assertThat(invitations.shareLink(owner, event).status()).isEqualTo("EXPIRED");
    assertThatThrownBy(() -> invitations.guestPreview(link.token())).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> invitations.accept(visitor, link.token())).isInstanceOf(DomainException.class);
  }

  @Test
  void portal_RemovedGuestsAcrossVisibility_RequiresHistoryAndPreservesCancellation() {
    String one = guest("Same name"), two = guest("Same name");
    var first = guests.portal(one, 25, 0);
    var second = guests.portal(two, 25, 0);
    assertThat(first.reference()).isNotEqualTo(second.reference());
    var booked = guests.signup(one, shifts().getFirst(), UUID.randomUUID());
    assertThat(staffing.coverage(owner, event, 25, 0).getFirst().reference()).isEqualTo(first.reference());
    invitations.remove(owner, event, guestId(one));
    invitations.remove(owner, event, guestId(two));
    for (String visibility : List.of("PUBLIC", "PRIVATE", "HIDDEN")) {
      db.update("UPDATE event SET visibility=?,signup_open=false WHERE id=?", visibility, event);
      assertThatThrownBy(() -> guests.portal(two, 25, 0)).isInstanceOf(DomainException.class);
      assertThat(guests.portal(one, 25, 0).event().canParticipate()).isFalse();
    }
    guests.cancel(one, booked.id());
    db.update("UPDATE job SET name='Changed' WHERE event_id=?", event);
    assertThat(guests.portal(one, 25, 0).registrations().getFirst().booked().jobName()).isEqualTo("Welcome team");
  }

  @Test
  void guestPortal_SeriesGrant_OpensVisibleDatesAndPreservesCancellation() {
    var original = staffing.event(owner, event);
    String key = guest("Series guest");
    var copy =
        staffing
            .addEventDates(owner, event, original.revision(), List.of(LocalDate.now().plusDays(14).toString()))
            .getFirst();
    assertThat(guests.portal(key, 10, 0).dates()).hasSize(1);
    assertThatThrownBy(() -> guests.portal(key, copy.id(), 10, 0)).isInstanceOf(DomainException.class);
    assertThat(copy.title()).endsWith(copy.eventDate());
    staffing.saveEvent(
        owner,
        new EventInput(
            copy.id(), org, copy.title(), "", "", copy.eventDate(), "UTC", "PRIVATE", true, copy.revision()));
    var portal = guests.portal(key, copy.id(), 10, 0);
    assertThat(portal.dates()).hasSize(2);
    assertThat(guests.portal(guest("New guest"), 10, 0).dates()).hasSize(2);
    UUID shift = portal.event().jobs().getFirst().shifts().getFirst().id();
    var booked = guests.signup(key, shift, UUID.randomUUID());
    assertThat(guests.calendar(key, null)).contains(booked.id().toString());
    assertThat(guests.eventCalendar(key, copy.id())).contains(shift.toString()).doesNotContain("Series guest", key);
    invitations.remove(owner, copy.id(), guestId(key));
    assertThat(guests.portal(key, copy.id(), 10, 0).event().canParticipate()).isFalse();
    assertThatThrownBy(() -> guests.eventCalendar(key, copy.id())).isInstanceOf(DomainException.class);
    assertThat(guests.cancel(key, booked.id()).status()).isEqualTo("CANCELLED");
    assertThatThrownBy(() -> guests.signup(key, shift, UUID.randomUUID())).isInstanceOf(DomainException.class);
  }

  @Test
  void saveEvent_PastLocalDate_RejectsCreationCopyAndSignup() {
    String past = LocalDate.now().minusDays(2).toString();
    assertThatThrownBy(() ->
            staffing.saveEvent(owner, new EventInput(null, org, "Past", "", "", past, "UTC", "PRIVATE", false, null)))
        .isInstanceOf(DomainException.class);
    var original = staffing.event(owner, event);
    assertThatThrownBy(() -> staffing.addEventDates(owner, event, original.revision(), List.of(past)))
        .isInstanceOf(DomainException.class);
    db.update(
        "update event set starts_at = cast(? as date), ends_at = cast(? as date) + 1 where id = ?", past, past, event);
    assertThatThrownBy(() -> staffing.signup(owner, shifts().getFirst(), owner.id(), UUID.randomUUID(), false))
        .isInstanceOf(DomainException.class)
        .hasMessageContaining("passed");
  }

  @Test
  void eventManager_OrganizationOwner_RejectsBothGrantAndRemoval() {
    for (boolean enabled : List.of(true, false)) {
      assertThatThrownBy(() -> organizations.eventManager(owner, event, owner.id(), enabled))
          .isInstanceOf(DomainException.class)
          .hasMessageContaining("every event");
    }
  }

  @Test
  void beginGuestParticipation_SingleEventIssuer_DoesNotGrantOtherDates() {
    var user =
        accounts.register(
            "manager_" + UUID.randomUUID().toString().substring(0, 12), "Event manager", PASSWORD, "test-accounts");
    var manager = new Actor(user.id(), null, false, true);
    organizations.accept(manager, organizations.invite(owner, org, false, false, event).token());
    var original = staffing.event(owner, event);
    var copy =
        staffing
            .addEventDates(owner, event, original.revision(), List.of(LocalDate.now().plusDays(13).toString()))
            .getFirst();
    staffing.saveEvent(
        owner,
        new EventInput(
            copy.id(), org, copy.title(), "", "", copy.eventDate(), "UTC", "PRIVATE", true, copy.revision()));
    String key = Accounts.secret();
    guests.begin(invitations.create(manager, event, true).token(), "Visitor", key, "tests");
    assertThat(guests.portal(key, 10, 0).dates()).hasSize(1);
    assertThatThrownBy(() -> guests.portal(key, copy.id(), 10, 0)).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> guests.signup(key, copy.jobs().getFirst().shifts().getFirst().id(), UUID.randomUUID()))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> organizations.overview(manager, org, 25, 0)).isInstanceOf(DomainException.class);
    var overview = organizations.overview(owner, org, 25, 0);
    assertThat(overview.allEvents()).containsExactly("Synthetic owner");
    assertThat(overview.items().getFirst().managers()).containsExactly("Event manager");
    assertThat(overview.items().getLast().managers()).isEmpty();
  }

  @Test
  void assignManagedGuest_DefaultDeployment_RejectsAssignmentAndClaim(@Autowired ManagedGuests managed) {
    var input = new Assignment(event, UUID.randomUUID(), "Guest", null, shifts().getFirst(), List.of(), null, null);
    assertThatThrownBy(() -> managed.assign(owner, input)).hasMessageContaining("disabled");
    assertThatThrownBy(() -> managed.preview(Accounts.secret())).hasMessageContaining("disabled");
  }
}
