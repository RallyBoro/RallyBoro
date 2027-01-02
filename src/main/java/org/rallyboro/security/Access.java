package org.rallyboro.security;

import java.security.Principal;
import java.util.UUID;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.persistence.EventAttendeeId;
import org.rallyboro.persistence.EventManagerId;
import org.rallyboro.persistence.MembershipId;
import org.rallyboro.persistence.OrganizationEntity;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.staffing.DomainException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional(readOnly = true)
public class Access {
  private final PersistenceRepositories data;

  private final boolean personalHosting;

  public Access(
      PersistenceRepositories data, @Value("${rallyboro.personal-hosting-enabled:false}") boolean personalHosting) {
    this.personalHosting = personalHosting;
    this.data = data;
  }

  public record Actor(UUID id, UUID organizationId, boolean agent, boolean writeEnabled, Integer localVersion) {
    public boolean personalKey() {
      return agent && organizationId == null;
    }

    public Actor(UUID id, UUID organizationId, boolean agent, boolean writeEnabled) {
      this(id, organizationId, agent, writeEnabled, null);
    }
  }

  /** A display label only, never a credential. */
  public static String reference(UUID scope, UUID user) {
    return SecurityConfig.digest(scope + ":" + user).substring(0, 10);
  }

  public Actor actor(Principal principal) {
    if (principal == null || principal instanceof AnonymousAuthenticationToken) {
      throw new DomainException(DomainErrorCode.UNAUTHENTICATED, "Please sign in.");
    }
    if (principal instanceof UsernamePasswordAuthenticationToken auth && auth.getPrincipal() instanceof Actor actor) {
      return actor;
    }
    if (principal instanceof Authentication auth && auth.getPrincipal() instanceof AccountUser user) {
      var stored = data.users().findById(user.id());
      if (stored.isEmpty()
          || stored.get().isDeleted()
          || stored.get().getAuthVersion() != user.version()
          || data.guests().existsById(user.id())) {
        throw new DomainException(DomainErrorCode.UNAUTHENTICATED, "Please sign in again.");
      }
      return new Actor(user.id(), null, false, true, user.version());
    }
    if (principal instanceof Authentication auth && auth.getPrincipal() instanceof SocialAccounts.Session social) {
      var identity = data.identities().findByLinkId(social.linkId());
      if (identity.isPresent() && !data.guests().existsById(identity.get().getUserId())) {
        return new Actor(identity.get().getUserId(), null, false, true);
      }
    }
    throw new DomainException(DomainErrorCode.UNAUTHENTICATED, "Please sign in.");
  }

  public boolean personalHosting(Actor actor) {
    return personalHosting && !actor.agent();
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public UUID personalWorkspace(Actor actor) {
    if (!personalHosting(actor)) {
      Access.denied();
    }
    var existing = data.organizations().findByPersonalOwnerId(actor.id());
    if (existing.isPresent()) {
      return existing.get().getId();
    }
    // Serialize first use with account deletion and other creation requests.
    var owner = data.users().lockActive(actor.id());
    return data.organizations()
        .findByPersonalOwnerId(actor.id())
        .orElseGet(() -> {
          var created = data.organizations().persist(OrganizationEntity.personal(owner));
          data.organizations().flush();
          return created;
        })
        .getId();
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void lockActivePersonalOwner(Actor actor, OrganizationEntity lockedWorkspace) {
    if (lockedWorkspace.getPersonalOwnerId() != null) {
      if (!personalHosting(actor) || !actor.id().equals(lockedWorkspace.getPersonalOwnerId())) {
        denied();
      }
      data.users().lockActive(actor.id());
    }
  }

  public boolean personalOwner(Actor actor, UUID org) {
    return personalHosting(actor)
        && data.organizations()
            .findById(org)
            .map(workspace -> actor.id().equals(workspace.getPersonalOwnerId()))
            .orElse(false)
        && data.users().findById(actor.id()).filter(user -> !user.isDeleted()).isPresent();
  }

  public boolean member(Actor actor, UUID org) {
    return (actor.organizationId() == null || actor.organizationId().equals(org))
        && data.memberships().existsById(new MembershipId(actor.id(), org));
  }

  public boolean participate(Actor actor, UUID event, UUID org) {
    return (actor.organizationId() == null || actor.organizationId().equals(org))
        && (member(actor, org)
            || personalOwner(actor, org)
            || data.attendees().existsById(new EventAttendeeId(event, actor.id())));
  }

  public boolean organizer(Actor actor, UUID org) {
    if (actor.personalKey() || !member(actor, org)) {
      return personalOwner(actor, org);
    }
    var membership = data.memberships().findById(new MembershipId(actor.id(), org)).orElseThrow();
    return membership.isCanManage() || membership.isCanOrganize();
  }

  public boolean manageOrganization(Actor actor, UUID org) {
    return !actor.personalKey()
        && member(actor, org)
        && data.memberships().existsByIdUserIdAndIdOrganizationIdAndCanManageTrue(actor.id(), org);
  }

  public void requireOrganizationManagerSession(Actor actor, UUID organizationId) {
    requireSession(actor);
    if (!manageOrganization(actor, organizationId)) {
      denied();
    }
  }

  public boolean manageEvent(Actor actor, UUID event, UUID org) {
    if (actor.personalKey()) {
      return false;
    }
    if (organizer(actor, org)) {
      return true;
    }
    if (!data.managers().existsById(new EventManagerId(event, actor.id()))) {
      return false;
    }
    return member(actor, org)
        || (personalHosting(actor)
            && data.organizations().findById(org).map(workspace -> workspace.getPersonalOwnerId() != null).orElse(false)
            && data.attendees().existsById(new EventAttendeeId(event, actor.id())));
  }

  public void requireEvent(Actor actor, UUID event, UUID org) {
    if (!manageEvent(actor, event, org)) {
      denied();
    }
  }

  public boolean memberList(Actor actor, UUID org) {
    return !actor.personalKey()
        && member(actor, org)
        && (organizer(actor, org) || data.managers().existsByIdUserIdAndEventOrganizationId(actor.id(), org));
  }

  public void requireOrganizer(Actor actor, UUID org) {
    if (!organizer(actor, org)) {
      denied();
    }
  }

  public void write(Actor actor) {
    if (!actor.writeEnabled()) {
      denied();
    }
  }

  public void session(Actor actor) {
    requireSession(actor);
  }

  public static void requireSession(Actor actor) {
    if (actor.agent()) {
      denied();
    }
  }

  public static void denied() {
    throw new DomainException(DomainErrorCode.FORBIDDEN, "You do not have access to this action.");
  }
}
