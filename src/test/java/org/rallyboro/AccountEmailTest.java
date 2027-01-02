package org.rallyboro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.rallyboro.domain.QueueStatus;
import org.rallyboro.organization.Organizations;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.QueueRules;
import org.rallyboro.persistence.RetentionService;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.security.AccountMail;
import org.rallyboro.security.Accounts;
import org.rallyboro.security.AgentTokens;
import org.rallyboro.security.ContactCipher;
import org.rallyboro.security.Contacts;
import org.rallyboro.staffing.CancellationInbox;
import org.rallyboro.staffing.Cancellations;
import org.rallyboro.staffing.DomainException;
import org.rallyboro.staffing.EventInvitations;
import org.rallyboro.staffing.Guests;
import org.rallyboro.staffing.ManagedGuests;
import org.rallyboro.staffing.ManagedGuests.Assignment;
import org.rallyboro.staffing.MemberInvitations;
import org.rallyboro.staffing.MemberInvitations.InvitationScope;
import org.rallyboro.staffing.Models.EventData;
import org.rallyboro.staffing.Models.EventInput;
import org.rallyboro.staffing.Models.JobInput;
import org.rallyboro.staffing.Models.ShiftInput;
import org.rallyboro.staffing.ShiftQueue;
import org.rallyboro.staffing.ShiftQueue.Action;
import org.rallyboro.staffing.StaffingMailDelivery;
import org.rallyboro.staffing.StaffingService;
import org.rallyboro.staffing.Supplies;
import org.rallyboro.staffing.Supplies.SupplyInput;
import org.rallyboro.staffing.Supplies.SupplySelection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(
    properties = {
      "rallyboro.member-invitations-enabled=true",
      "rallyboro.staffing-mail-delay-ms=3600000",
      "rallyboro.managed-guests-enabled=true",
      "rallyboro.guest-email-enabled=true",
      "rallyboro.approvals-enabled=true",
      "rallyboro.waitlists-enabled=true",
      "rallyboro.cancellation-email-enabled=true",
      "spring.mail.host=invalid.example.test",
      "rallyboro.email.from=sender@example.test",
      "rallyboro.email.origin=https://alpha.example.test:10000",
      "rallyboro.email.key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
      "rallyboro.account-attempts-per-minute=100"
    })
class AccountEmailTest extends PostgresIntegrationTest {
  static class Inbox extends JavaMailSenderImpl {
    final LinkedBlockingQueue<SimpleMailMessage> messages = new LinkedBlockingQueue<>();

    private volatile String unavailableRecipient;

    @Override
    public void send(SimpleMailMessage message) {
      if (unavailableRecipient != null && unavailableRecipient.equals(message.getTo()[0])) {
        throw new IllegalStateException("Temporary delivery failure");
      }
      messages.add(message);
    }

    String read(String recipient) throws Exception {
      SimpleMailMessage message = messages.poll(5, TimeUnit.SECONDS);
      assertThat(message).isNotNull();
      assertThat(message.getTo()).containsExactly(recipient);
      return message.getText();
    }
  }

  @TestConfiguration
  static class TestMail {
    @Bean
    Inbox inbox() {
      return new Inbox();
    }
  }

  @Autowired Inbox inbox;
  @Autowired Accounts accounts;
  @Autowired AccountMail mail;
  @Autowired PasswordEncoder encoder;
  @Autowired JdbcTemplate db;
  @Autowired AgentTokens tokens;
  @Autowired Organizations organizations;
  private static final String PASSWORD = "synthetic-volunteer-password";
  private static final String NEW = "new-volunteer-password";

  private String code(Actor actor, String email) throws Exception {
    accounts.requestVerification(actor, email, "local");
    return inbox.read(email).split("code is ")[1].split("\\s")[0];
  }

  private String reset(String username, String email) throws Exception {
    accounts.requestReset(username, "local");
    String body = inbox.read(email);
    assertThat(body).contains("https://alpha.example.test:10000/login#reset=");
    return body.split("#reset=")[1].split("\\s")[0];
  }

  @Test
  void recover_OptionalMessaging_AllowsKeyOnlySignupAndReset() {
    assertThat(accounts.emailEnabled()).isTrue();
    assertThat(accounts.externalMessagingRequired()).isFalse();
    var user = accounts.register("offlineuser", "Key only", PASSWORD, "local");
    var actor = new Actor(user.id(), null, false, true);
    assertThat(accounts.recoveryEmail(actor)).isNull();
    assertThat(accounts.recover("offlineuser", user.recoveryKey(), NEW, "local")).isNotEqualTo(user.recoveryKey());
  }

  @Test
  void recover_RequiredMessaging_EnforcesVerificationUntilProviderRemoved() throws Exception {
    var strict = new Accounts(data, encoder, true, 100, 10, true, Optional.of(mail));
    var offline = new Accounts(data, encoder, true, 100, 10, true, Optional.empty());
    assertThat(strict.externalMessagingRequired()).isTrue();
    assertThat(offline.externalMessagingRequired()).isFalse();
    assertThatThrownBy(() -> transactions.execute(status -> strict.register("strictuser", "Strict", PASSWORD, "local")))
        .isInstanceOf(DomainException.class);
    String address = "strict@example.test";
    String proof = code(null, address);
    var user =
        transactions.execute(status -> strict.register("strictuser", "Strict", PASSWORD, address, proof, "local"));
    var actor = new Actor(user.id(), null, false, true);
    assertThatThrownBy(() -> strict.recover("strictuser", user.recoveryKey(), NEW, "local"))
        .isInstanceOf(DomainException.class)
        .hasMessageContaining("requires email");
    assertThatThrownBy(() -> strict.rotateRecoveryKey(actor, PASSWORD, "local"))
        .isInstanceOf(DomainException.class)
        .hasMessageContaining("requires email");
    String replacement =
        transactions.execute(status -> offline.recover("strictuser", user.recoveryKey(), NEW, "local"));
    assertThat(replacement).isNotEqualTo(user.recoveryKey());
    assertThatThrownBy(() -> strict.recover("strictuser", replacement, PASSWORD, "local"))
        .isInstanceOf(DomainException.class);
    assertThat(accounts.recover("strictuser", replacement, PASSWORD, "local")).isNotEqualTo(replacement);
    assertThat(inbox.read(address)).contains("password was changed");
  }

