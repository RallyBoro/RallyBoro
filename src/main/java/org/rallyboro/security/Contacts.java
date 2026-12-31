package org.rallyboro.security;

import static org.rallyboro.persistence.StaffingSpecifications.confirmedEvents;

import java.time.Instant;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.domain.RegistrationStatus;
import org.rallyboro.domain.Retention;
import org.rallyboro.persistence.EventEntity_;
import org.rallyboro.persistence.MembershipEntity;
import org.rallyboro.persistence.MembershipId;
import org.rallyboro.persistence.ParticipantEntity.Consent;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.staffing.DomainException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class Contacts {
  private static final Pattern PHONE_NUMBER = Pattern.compile("[+0-9(). x-]{3,40}");

  private static final Consent PRIVATE = new Consent(false, false);

  public record Contact(String phone, String email) {}

  public record Sharing(UUID organizationId, String organizationName, boolean phone, boolean email) {}

  public record EventSharing(
      UUID eventId, String title, String date, String organizationName, boolean phone, boolean email) {}

  public record Profile(int revision, Contact contact, List<Sharing> sharing, List<EventSharing> events) {}

  private final PersistenceRepositories data;
  private final Access access;
  private final ContactCipher phones;
  private final ContactCipher emails;

  public Contacts(
      PersistenceRepositories data,
      Access access,
      @Value("${rallyboro.contact.key:${rallyboro.email.key:}}") String key) {
    this.data = data;
    this.access = access;
    byte[] master = key.isBlank() ? null : Base64.getDecoder().decode(key);
    phones = master == null ? null : new ContactCipher(master, "RallyBoro shared phone v1");
    emails = master == null ? null : new ContactCipher(master, "RallyBoro shared email v1");
  }

  public Profile profile(Actor actor) {
    Access.requireSession(actor);
    if (phones == null) {
      return null;
    }
    var user = data.users().findById(actor.id()).orElseThrow();
    var sharing =
        data.memberships().findByIdUserId(actor.id()).stream()
            .map(m ->
                new Sharing(
                    m.getId().getOrganizationId(), m.getOrganization().getName(), m.isSharePhone(), m.isShareEmail()))
            .toList();
    var permissions = data.participants().findByUserId(actor.id()).orElseThrow().getEventConsent();
    var events =
        data.events().findAll(confirmedEvents(actor.id()), Sort.by("eventDate", "title", "id")).stream()
            .map(event -> {
              var consent = permissions.getOrDefault(event.getId(), PRIVATE);
              return new EventSharing(
                  event.getId(),
                  event.getTitle(),
                  event.getEventDate().toString(),
                  event.getOrganization().getName(),
                  consent.phone(),
                  consent.email());
            })
            .toList();
    return new Profile(
        user.getContactRevision(),
        new Contact(
            phones.decrypt(actor.id(), user.getContactPhone()), emails.decrypt(actor.id(), user.getContactEmail())),
        sharing,
        events);
  }

  @Transactional
  public boolean save(
      Actor actor,
      int revision,
      String phone,
      String email,
      List<UUID> sharePhone,
      List<UUID> shareEmail,
      List<UUID> eventPhone,
      List<UUID> eventEmail) {
    Access.requireSession(actor);
    if (phones == null) {
      throw new DomainException(DomainErrorCode.FEATURE_DISABLED, "Contact storage is disabled.");
    }
    String number = phone == null || phone.isBlank() ? null : phone.strip();
    if (number != null
        && (!PHONE_NUMBER.matcher(number).matches() || number.chars().filter(Character::isDigit).count() < 3)) {
      throw new DomainException(DomainErrorCode.INVALID_INPUT, "Check your phone number.");
    }
    String address = email == null || email.isBlank() ? null : AccountMail.address(email);
    var user = data.users().lockById(actor.id()).orElseThrow();
    if (user.getContactRevision() != revision) {
      throw new DomainException(DomainErrorCode.CONFLICT, "Your contact details changed. Reload before saving.");
    }
    var participant = data.participants().findByUserId(actor.id()).orElseThrow();
    participant = data.participants().lockById(participant.getId()).orElseThrow();
    var selected = new HashSet<>(eventPhone);
    selected.addAll(eventEmail);
    if (!selected.isEmpty()) {
      var eligible =
          confirmedEvents(actor.id()).and((event, query, criteriaBuilder) -> event.get(EventEntity_.id).in(selected));
      if (data.events().count(eligible) != selected.size()) {
        Access.denied();
      }
    }
    var permissions = participant.getEventConsent();
    permissions.clear();
    for (UUID event : selected) {
      boolean phoneAllowed = number != null && eventPhone.contains(event);
      boolean emailAllowed = address != null && eventEmail.contains(event);
      if (phoneAllowed || emailAllowed) {
        permissions.put(event, new Consent(phoneAllowed, emailAllowed));
      }
    }
    var memberships = data.memberships().findByIdUserId(actor.id());
    var ids = memberships.stream().map(m -> m.getId().getOrganizationId()).toList();
    if (!ids.containsAll(shareEmail) || !ids.containsAll(sharePhone)) {
      Access.denied();
    }
    for (var membership : memberships) {
      var member = data.memberships().lockById(membership.getId()).orElseThrow();
      UUID org = member.getId().getOrganizationId();
      member.setSharing(number != null && sharePhone.contains(org), address != null && shareEmail.contains(org));
    }
    user.setContact(phones.encrypt(actor.id(), number), emails.encrypt(actor.id(), address));
    return true;
  }

  public Contact member(Actor actor, UUID org, UUID user) {
    access.requireOrganizationManagerSession(actor, org);
    return shared(org, user, PRIVATE);
  }

  public Contact assignment(Actor actor, UUID registrationId) {
    Access.requireSession(actor);
    var row =
        data.registrations()
            .findById(registrationId)
            .filter(r -> r.getStatus() == RegistrationStatus.CONFIRMED)
            .orElseThrow(() -> new DomainException(DomainErrorCode.NOT_FOUND, "Assignment unavailable."));
    var event = row.getShift().getJob().getEvent();
    access.requireEvent(actor, event.getId(), event.getOrganizationId());
    if (!event.getEndsAt().isAfter(Instant.now().minus(Retention.CONTACTS))) {
      return new Contact(null, null);
    }
    var participant = row.getParticipant();
    return shared(
        event.getOrganizationId(),
        participant.getUserId(),
        participant.getEventConsent().getOrDefault(event.getId(), PRIVATE));
  }

  private Contact shared(UUID org, UUID id, Consent event) {
    if (phones == null) {
      return new Contact(null, null);
    }
    MembershipEntity member = data.memberships().findById(new MembershipId(id, org)).orElse(null);
    boolean phone = event.phone() || (member != null && member.isSharePhone());
    boolean email = event.email() || (member != null && member.isShareEmail());
    if (!phone && !email) {
      return new Contact(null, null);
    }
    var user = data.users().findById(id).orElseThrow();
    return new Contact(
        phone ? phones.decrypt(id, user.getContactPhone()) : null,
        email ? emails.decrypt(id, user.getContactEmail()) : null);
  }
}
