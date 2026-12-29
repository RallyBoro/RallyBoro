package org.rallyboro.security;

import java.io.Serializable;
import java.security.Principal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.persistence.ExternalIdentityEntity;
import org.rallyboro.persistence.ExternalIdentityId;
import org.rallyboro.persistence.ParticipantEntity;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.UserEntity;
import org.rallyboro.staffing.DomainException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class SocialAccounts {
  public record Session(UUID linkId) implements Serializable, Principal {
    @Override
    public String getName() {
      return linkId.toString();
    }
  }

  public record Method(UUID id, String provider, boolean current) {}

  public record Methods(boolean password, List<Method> linked) {}

  private final PersistenceRepositories data;
  private final Access access;
  private final boolean local;

  public SocialAccounts(
      PersistenceRepositories data, Access access, @Value("${rallyboro.local-accounts:true}") boolean local) {
    this.data = data;
    this.access = access;
    this.local = local;
  }

  @Transactional(readOnly = true)
  public Optional<Session> login(ExternalIdentityId id) {
    return data.identities()
        .findById(id)
        .filter(link -> !data.guests().existsById(link.getUserId()))
        .map(link -> new Session(link.getLinkId()));
  }

  public Session enroll(ExternalIdentityId id, String name) {
    if (name == null || name.isBlank() || name.length() > 80) {
      throw new DomainException(DomainErrorCode.INVALID_INPUT, "Enter a display name of 1–80 characters.");
    }
    if (data.identities().existsById(id)) {
      throw conflict();
    }
    var user = new UserEntity(UUID.randomUUID());
    user.setDisplayName(name.strip());
    data.users().persist(user);
    var participant = new ParticipantEntity(user.getId());
    participant.setUserId(user.getId());
    data.participants().persist(participant);
    return attach(id, user.getId());
  }

  private Session attach(ExternalIdentityId id, UUID owner) {
    var identity = new ExternalIdentityEntity(id);
    identity.setUserId(owner);
    // Insert only. A competing registration must never reassign the identity.
    data.identities().persist(identity);
    data.identities().flush();
    return new Session(identity.getLinkId());
  }

  private static DomainException conflict() {
    return new DomainException(DomainErrorCode.CONFLICT, "That sign-in method is already connected.");
  }

  public UUID owner(Authentication auth) {
    var actor = access.actor(auth);
    Access.requireSession(actor);
    return actor.id();
  }

  private UUID lockOwner(Authentication auth) {
    UUID user = owner(auth);
    data.users().lockById(user).orElseThrow();
    // Recheck after waiting for concurrent disconnects or password resets.
    if (!owner(auth).equals(user)) {
      Access.denied();
    }
    return user;
  }

  public void link(Authentication auth, ExternalIdentityId identity) {
    UUID user = lockOwner(auth);
    if (data.identities().existsById(identity)) {
      throw conflict();
    }
    attach(identity, user);
  }

  @Transactional(readOnly = true)
  public Methods methods(Authentication auth) {
    UUID user = owner(auth);
    var linked =
        data.identities().findByUserId(user).stream()
            .map(link ->
                new Method(
                    link.getLinkId(),
                    SocialProviders.label(link.getId()),
                    new Session(link.getLinkId()).equals(auth.getPrincipal())))
            .toList();
    return new Methods(local && data.credentials().existsById(user), linked);
  }

  public void disconnect(Authentication auth, UUID linkId) {
    UUID user = lockOwner(auth);
    // The current sign-in method always remains available, including for passwordless users.
    if (new Session(linkId).equals(auth.getPrincipal())) {
      Access.denied();
    }
    var link =
        data.identities()
            .findByLinkId(linkId)
            .filter(item -> user.equals(item.getUserId()))
            .orElseThrow(SocialAccounts::conflict);
    data.identities().delete(link);
  }
}