  @Test
  void registerAccount_MissingMismatchedOrReplayedProof_RequiresEmailOwnership() throws Exception {
    String email = "owner@example.test";
    assertThatThrownBy(() -> accounts.register("untested", "New", PASSWORD, email, null, "local"))
        .isInstanceOf(DomainException.class);
    String proof = code(null, email);
    assertThatThrownBy(() -> accounts.register("untested", "New", PASSWORD, "other@example.test", proof, "local"))
        .isInstanceOf(DomainException.class);
    assertThat(db.queryForObject("select count(*) from local_credential where username='untested'", Integer.class))
        .isZero();
    var created = accounts.register("verified", "New", PASSWORD, email, proof, "local");
    assertThatThrownBy(() -> accounts.register("another", "New", PASSWORD, email, proof, "local"))
        .isInstanceOf(DomainException.class);
    byte[] raw =
        db.queryForObject("select verified_email from local_credential where user_id=?", byte[].class, created.id());
    assertThat(new String(raw, StandardCharsets.ISO_8859_1)).doesNotContain(email);
    assertThat(accounts.recoveryEmail(new Actor(created.id(), null, false, true))).isEqualTo(email);
    assertThatThrownBy(() -> accounts.recoveryEmail(new Actor(created.id(), UUID.randomUUID(), true, true)))
        .isInstanceOf(DomainException.class);
  }

