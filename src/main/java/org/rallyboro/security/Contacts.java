package org.rallyboro.security;

import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.rallyboro.persistence.MembershipEntity;
import org.rallyboro.persistence.MembershipId;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.staffing.DomainException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class Contacts {
  public record Contact(String phone, String email) {}
  public record Sharing(UUID organizationId, String organizationName, boolean phone, boolean email) {}
  public record Profile(int revision, Contact contact, List<Sharing> sharing) {}

  private final PersistenceRepositories data;
  private final Access access;
  private final ContactCipher phones;
  private final ContactCipher emails;

  public Contacts(PersistenceRepositories data, Access access,
      @Value("${rallyboro.contact.key:${rallyboro.email.key:}}") String key) {
    this.data = data;
    this.access = access;
    byte[] master = key.isBlank() ? null : Base64.getDecoder().decode(key);
    phones = master == null ? null : new ContactCipher(master, "RallyBoro shared phone v1");
    emails = master == null ? null : new ContactCipher(master, "RallyBoro shared email v1");
  }

  public Profile profile(Actor actor) {
    Access.requireSession(actor);
    if (phones == null) return null;
    var user = data.users().findById(actor.id()).orElseThrow();
    var sharing = data.memberships().findByIdUserId(actor.id()).stream()
        .map(m -> new Sharing(m.getId().getOrganizationId(), m.getOrganization().getName(),
            m.isSharePhone(), m.isShareEmail())).toList();
    return new Profile(user.getContactRevision(),
        new Contact(phones.decrypt(actor.id(), user.getContactPhone()),
            emails.decrypt(actor.id(), user.getContactEmail())), sharing);
  }

  @Transactional
  public boolean save(Actor actor, int revision, String phone, String email,
      List<UUID> sharePhone, List<UUID> shareEmail) {
    Access.requireSession(actor);
    if (phones == null) throw new DomainException("FEATURE_DISABLED", "Contact storage is disabled.");
    String number = phone == null || phone.isBlank() ? null : phone.strip();
    if (number != null && (!number.matches("[+0-9(). x-]{3,40}")
        || number.chars().filter(Character::isDigit).count() < 3))
      throw new DomainException("INVALID_INPUT", "Check your phone number.");
    String address = email == null || email.isBlank() ? null : AccountMail.address(email);
    var user = data.users().lockById(actor.id()).orElseThrow();
    if (user.getContactRevision() != revision)
      throw new DomainException("CONFLICT", "Your contact details changed. Reload before saving.");
    var memberships = data.memberships().findByIdUserId(actor.id());
    var ids = memberships.stream().map(m -> m.getId().getOrganizationId()).toList();
    if (!ids.containsAll(shareEmail) || !ids.containsAll(sharePhone)) Access.denied();
    for (var membership : memberships) {
      var member = data.memberships().lockById(membership.getId()).orElseThrow();
      UUID org = member.getId().getOrganizationId();
      member.setSharing(number != null && sharePhone.contains(org),
          address != null && shareEmail.contains(org));
    }
    user.setContact(phones.encrypt(actor.id(), number), emails.encrypt(actor.id(), address));
    return true;
  }

  public Contact member(Actor actor, UUID org, UUID user) {
    Access.requireSession(actor);
    if (!access.manageOrganization(actor, org)) Access.denied();
    return shared(org, user);
  }

  public Contact assignment(Actor actor, UUID registrationId) {
    Access.requireSession(actor);
    var row = data.registrations().findById(registrationId)
        .filter(r -> r.getStatus().equals("CONFIRMED"))
        .orElseThrow(() -> new DomainException("NOT_FOUND", "Assignment unavailable."));
    var event = row.getShift().getJob().getEvent();
    access.requireEvent(actor, event.getId(), event.getOrganizationId());
    return shared(event.getOrganizationId(), row.getParticipant().getUserId());
  }

  private Contact shared(UUID org, UUID id) {
    MembershipEntity member = data.memberships().findById(new MembershipId(id, org)).orElse(null);
    if (phones == null || member == null) return new Contact(null, null);
    return new Contact(
        member.isSharePhone() ? phones.decrypt(id, member.getUser().getContactPhone()) : null,
        member.isShareEmail() ? emails.decrypt(id, member.getUser().getContactEmail()) : null);
  }
}