  @Test
  void resetPassword_ValidEmailLink_RevokesOldAccessAndRejectsReplay() throws Exception {
    String email = "reset@example.test";
    var user = accounts.register("resettable", "Reset", PASSWORD, email, code(null, email), "local");
    var actor = new Actor(user.id(), null, false, true);
    UUID org = organizations.create(actor, "Private organization").id();
    String agent = tokens.create(actor, org, "Old session", true).token();
    assertThat(accounts.requestReset("missing_user", "local")).isTrue();
    String link = reset("resettable", email);
    assertThatThrownBy(() -> accounts.reset(link, "short", "local")).isInstanceOf(DomainException.class);
    String replacement = accounts.reset(link, NEW, "local");
    assertThat(inbox.read(email)).contains("password was changed");
    assertThat(replacement).isNotEqualTo(user.recoveryKey());
    assertThat(tokens.authenticate(agent)).isNull();
    assertThat(db.queryForObject("select auth_version from app_user where id=?", Integer.class, user.id()))
        .isEqualTo(1);
    assertThatThrownBy(() -> accounts.reset(link, PASSWORD, "local")).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> accounts.recover("resettable", user.recoveryKey(), PASSWORD, "local"))
        .isInstanceOf(DomainException.class);
  }

  @Test
  void changeRecoveryEmail_PasswordAndNewProofRequired_InvalidatesOldResetLink() throws Exception {
    String first = "first@example.test", next = "next@example.test";
    var user = accounts.register("changing", "Volunteer", PASSWORD, first, code(null, first), "local");
    var actor = new Actor(user.id(), null, false, true);
    String link = reset("changing", first);
    String verification = code(actor, next);
    assertThatThrownBy(() -> accounts.changeEmail(actor, "wrong", next, verification, "local"))
        .isInstanceOf(DomainException.class);
    assertThat(accounts.recoveryEmail(actor)).isEqualTo(first);
    accounts.changeEmail(actor, PASSWORD, next, verification, "local");
    assertThat(inbox.read(first)).contains("recovery address was changed");
    assertThat(accounts.recoveryEmail(actor)).isEqualTo(next);
    assertThatThrownBy(() -> accounts.reset(link, NEW, "local")).isInstanceOf(DomainException.class);
    String second = reset("changing", next);
    accounts.changePassword(actor, PASSWORD, NEW, "local");
    assertThat(inbox.read(next)).contains("password was changed");
    assertThatThrownBy(() -> accounts.reset(second, PASSWORD, "local")).isInstanceOf(DomainException.class);
  }

  @Test
  void changeRecoveryEmail_ExistingAccountWithoutEmail_EnrollsWithoutReplacingOfflineKey() throws Exception {
    String email = "existing@example.test";
    var created = accounts.register("addemail", "Existing", PASSWORD, "local");
    var actor = new Actor(created.id(), null, false, true);
    assertThat(accounts.recoveryEmail(actor)).isNull();
    assertThat(accounts.requestReset("addemail", "local")).isTrue();
    accounts.changeEmail(actor, PASSWORD, email, code(actor, email), "local");
    assertThat(accounts.recoveryEmail(actor)).isEqualTo(email);
    String link = reset("addemail", email);
    accounts.recover("addemail", created.recoveryKey(), NEW, "local");
    assertThat(inbox.read(email)).contains("password was changed");
    assertThatThrownBy(() -> accounts.reset(link, PASSWORD, "local")).isInstanceOf(DomainException.class);
  }

  @Test
  void requestEmailVerification_InvalidOrRepeatedRecipient_BlocksAbuse() throws Exception {
    assertThatThrownBy(() -> accounts.requestVerification(null, "x@example.test\r\nBcc: other@example.test", "local"))
        .isInstanceOf(DomainException.class);
    // Allow for one fixed-minute boundary during the test.
    int sent = 0;
    for (int i = 0; i < 5; i++) {
      try {
        code(null, i % 2 == 0 ? "abuse@example.test" : "ABUSE@example.test");
        sent++;
      } catch (DomainException blocked) {
        assertThat(blocked).hasMessageContaining("wait a minute");
        break;
      }
    }
    assertThat(sent).isBetween(2, 4);
  }

  @Autowired TransactionTemplate transactions;
  @Autowired PersistenceRepositories data;
  @Autowired Guests guests;
  @Autowired Cancellations cancellations;
  @Autowired CancellationInbox notices;
  @Autowired StaffingService staffing;
  @Autowired EventInvitations invitations;

  @Test
  void resumeGuest_VerifiedMailbox_RequiresScopedProofAndReplacesSession() throws Exception {
    String contact = "host@example.test", email = "guest@example.test";
    var user = accounts.register("guesthost", "Host", PASSWORD, contact, code(null, contact), "local");
    var actor = new Actor(user.id(), null, false, true);
    UUID org = organizations.create(actor, "Host organization").id();
    var event =
        staffing.saveEvent(
            actor,
            new EventInput(
                null,
                org,
                "Guest event",
                "Description",
                "Park",
                LocalDate.now().plusDays(5).toString(),
                "UTC",
                "PRIVATE",
                false,
                null));
    // Switching on email must not associate a private key with an unverified mailbox.
    var offline = new Guests(data, invitations, staffing, Optional.of(mail), false, 30);
    assertThat(accounts.emailEnabled()).isTrue();
    assertThat(offline.emailEnabled()).isFalse();
    assertThat(guests.emailEnabled()).isTrue();
    assertThatThrownBy(() -> offline.requestCode(email, null, "local"))
        .isInstanceOf(DomainException.class)
        .hasMessage("Guest email access is disabled.");
    String original = invitations.create(actor, event.id(), true).token();
    String offlineKey = Accounts.secret();
    transactions.executeWithoutResult(status -> offline.begin(original, "Visitor", offlineKey, "local"));
    assertThat(guests.portal(offlineKey, 10, 0).emailVerified()).isFalse();

    String invitation = invitations.create(actor, event.id(), true).token();
    String key = Accounts.secret();
    assertThatThrownBy(() -> guests.begin(invitation, "Visitor", key, "local")).isInstanceOf(DomainException.class);
    guests.requestCode(email, invitation, "local");
    String join = inbox.read(email).split("code is ")[1].split("\\s")[0];
    assertThatThrownBy(() -> guests.choices(email, join, "local")).isInstanceOf(DomainException.class);
    assertThat(guests.begin(invitation, "Visitor", key, email, join, "local")).isTrue();
    assertThat(guests.begin(invitation, "Visitor", key, email, join, "local")).isTrue();
    assertThat(guests.portal(key, 10, 0).emailVerified()).isTrue();
    assertThat(inbox.read(email)).contains("/guest#key=" + key);
    guests.requestCode(email, null, "local");
    String proof = inbox.read(email).split("code is ")[1].split("\\s")[0];
    var choices = guests.choices(email, proof, "local");
    assertThat(choices).hasSize(1);
    assertThatThrownBy(() -> guests.choices(email, proof, "local")).isInstanceOf(DomainException.class);
    String ticket = choices.getFirst().ticket(), next = Accounts.secret();
    assertThat(guests.resume(ticket, next, "local")).isTrue();
    assertThatThrownBy(() -> guests.resume(ticket, key, "local")).isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> guests.portal(key, 10, 0)).isInstanceOf(DomainException.class);
    assertThat(guests.portal(next, 10, 0).displayName()).isEqualTo("Visitor");
    var guestActor = guests.supplyActor(next);
    assertThat(notices.read(guestActor, 0).subscribed()).isFalse();
    notices.subscribe(guestActor, true, email);
    assertThat(notices.read(guestActor, 0).subscribed()).isTrue();
    db.update("update guest_access set expires_at=now() where event_id=? and email_tag is not null", event.id());
    assertThatThrownBy(() -> guests.portal(next, 10, 0)).isInstanceOf(DomainException.class);
  }

  @Autowired Contacts contacts;

  @Test
  void saveContact_DifferentOrganizations_EncryptsAndHonorsFieldPermissions() throws Exception {
    var person =
        accounts.register(
            "contactowner", "Volunteer", PASSWORD, "owner@test.example", code(null, "owner@test.example"), "local");
    var actor = new Actor(person.id(), null, false, true);
    var first = organizations.create(actor, "First").id();
    var second = organizations.create(actor, "Second").id();
    contacts.save(actor, 0, "555-0100", "share@example.test", List.of(first), List.of(second), List.of(), List.of());
    assertThat(contacts.profile(actor).contact().phone()).isEqualTo("555-0100");
    assertThat(contacts.member(actor, first, actor.id())).isEqualTo(new Contacts.Contact("555-0100", null));
    assertThat(contacts.member(actor, second, actor.id())).isEqualTo(new Contacts.Contact(null, "share@example.test"));
    assertThat(
            new String(
                db.queryForObject("select contact_email from app_user where id = ?", byte[].class, actor.id()),
                StandardCharsets.UTF_8))
        .doesNotContain("share@example.test");
    var api = new Actor(actor.id(), first, true, true);
    assertThatThrownBy(() -> contacts.member(api, first, actor.id())).isInstanceOf(DomainException.class);
    contacts.save(actor, 1, "555-0100", null, List.of(), List.of(), List.of(), List.of());
    assertThat(contacts.member(actor, first, actor.id()).phone()).isNull();
    assertThatThrownBy(() -> contacts.save(actor, 0, "555-0100", null, List.of(first), List.of(), List.of(), List.of()))
        .isInstanceOf(DomainException.class);
  }

  @Test
  void assignment_ConfirmedMember_RestrictsContactToManagingSessionUntilCancellation() throws Exception {
    String host = "host-contact@example.test", member = "member-contact@example.test";
    var account = accounts.register("contacthost", "Host", PASSWORD, host, code(null, host), "local");
    var person = accounts.register("contactmember", "Member", PASSWORD, member, code(null, member), "local");
    var organizer = new Actor(account.id(), null, false, true);
    var volunteer = new Actor(person.id(), null, false, true);
    UUID org = organizations.create(organizer, "First").id();
    organizations.accept(volunteer, organizations.invite(organizer, org, false, false, null).token());
    contacts.save(volunteer, 0, "555-0100", member, List.of(org), List.of(), List.of(), List.of());
    String date = LocalDate.now().plusDays(7).toString();
    var event =
        staffing.saveEvent(
            organizer, new EventInput(null, org, "Welcome", "", "", date, "UTC", "PRIVATE", false, null));
    var job = staffing.saveJob(organizer, new JobInput(null, event.id(), "Welcome team", "", ""));
    var shift =
        staffing.saveShift(organizer, new ShiftInput(null, job.id(), date + "T08:00:00Z", date + "T10:00:00Z", 2));
    staffing.saveEvent(
        organizer, new EventInput(event.id(), org, "Welcome", "", "", date, "UTC", "PRIVATE", true, event.revision()));
    var booking = staffing.signup(volunteer, shift.id(), volunteer.id(), UUID.randomUUID(), false);
    assertThat(contacts.assignment(organizer, booking.id())).isEqualTo(new Contacts.Contact("555-0100", null));
    contacts.save(volunteer, 1, "555-0100", member, List.of(org), List.of(), List.of(), List.of(event.id()));
    assertThat(contacts.assignment(organizer, booking.id())).isEqualTo(new Contacts.Contact("555-0100", member));
    assertThat(contacts.member(organizer, org, volunteer.id()).email()).isNull();
    assertThatThrownBy(() -> contacts.assignment(volunteer, booking.id())).isInstanceOf(DomainException.class);
    staffing.cancel(volunteer, booking.id(), false);
    assertThatThrownBy(() -> contacts.assignment(organizer, booking.id())).isInstanceOf(DomainException.class);
    organizations.membership(organizer, org, volunteer.id(), false, false, true);
    organizations.accept(volunteer, organizations.invite(organizer, org, false, false, null).token());
    assertThat(contacts.member(organizer, org, volunteer.id()).phone()).isNull();
  }

  @Test
  void saveContact_EventOnlyNonmember_LimitsSharingToConfirmedEventAndClearsOnLastCancellation() throws Exception {
    String host = "eventhost@example.test", email = "eventvolunteer@example.test";
    var account = accounts.register("eventhost", "Host", PASSWORD, host, code(null, host), "local");
    var person = accounts.register("eventvolunteer", "Volunteer", PASSWORD, email, code(null, email), "local");
    var manager = new Actor(account.id(), null, false, true);
    var user = new Actor(person.id(), null, false, true);
    UUID org = organizations.create(manager, "Festival").id();
    String date = LocalDate.now().plusDays(7).toString();
    UUID[] events = new UUID[2], shifts = new UUID[2], bookings = new UUID[2];
    UUID extraShift = null;
    for (int i = 0; i < 2; i++) {
      String title = "Welcome " + i;
      var event =
          staffing.saveEvent(manager, new EventInput(null, org, title, "", "", date, "UTC", "PRIVATE", false, null));
      events[i] = event.id();
      var job = staffing.saveJob(manager, new JobInput(null, event.id(), "Welcome team", "", ""));
      if (i == 0) {
        extraShift =
            staffing
                .saveShift(manager, new ShiftInput(null, job.id(), date + "T12:00:00Z", date + "T13:00:00Z", 2))
                .id();
      }
      shifts[i] =
          staffing
              .saveShift(
                  manager, new ShiftInput(null, job.id(), date + "T1" + i + ":00:00Z", date + "T1" + i + ":30:00Z", 2))
              .id();
      staffing.saveEvent(
          manager, new EventInput(event.id(), org, title, "", "", date, "UTC", "PRIVATE", true, event.revision()));
      invitations.accept(user, invitations.create(manager, event.id(), false).token());
      assertThatThrownBy(
              () -> contacts.save(user, 0, "555-0101", email, List.of(), List.of(), List.of(event.id()), List.of()))
          .isInstanceOf(DomainException.class);
      bookings[i] = staffing.signup(user, shifts[i], user.id(), UUID.randomUUID(), false).id();
    }
    contacts.save(user, 0, "555-0101", email, List.of(), List.of(), List.of(events[0]), List.of());
    assertThat(contacts.profile(user).events()).hasSize(2);
    assertThat(contacts.assignment(manager, bookings[0])).isEqualTo(new Contacts.Contact("555-0101", null));
    assertThat(contacts.assignment(manager, bookings[1])).isEqualTo(new Contacts.Contact(null, null));
    assertThat(contacts.member(manager, org, user.id())).isEqualTo(new Contacts.Contact(null, null));
    contacts.save(user, 1, "555-0101", email, List.of(), List.of(), List.of(), List.of(events[0]));
    assertThat(contacts.assignment(manager, bookings[0])).isEqualTo(new Contacts.Contact(null, email));
    var extra = staffing.signup(user, extraShift, user.id(), UUID.randomUUID(), false);
    assertThat(contacts.profile(user).events()).hasSize(2);
    staffing.cancel(user, bookings[0], false);
    assertThat(contacts.assignment(manager, extra.id())).isEqualTo(new Contacts.Contact(null, email));
    staffing.cancel(user, extra.id(), false);
    var again = staffing.signup(user, shifts[0], user.id(), UUID.randomUUID(), false);
    assertThat(contacts.assignment(manager, again.id())).isEqualTo(new Contacts.Contact(null, null));
  }

  @Autowired ShiftQueue queue;

  @Autowired StaffingMailDelivery delivery;

  @Test
  void cancel_VerifiedWaitlistConsent_CreatesOneBookingAndDeliversOnce() throws Exception {
    String host = "promohost@example.test", email = "promovolunteer@example.test";
    var account = accounts.register("promohost", "Host", PASSWORD, host, code(null, host), "local");
    var person = accounts.register("promovolunteer", "Volunteer", PASSWORD, email, code(null, email), "local");
    var manager = new Actor(account.id(), null, false, true);
    var user = new Actor(person.id(), null, false, true);
    UUID org = organizations.create(manager, "Queue").id();
    organizations.accept(user, organizations.invite(manager, org, false, false, null).token());
    String date = LocalDate.now().plusDays(7).toString();
    var event =
        staffing.saveEvent(manager, new EventInput(null, org, "Welcome", "", "", date, "UTC", "PRIVATE", false, null));
    var job =
        staffing.saveJob(
            manager, new JobInput(null, event.id(), "Welcome team", "", "", null, null, new QueueRules(false, true)));
    var shift =
        staffing.saveShift(manager, new ShiftInput(null, job.id(), date + "T08:00:00Z", date + "T10:00:00Z", 1));
    staffing.saveEvent(
        manager, new EventInput(event.id(), org, "Welcome", "", "", date, "UTC", "PRIVATE", true, event.revision()));
    var booking = staffing.signup(manager, shift.id(), manager.id(), UUID.randomUUID(), false);
    var id = queue.join(user, shift.id(), UUID.randomUUID(), List.of(), false, null);
    assertThat(queue.list(user, null, 0).getFirst().automatic()).isFalse();
    queue.update(user, id, Action.OPT_IN, false, null);
    staffing.cancel(manager, booking.id(), false);
    staffing.cancel(manager, booking.id(), false);
    assertThat(queue.list(manager, shift.id(), 0).getFirst().status()).isEqualTo(QueueStatus.CONFIRMED);
    assertThat(db.queryForObject("select count(*) from promotion_email where id=?", Integer.class, id)).isOne();
    delivery.deliver();
    delivery.deliver();
    assertThat(inbox.read(email)).contains("Welcome team");
    assertThat(inbox.messages).isEmpty();
  }

  @Test
  void cancel_OptedInVolunteerWithTwoShifts_SendsOnePersonalNotice() throws Exception {
    String host = "cancelhost@example.test", email = "cancelvolunteer@example.test";
    var account = accounts.register("cancelhost", "Host", PASSWORD, host, code(null, host), "local");
    var person = accounts.register("cancelvolunteer", "Volunteer", PASSWORD, email, code(null, email), "local");
    var manager = new Actor(account.id(), null, false, true);
    var user = new Actor(person.id(), null, false, true);
    UUID org = organizations.create(manager, "Queue").id();
    organizations.accept(user, organizations.invite(manager, org, false, false, null).token());
    String date = LocalDate.now().plusDays(7).toString();
    var event =
        staffing.saveEvent(manager, new EventInput(null, org, "Welcome", "", "", date, "UTC", "PRIVATE", false, null));
    var job =
        staffing.saveJob(
            manager, new JobInput(null, event.id(), "Welcome team", "", "", null, null, new QueueRules(false, true)));
    var shift =
        staffing.saveShift(manager, new ShiftInput(null, job.id(), date + "T08:00:00Z", date + "T10:00:00Z", 1));
    staffing.saveEvent(
        manager, new EventInput(event.id(), org, "Welcome", "", "", date, "UTC", "PRIVATE", true, event.revision()));

    var other =
        staffing.saveShift(manager, new ShiftInput(null, job.id(), date + "T11:00:00Z", date + "T12:00:00Z", 2));
    staffing.signup(user, shift.id(), user.id(), UUID.randomUUID(), false);
    staffing.signup(user, other.id(), user.id(), UUID.randomUUID(), false);
    staffing.signup(manager, other.id(), manager.id(), UUID.randomUUID(), false);
    var selection = new Cancellations.Selection(List.of(event.id()), null);
    assertThat(cancellations.preview(manager, selection).emails()).isZero();
    notices.subscribe(user, true, null);
    var impact = cancellations.preview(manager, selection);
    assertThat(impact.emails()).isOne();
    cancellations.cancel(manager, selection, impact.version(), "Storm");
    delivery.deliver();
    delivery.deliver();
    assertThat(inbox.read(email)).contains("Welcome", "Storm");
    assertThat(inbox.messages).isEmpty();
    assertThat(notices.read(manager, 0).notices()).hasSize(1);
    notices.subscribe(user, false, null);
    assertThat(notices.read(user, 0).subscribed()).isFalse();
  }

  @Test
  void saveEvent_MultipleCommitments_SendsOneOptedInNoticeWithPrivateConflictWarning(@Autowired Supplies supplies)
      throws Exception {
    String host = "movehost@example.test", email = "movevolunteer@example.test";
    var account = accounts.register("movehost", "Host", PASSWORD, host, code(null, host), "local");
    var person = accounts.register("movevolunteer", "Volunteer", PASSWORD, email, code(null, email), "local");
    var manager = new Actor(account.id(), null, false, true);
    var user = new Actor(person.id(), null, false, true);
    UUID org = organizations.create(manager, "Queue").id();
    organizations.accept(user, organizations.invite(manager, org, false, false, null).token());
    String date = LocalDate.now().plusDays(7).toString();
    var event =
        staffing.saveEvent(manager, new EventInput(null, org, "Welcome", "", "", date, "UTC", "PRIVATE", false, null));
    var job =
        staffing.saveJob(
            manager, new JobInput(null, event.id(), "Welcome team", "", "", null, null, new QueueRules(false, true)));
    var shift =
        staffing.saveShift(manager, new ShiftInput(null, job.id(), date + "T08:00:00Z", date + "T10:00:00Z", 1));
    staffing.saveEvent(
        manager, new EventInput(event.id(), org, "Welcome", "", "", date, "UTC", "PRIVATE", true, event.revision()));

    var other =
        staffing.saveShift(manager, new ShiftInput(null, job.id(), date + "T11:00:00Z", date + "T12:00:00Z", 2));
    staffing.signup(user, shift.id(), user.id(), UUID.randomUUID(), false);
    staffing.signup(user, other.id(), user.id(), UUID.randomUUID(), false);
    staffing.signup(manager, other.id(), manager.id(), UUID.randomUUID(), false);

    var item = supplies.save(manager, new SupplyInput(event.id(), null, null, "Table", "", true, 3));
    supplies.commit(user, List.of(new SupplySelection(item, 0, 0, date)), 2);
    var next = LocalDate.parse(date).plusDays(1).toString();
    var extra =
        staffing.saveEvent(
            manager, new EventInput(null, org, "Private other", "", "", next, "UTC", "PRIVATE", false, null));
    var role = staffing.saveJob(manager, new JobInput(null, extra.id(), "Secret job", "", ""));
    var overlap =
        staffing.saveShift(manager, new ShiftInput(null, role.id(), next + "T08:00:00Z", next + "T09:00:00Z", 1));
    staffing.saveEvent(
        manager,
        new EventInput(extra.id(), org, extra.title(), "", "", next, "UTC", "PRIVATE", true, extra.revision()));
    staffing.signup(user, overlap.id(), user.id(), UUID.randomUUID(), false);
    notices.subscribe(user, true, null);
    var current = staffing.event(manager, event.id());
    staffing.saveEvent(
        manager,
        new EventInput(event.id(), org, event.title(), "", "", next, "UTC", "PRIVATE", true, current.revision()));
    delivery.deliver();
    delivery.deliver();
    assertThat(inbox.read(email))
        .contains("Table", "08:00", "11:00", "conflicts")
        .doesNotContain("Secret job", "Private other");
    assertThat(inbox.messages).isEmpty();
    assertThat(notices.read(manager, 0).notices()).hasSize(1);
  }

  @Test
  void claimGuest_EmailEnabled_RequiresScopedProofAndIssuesPrivateSession(@Autowired ManagedGuests managed)
      throws Exception {
    String contact = "claimhost@example.test", email = "claimant@example.test";
    var user = accounts.register("claimhost", "Host", PASSWORD, contact, code(null, contact), "local");
    var manager = new Actor(user.id(), null, false, true);
    var org = organizations.create(manager, "Claim test").id();
    var date = LocalDate.now().plusDays(7).toString();
    var event =
        staffing.saveEvent(manager, new EventInput(null, org, "Welcome", "", "", date, "UTC", "PRIVATE", false, null));
    var job = staffing.saveJob(manager, new JobInput(null, event.id(), "Help", "", ""));
    var shift =
        staffing.saveShift(manager, new ShiftInput(null, job.id(), date + "T09:00:00Z", date + "T10:00:00Z", 1));
    staffing.saveEvent(
        manager, new EventInput(event.id(), org, "Welcome", "", "", date, "UTC", "PRIVATE", true, event.revision()));
    var id =
        managed.assign(
            manager, new Assignment(event.id(), UUID.randomUUID(), "Visitor", null, shift.id(), List.of(), null, null));
    var token = managed.issue(manager, event.id(), id, false);
    var key = Accounts.secret();
    assertThatThrownBy(() -> managed.claim(token, key, email, "000000", "local")).isInstanceOf(DomainException.class);
    managed.requestCode("claim:" + token, email, "local");
    var code = inbox.read(email).split("code is ")[1].split("\\s")[0];
    managed.claim(token, key, email, code, "local");
    assertThat(guests.portal(key, 10, 0).emailVerified()).isTrue();
    assertThat(inbox.read(email)).contains("/guest#key=" + key);
  }

  @Test
  void assignment_SevenDaysAfterEvent_HidesBothConsentSourcesAndRemovesOnlyEventSharing(
      @Autowired RetentionService retention) throws Exception {
    String host = "retention-host@example.test", member = "retention-member@example.test";
    var account = accounts.register("retentionhost", "Host", PASSWORD, host, code(null, host), "local");
    var person = accounts.register("retentionmember", "Member", PASSWORD, member, code(null, member), "local");
    var organizer = new Actor(account.id(), null, false, true);
    var volunteer = new Actor(person.id(), null, false, true);
    UUID org = organizations.create(organizer, "First").id();
    organizations.accept(volunteer, organizations.invite(organizer, org, false, false, null).token());
    contacts.save(volunteer, 0, "555-0100", member, List.of(org), List.of(), List.of(), List.of());
    String date = LocalDate.now().plusDays(7).toString();
    var event =
        staffing.saveEvent(
            organizer, new EventInput(null, org, "Welcome", "", "", date, "UTC", "PRIVATE", false, null));
    var job = staffing.saveJob(organizer, new JobInput(null, event.id(), "Welcome team", "", ""));
    var shift =
        staffing.saveShift(organizer, new ShiftInput(null, job.id(), date + "T08:00:00Z", date + "T10:00:00Z", 2));
    staffing.saveEvent(
        organizer, new EventInput(event.id(), org, "Welcome", "", "", date, "UTC", "PRIVATE", true, event.revision()));
    var booking = staffing.signup(volunteer, shift.id(), volunteer.id(), UUID.randomUUID(), false);
    assertThat(contacts.assignment(organizer, booking.id())).isEqualTo(new Contacts.Contact("555-0100", null));
    contacts.save(volunteer, 1, "555-0100", member, List.of(org), List.of(), List.of(), List.of(event.id()));
    assertThat(contacts.assignment(organizer, booking.id())).isEqualTo(new Contacts.Contact("555-0100", member));

    db.update(
        "UPDATE event SET starts_at=now()-interval '8 days',ends_at=now()-interval '7 days' WHERE id=?", event.id());
    assertThat(contacts.assignment(organizer, booking.id())).isEqualTo(new Contacts.Contact(null, null));
    assertThat(contacts.profile(volunteer).events()).isEmpty();
    assertThatThrownBy(() ->
            contacts.save(volunteer, 2, "555-0100", member, List.of(org), List.of(), List.of(), List.of(event.id())))
        .isInstanceOf(DomainException.class);
    retention.cleanup();
    assertThat(
            db.queryForObject("SELECT count(*) FROM event_contact_consent WHERE event_id=?", Integer.class, event.id()))
        .isZero();
    assertThat(contacts.member(organizer, org, volunteer.id()).phone()).isEqualTo("555-0100");
  }

  @Autowired MemberInvitations memberMail;

  private Actor verifiedMember(String username) {
    // Seed an already verified address with this class's synthetic key. Invitation tests
    // must not consume the shared verification-code quota used by the account tests.
    var account = accounts.register(username, username, PASSWORD, "local");
    var cipher = new ContactCipher(new byte[32], "RallyBoro account email v1");
    transactions.executeWithoutResult(status ->
        data.credentials()
            .findById(account.id())
            .orElseThrow()
            .setVerifiedEmail(cipher.encrypt(account.id(), username + "@example.test")));
    return new Actor(account.id(), null, false, true);
  }

  private EventData upcoming(Actor manager, UUID org, int days) {
    return staffing.saveEvent(
        manager,
        new EventInput(
            null,
            org,
            "Garden",
            "",
            "",
            LocalDate.now(ZoneOffset.UTC).plusDays(days).toString(),
            "UTC",
            "PRIVATE",
            false,
            null));
  }

  @Test
  void queue_OverlappingSeriesScopes_SendsOnceAndUnsubscribesOnlyOriginalConsent() throws Exception {
    var owner = verifiedMember("mailowner");
    var user = verifiedMember("mailmember");
    var org = organizations.create(owner, "Garden volunteers").id();
    var other = organizations.create(user, "Other group").id();
    organizations.accept(user, organizations.invite(owner, org, false, false, null).token());
    var source = upcoming(owner, org, 10);
    organizations.eventManager(owner, source.id(), user.id(), true);
    assertThatThrownBy(() -> memberMail.preview(user, source.id(), InvitationScope.THIS))
        .isInstanceOf(DomainException.class);
    var agent = new Actor(owner.id(), org, true, true);
    assertThatThrownBy(() -> memberMail.preview(agent, source.id(), InvitationScope.ALL))
        .isInstanceOf(DomainException.class);
    assertThat(memberMail.preview(owner, source.id(), InvitationScope.ALL).recipients()).isEmpty();
    memberMail.subscribe(user, org, true);
    memberMail.subscribe(user, other, true);
    var copies =
        staffing.addEventDates(
            owner,
            source.id(),
            source.revision(),
            List.of(
                LocalDate.now(ZoneOffset.UTC).plusDays(11).toString(),
                LocalDate.now(ZoneOffset.UTC).plusDays(12).toString()));
    var second = copies.getFirst();
    staffing.saveEvent(
        owner,
        new EventInput(
            second.id(), org, "Second", "", "", second.eventDate(), "UTC", "PRIVATE", false, second.revision()));
    var following = memberMail.preview(owner, second.id(), InvitationScope.FOLLOWING);
    assertThat(following.body()).contains(second.id().toString()).doesNotContain(source.id().toString());
    var preview = memberMail.preview(owner, source.id(), InvitationScope.ALL);
    assertThat(preview.recipients()).extracting(MemberInvitations.Recipient::id).containsExactly(user.id());
    assertThat(preview.body()).doesNotContain(copies.getLast().id().toString(), "@example.test");
    assertThatThrownBy(() ->
            memberMail.queue(owner, source.id(), InvitationScope.ALL, false, List.of(owner.id()), preview.revision()))
        .isInstanceOf(DomainException.class);
    assertThat(
            memberMail.queue(
                owner, source.id(), InvitationScope.ALL, false, List.of(user.id(), user.id()), preview.revision()))
        .isOne();
    assertThatThrownBy(() ->
            memberMail.queue(owner, source.id(), InvitationScope.ALL, false, List.of(user.id()), preview.revision()))
        .isInstanceOf(DomainException.class);
    assertThat(memberMail.preview(owner, second.id(), InvitationScope.THIS).recipients()).isEmpty();
    delivery.deliver();
    delivery.deliver();
    var body = inbox.read("mailmember@example.test");
    assertThat(body)
        .contains("/events/" + source.id(), "/events/" + second.id())
        .doesNotContain(copies.getLast().id().toString());
    assertThat(inbox.messages).isEmpty();
    assertThat(organizations.audit(owner, org, 10, 0).getFirst().recipientCount()).isOne();
    String[] link = body.split("#unsubscribe=")[1].split("[.]");
    UUID consent = UUID.fromString(link[0]);
    assertThatThrownBy(() -> memberMail.unsubscribe(consent, "invalid")).isInstanceOf(DomainException.class);
    memberMail.unsubscribe(consent, link[1]);
    assertThat(memberMail.preferences(user).subscribed()).containsExactly(other);
    memberMail.subscribe(user, org, true);
    memberMail.unsubscribe(consent, link[1]);
    assertThat(memberMail.preferences(user).subscribed()).contains(org, other);
  }

  @Test
  void deliver_ConsentWithdrawnBetweenAttempts_StopsRetryAndReleasesReservation() {
    var owner = verifiedMember("retryhost");
    UUID org = organizations.create(owner, "Garden group").id();
    memberMail.subscribe(owner, org, true);
    var event = upcoming(owner, org, 14);
    var preview = memberMail.preview(owner, event.id(), InvitationScope.THIS);
    memberMail.queue(owner, event.id(), InvitationScope.THIS, true, List.of(), preview.revision());
    inbox.unavailableRecipient = "retryhost@example.test";
    try {
      delivery.deliver();
    } finally {
      inbox.unavailableRecipient = null;
    }
    assertThat(memberMail.preview(owner, event.id(), InvitationScope.THIS).recipients()).isEmpty();
    memberMail.subscribe(owner, org, false);
    assertThat(
            db.update(
                "UPDATE member_invitation_mail SET due_at = now() "
                    + "WHERE user_id = ? AND attempts = 1 AND due_at IS NOT NULL",
                owner.id()))
        .isOne();
    delivery.deliver();
    delivery.deliver();
    assertThat(inbox.messages).isEmpty();
    memberMail.subscribe(owner, org, true);
    assertThat(memberMail.preview(owner, event.id(), InvitationScope.THIS).recipients()).hasSize(1);
  }

  @Test
  void deliver_AddressChangedAndConsentRenewed_DoesNotForwardOldInvitation() throws Exception {
    var owner = verifiedMember("addresshost");
    var user = verifiedMember("originalmember");
    UUID org = organizations.create(owner, "Garden group").id();
    organizations.accept(user, organizations.invite(owner, org, false, false, null).token());
    memberMail.subscribe(user, org, true);
    var event = upcoming(owner, org, 14);
    String next = "replacementmember@example.test";
    String proof = code(user, next);
    transactions.executeWithoutResult(status -> {
      var preview = memberMail.preview(owner, event.id(), InvitationScope.THIS);
      memberMail.queue(owner, event.id(), InvitationScope.THIS, true, List.of(), preview.revision());
      accounts.changeEmail(user, PASSWORD, next, proof, "local");
      assertThat(memberMail.preferences(user).subscribed()).isEmpty();
      memberMail.subscribe(user, org, true);
    });
    assertThat(inbox.read("originalmember@example.test")).contains("recovery address was changed");
    delivery.deliver();
    assertThat(inbox.messages).isEmpty();
    assertThat(memberMail.preview(owner, event.id(), InvitationScope.THIS).recipients()).hasSize(1);
  }

  @Test
  void deliver_RemovedMemberOrCancelledDate_SuppressesPendingInvitations() {
    var owner = verifiedMember("removalhost");
    var user = verifiedMember("removedmember");
    UUID org = organizations.create(owner, "Garden group").id();
    organizations.accept(user, organizations.invite(owner, org, false, false, null).token());
    memberMail.subscribe(user, org, true);
    var event = upcoming(owner, org, 14);
    var other = upcoming(owner, org, 15);
    memberMail.subscribe(owner, org, true);
    transactions.executeWithoutResult(status -> {
      var preview = memberMail.preview(owner, event.id(), InvitationScope.THIS);
      memberMail.queue(owner, event.id(), InvitationScope.THIS, false, List.of(user.id()), preview.revision());
      var second = memberMail.preview(owner, other.id(), InvitationScope.THIS);
      memberMail.queue(owner, other.id(), InvitationScope.THIS, false, List.of(owner.id()), second.revision());
      organizations.membership(owner, org, user.id(), false, false, true);
      var selection = new Cancellations.Selection(List.of(other.id()), null);
      var impact = cancellations.preview(owner, selection);
      cancellations.cancel(owner, selection, impact.version(), "Storm");
    });
    delivery.deliver();
    assertThat(inbox.messages).isEmpty();
  }

  @Test
  void deliver_ConsentWithdrawnOrSenderDemoted_SkipsQueuedInvitation() throws Exception {
    var owner = verifiedMember("permissionhost");
    var sender = verifiedMember("permissionsender");
    UUID org = organizations.create(owner, "Garden group").id();
    organizations.accept(sender, organizations.invite(owner, org, false, true, null).token());
    memberMail.subscribe(owner, org, true);
    var event = upcoming(owner, org, 14);
    for (boolean withdraw : List.of(true, false)) {
      transactions.executeWithoutResult(status -> {
        var preview = memberMail.preview(sender, event.id(), InvitationScope.THIS);
        memberMail.queue(sender, event.id(), InvitationScope.THIS, true, List.of(), preview.revision());
        if (withdraw) {
          memberMail.subscribe(owner, org, false);
        } else {
          organizations.membership(owner, org, sender.id(), false, false, false);
        }
      });
      delivery.deliver();
      memberMail.subscribe(owner, org, true);
      assertThat(inbox.messages).isEmpty();
    }
  }

  @Test
  void preview_FiveInvitationsInRollingDay_LeavesOtherOrganizationsAndMembersEligible() throws Exception {
    var owner = verifiedMember("limithost");
    var user = verifiedMember("limitmember");
    UUID org = organizations.create(owner, "Large group").id();
    organizations.accept(user, organizations.invite(owner, org, false, false, null).token());
    memberMail.subscribe(owner, org, true);
    memberMail.subscribe(user, org, true);
    for (int day = 1; day <= 5; day++) {
      var event = upcoming(owner, org, day);
      var preview = memberMail.preview(owner, event.id(), InvitationScope.THIS);
      memberMail.queue(owner, event.id(), InvitationScope.THIS, false, List.of(user.id()), preview.revision());
    }
    delivery.deliver();
    for (int i = 0; i < 5; i++) {
      inbox.read("limitmember@example.test");
    }
    var next = upcoming(owner, org, 7);
    assertThat(memberMail.preview(owner, next.id(), InvitationScope.THIS).recipients())
        .extracting(MemberInvitations.Recipient::id)
        .containsExactly(owner.id());
    UUID other = organizations.create(user, "Another group").id();
    memberMail.subscribe(user, other, true);
    assertThat(memberMail.preview(user, upcoming(user, other, 7).id(), InvitationScope.THIS).recipients()).hasSize(1);
    db.update(
        "UPDATE member_invitation_mail SET reserved_at = now() - interval '25 hours' WHERE user_id = ?", user.id());
    assertThat(memberMail.preview(owner, next.id(), InvitationScope.THIS).recipients()).hasSize(2);
  }

  @Test
  void preview_ShiftAndSupplyCommitments_ExcludesBothMembers(@Autowired Supplies supplies) throws Exception {
    var manager = verifiedMember("supplieshost");
    var user = verifiedMember("suppliesmember");
    UUID org = organizations.create(manager, "Fair").id();
    organizations.accept(user, organizations.invite(manager, org, false, false, null).token());
    memberMail.subscribe(manager, org, true);
    memberMail.subscribe(user, org, true);
    var event = upcoming(manager, org, 10);
    var date = event.eventDate();
    var job = staffing.saveJob(manager, new JobInput(null, event.id(), "Welcome team", "", ""));
    var shift =
        staffing.saveShift(manager, new ShiftInput(null, job.id(), date + "T08:00:00Z", date + "T10:00:00Z", 2));
    staffing.saveEvent(
        manager, new EventInput(event.id(), org, "Garden", "", "", date, "UTC", "PRIVATE", true, event.revision()));
    var item = supplies.save(manager, new SupplyInput(event.id(), null, null, "Table", "", true, 3));
    var before = memberMail.preview(manager, event.id(), InvitationScope.THIS);
    assertThat(before.recipients()).hasSize(2);
    supplies.commit(user, List.of(new SupplySelection(item, 0, 0, date)), 2);
    staffing.signup(manager, shift.id(), manager.id(), UUID.randomUUID(), false);
    assertThat(memberMail.preview(manager, event.id(), InvitationScope.THIS).recipients()).isEmpty();
    assertThatThrownBy(() ->
            memberMail.queue(manager, event.id(), InvitationScope.THIS, false, List.of(user.id()), before.revision()))
        .isInstanceOf(DomainException.class);
  }
}
