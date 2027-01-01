package org.rallyboro.organization;

import static org.rallyboro.staffing.DomainException.require;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.rallyboro.RequestPages;
import org.rallyboro.domain.AccessAuditAction;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.domain.InvitationStatus;
import org.rallyboro.persistence.AccessAuditEntity;
import org.rallyboro.persistence.EventEntity;
import org.rallyboro.persistence.EventEntity_;
import org.rallyboro.persistence.EventManagerEntity;
import org.rallyboro.persistence.EventManagerId;
import org.rallyboro.persistence.InvitationEntity;
import org.rallyboro.persistence.MembershipEntity;
import org.rallyboro.persistence.MembershipId;
import org.rallyboro.persistence.OrganizationEntity;
import org.rallyboro.persistence.OrganizationLinkBlockEntity;
import org.rallyboro.persistence.OrganizationLinkBlockRepository;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.security.Accounts;
import org.rallyboro.security.SecurityConfig;
import org.rallyboro.security.TokenFormat;
import org.rallyboro.staffing.DomainException;
import org.rallyboro.staffing.EventInvitations;
import org.rallyboro.staffing.Models.Member;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class Organizations {
  private final PersistenceRepositories data;
  private final Access access;
  private final EventInvitations eventInvitations;
  private final OrganizationLinkBlockRepository blocks;

  public Organizations(
      PersistenceRepositories data,
      Access access,
      EventInvitations eventInvitations,
      OrganizationLinkBlockRepository blocks) {
    this.blocks = blocks;
    this.data = data;
    this.access = access;
    this.eventInvitations = eventInvitations;
  }

  public record OrganizationData(UUID id, String name) {}

  public record Invitation(
      UUID id,
      UUID organizationId,
      String organizationName,
      boolean canManage,
      boolean canOrganize,
      UUID eventId,
      boolean reusable,
      String expiresAt,
      InvitationStatus invitationStatus) {
    public String status() {
      return invitationStatus.name();
    }
  }

  public record InvitationGrant(String token, Invitation invitation) {}

  public record AuditEntry(
      UUID id, String actorName, String action, UUID targetId, String createdAt, Integer recipientCount) {}

  private static DomainException unavailable() {
    return new DomainException(DomainErrorCode.NOT_FOUND, "This organization is unavailable.");
  }

  private OrganizationEntity organization(UUID id, boolean lock) {
    return (lock ? data.organizations().lockById(id) : data.organizations().findById(id))
        .orElseThrow(Organizations::unavailable);
  }

  private void audit(Actor actor, UUID org, AccessAuditAction action, UUID target) {
    data.audit().persist(new AccessAuditEntity(org, actor.id(), action, target));
  }

  @Transactional
  public OrganizationData create(Actor actor, String name) {
    Access.requireSession(actor);
    require(
        name != null && !name.isBlank() && name.length() <= 120,
        DomainErrorCode.INVALID_INPUT,
        "Organization name must be 1–120 characters.");
    data.users().lockActive(actor.id());
    require(
        data.memberships().countByIdUserIdAndCanManageTrue(actor.id()) < 20,
        DomainErrorCode.LIMIT_EXCEEDED,
        "You can manage up to 20 organizations in this release.");
    var organization = new OrganizationEntity(UUID.randomUUID());
    organization.setName(name.strip());
    data.organizations().persist(organization);
    var membership = new MembershipEntity(new MembershipId(actor.id(), organization.getId()));
    membership.setOwner(true);
    membership.setCanManage(true);
    membership.setCanOrganize(true);
    data.memberships().persist(membership);
    audit(actor, organization.getId(), AccessAuditAction.ORGANIZATION_CREATED, organization.getId());
    return new OrganizationData(organization.getId(), organization.getName());
  }

  @Transactional
  public InvitationGrant invite(Actor actor, UUID org, boolean manage, boolean organize, UUID event) {
    var organization = organization(org, true);
    access.requireOrganizationManagerSession(actor, org);
    if (event != null) {
      require(
          !manage && !organize,
          DomainErrorCode.INVALID_INPUT,
          "Choose an organization permission or one event, not both.");
      require(
          data.events().existsByIdAndOrganizationId(event, org),
          DomainErrorCode.NOT_FOUND,
          "This event is unavailable.");
    }
    require(
        data.invitations()
                .countByOrganizationIdAndReusableFalseAndRevokedFalseAndAcceptedByIsNullAndExpiresAtAfter(
                    org, Instant.now())
            < 100,
        DomainErrorCode.LIMIT_EXCEEDED,
        "Revoke an invitation before creating another.");
    var invitation = new InvitationEntity(UUID.randomUUID());
    invitation.setCanManage(manage);
    invitation.setCanOrganize(organize);
    invitation.setEventId(event);
    invitation.setExpiresAt(Instant.now().plus(7, ChronoUnit.DAYS));
    return issue(actor, organization, invitation);
  }

  private Optional<InvitationEntity> currentLink(UUID org) {
    return data.invitations().findByOrganizationIdAndReusableTrueAndRevokedFalse(org);
  }

  public Invitation shareLink(Actor actor, UUID org) {
    access.requireOrganizationManagerSession(actor, org);
    return currentLink(org).map(link -> invitationData(link, link.getOrganization())).orElse(null);
  }

  @Transactional
  public InvitationGrant createShareLink(Actor actor, UUID org, Integer days, UUID replaceId) {
    var organization = organization(org, true);
    access.requireOrganizationManagerSession(actor, org);
    require(
        days == null || (days >= 1 && days <= 365), DomainErrorCode.INVALID_INPUT, "Choose 1–365 days or no expiry.");
    var current = currentLink(org);
    require(
        Objects.equals(replaceId, current.map(InvitationEntity::getId).orElse(null)),
        DomainErrorCode.CONFLICT,
        "The group link changed. Review the current link before replacing it.");
    if (current.isPresent()) {
      revokeInvitation(actor, current.get());
      // Release the unique index entry before inserting its replacement.
      data.invitations().flush();
    }
    var invitation = new InvitationEntity(UUID.randomUUID());
    invitation.makeReusable();
    if (days != null) {
      invitation.setExpiresAt(Instant.now().plus(days, ChronoUnit.DAYS));
    }
    return issue(actor, organization, invitation);
  }

  private InvitationGrant issue(Actor actor, OrganizationEntity organization, InvitationEntity invitation) {
    var org = organization.getId();
    String token = Accounts.secret();
    invitation.setOrganizationId(org);
    invitation.setCreatedBy(actor.id());
    invitation.setTokenHash(SecurityConfig.digest(token));
    data.invitations().persist(invitation);
    audit(
        actor,
        org,
        invitation.isReusable() ? AccessAuditAction.ORGANIZATION_LINK_CREATED : AccessAuditAction.INVITATION_CREATED,
        invitation.getId());
    return new InvitationGrant(token, invitationData(invitation, organization));
  }

  private Invitation invitationData(InvitationEntity invitation, OrganizationEntity org) {
    var status =
        InvitationStatus.resolve(
            invitation.getAcceptedBy() != null,
            invitation.isRevoked(),
            invitation.getExpiresAt(),
            () ->
                data.memberships()
                    .existsByIdUserIdAndIdOrganizationIdAndCanManageTrue(
                        invitation.getCreatedBy(), invitation.getOrganizationId()));
    return new Invitation(
        invitation.getId(),
        org.getId(),
        org.getName(),
        invitation.isCanManage(),
        invitation.isCanOrganize(),
        invitation.getEventId(),
        invitation.isReusable(),
        invitation.getExpiresAt() == null ? null : invitation.getExpiresAt().toString(),
        status);
  }

  private InvitationEntity tokenRow(String token) {
    require(TokenFormat.isValid(token), DomainErrorCode.NOT_FOUND, "This invitation is unavailable.");
    return data.invitations()
        .findByTokenHash(SecurityConfig.digest(token))
        .orElseThrow(() -> new DomainException(DomainErrorCode.NOT_FOUND, "This invitation is unavailable."));
  }

  private Invitation usable(Actor actor, InvitationEntity invitation, OrganizationEntity org) {
    var result = invitationData(invitation, org);
    boolean own = actor.id().equals(invitation.getAcceptedBy()) && access.member(actor, org.getId());
    boolean blocked =
        invitation.isReusable()
            && blocks.existsByInvitationIdAndUserId(invitation.getId(), actor.id())
            && !access.member(actor, org.getId());
    require(
        !blocked && result.invitationStatus().usableBy(own),
        DomainErrorCode.NOT_FOUND,
        "This invitation is unavailable.");
    return result;
  }

  public Invitation preview(Actor actor, String token) {
    Access.requireSession(actor);
    var invitation = tokenRow(token);
    return usable(actor, invitation, invitation.getOrganization());
  }

  @Transactional
  public OrganizationData accept(Actor actor, String token) {
    Access.requireSession(actor);
    var initial = tokenRow(token);
    var org = organization(initial.getOrganizationId(), true);
    data.users().lockActive(actor.id());
    var invitation = data.invitations().lockById(initial.getId()).orElseThrow(Organizations::unavailable);
    usable(actor, invitation, org);
    if (invitation.getAcceptedBy() == null) {
      var key = new MembershipId(actor.id(), org.getId());
      var existing = data.memberships().findById(key);
      if (invitation.isReusable() && existing.isPresent()) {
        return new OrganizationData(org.getId(), org.getName());
      }
      var membership = existing.orElseGet(() -> new MembershipEntity(key));
      membership.setCanManage(membership.isCanManage() || invitation.isCanManage());
      membership.setCanOrganize(membership.isCanOrganize() || invitation.isCanOrganize());
      if (existing.isEmpty()) {
        data.memberships().persist(membership);
      }
      if (invitation.getEventId() != null && !membership.isOwner()) {
        var grant = new EventManagerId(invitation.getEventId(), actor.id());
        if (!data.managers().existsById(grant)) {
          data.managers().persist(new EventManagerEntity(grant));
        }
      }
      if (invitation.isReusable()) {
        audit(actor, org.getId(), AccessAuditAction.ORGANIZATION_LINK_ACCEPTED, invitation.getId());
      } else {
        invitation.setAcceptedBy(actor.id());
        audit(actor, org.getId(), AccessAuditAction.INVITATION_ACCEPTED, invitation.getId());
      }
    }
    return new OrganizationData(org.getId(), org.getName());
  }

  public List<Invitation> invitations(Actor actor, UUID org, int first, int offset) {
    var page = RequestPages.page(first, offset, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")));
    access.requireOrganizationManagerSession(actor, org);
    return data.invitations().findByOrganizationIdAndReusableFalse(org, page).stream()
        .map(i -> invitationData(i, i.getOrganization()))
        .toList();
  }

  @Transactional
  public boolean revoke(Actor actor, UUID org, UUID id) {
    organization(org, true);
    access.requireOrganizationManagerSession(actor, org);
    data.invitations()
        .findById(id)
        .filter(i -> i.getOrganizationId().equals(org) && !i.isRevoked() && i.getAcceptedBy() == null)
        .ifPresent(i -> revokeInvitation(actor, i));
    return true;
  }

  private void revokeInvitation(Actor actor, InvitationEntity invitation) {
    invitation.setRevoked(true);
    audit(
        actor,
        invitation.getOrganizationId(),
        invitation.isReusable() ? AccessAuditAction.ORGANIZATION_LINK_REVOKED : AccessAuditAction.INVITATION_REVOKED,
        invitation.getId());
  }

  public enum OwnershipAction {
    ADD,
    TRANSFER,
    REMOVE
  }

  public record Ownership(boolean viewerIsOwner, int ownerCount) {}

  public Ownership ownership(Actor actor, UUID org) {
    access.requireOrganizationManagerSession(actor, org);
    return new Ownership(
        data.memberships().findById(new MembershipId(actor.id(), org)).map(MembershipEntity::isOwner).orElse(false),
        data.memberships().countByIdOrganizationIdAndOwnerTrue(org));
  }

  private void changeOwner(Actor actor, UUID org, MembershipEntity member, boolean owner) {
    member.setOwner(owner);
    audit(
        actor,
        org,
        owner ? AccessAuditAction.OWNER_ADDED : AccessAuditAction.OWNER_REMOVED,
        member.getId().getUserId());
  }

  @Transactional
  public boolean changeOwnership(Actor actor, String browserHash, UUID org, UUID user, OwnershipAction action) {
    Access.requireSession(actor);
    organization(org, true);
    var current =
        data.memberships()
            .lockById(new MembershipId(actor.id(), org))
            .filter(MembershipEntity::isOwner)
            .orElseThrow(() -> new DomainException(DomainErrorCode.FORBIDDEN, "Only an owner can change ownership."));
    require(
        data.browserSignIns().recentlySignedIn(browserHash, actor.id()),
        DomainErrorCode.UNAUTHENTICATED,
        "Sign out and sign back in. Change ownership within ten minutes of signing in.");
    var target =
        data.memberships()
            .lockById(new MembershipId(user, org))
            .filter(MembershipEntity::isCanManage)
            .orElseThrow(
                () -> new DomainException(DomainErrorCode.CONFLICT, "Select an existing organization manager."));
    if (action == OwnershipAction.REMOVE) {
      require(target.isOwner(), DomainErrorCode.CONFLICT, "This member is no longer an owner.");
      require(
          data.memberships().countByIdOrganizationIdAndOwnerTrue(org) > 1,
          DomainErrorCode.CONFLICT,
          "Keep at least one organization owner.");
      changeOwner(actor, org, target, false);
    } else {
      require(!target.isOwner(), DomainErrorCode.CONFLICT, "This manager is already an owner.");
      changeOwner(actor, org, target, true);
      if (action == OwnershipAction.TRANSFER) {
        changeOwner(actor, org, current, false);
      }
    }
    return true;
  }

  @Transactional
  public boolean membership(Actor actor, UUID org, UUID user, boolean manage, boolean organize, boolean remove) {
    organization(org, true);
    access.requireOrganizationManagerSession(actor, org);
    var key = new MembershipId(user, org);
    var member =
        data.memberships()
            .findById(key)
            .orElseThrow(() -> new DomainException(DomainErrorCode.NOT_FOUND, "This membership is unavailable."));
    require(
        !member.isOwner(),
        DomainErrorCode.CONFLICT,
        "Keep at least one organization owner. Change ownership before editing this membership.");
    if (member.isCanManage() && (remove || !manage)) {
      require(
          data.memberships().countByIdOrganizationIdAndCanManageTrue(org) > 1,
          DomainErrorCode.CONFLICT,
          "Keep at least one organization manager.");
      data.invitations()
          .findByOrganizationIdAndCreatedByAndAcceptedByIsNull(org, user)
          .forEach(i -> i.setRevoked(true));
    }
    if (remove) {
      currentLink(org)
          .filter(link -> link.getExpiresAt() == null || link.getExpiresAt().isAfter(Instant.now()))
          .filter(link -> !blocks.existsByInvitationIdAndUserId(link.getId(), user))
          .ifPresent(link -> blocks.persist(new OrganizationLinkBlockEntity(link.getId(), user)));
      data.managers().deleteAll(data.managers().findByIdUserIdAndEventOrganizationId(user, org));
      data.memberships().delete(member);
      data.tokens().findByUserIdAndOrganizationId(user, org).forEach(t -> t.setRevoked(true));
    } else {
      member.setCanManage(manage);
      member.setCanOrganize(organize);
    }
    eventInvitations.invalidateIssuer(org, user);
    audit(actor, org, remove ? AccessAuditAction.MEMBER_REMOVED : AccessAuditAction.PERMISSIONS_CHANGED, user);
    return true;
  }

  private UUID eventOrganization(UUID event) {
    return data.events()
        .findById(event)
        .orElseThrow(() -> new DomainException(DomainErrorCode.NOT_FOUND, "This event is unavailable."))
        .getOrganizationId();
  }

  @Transactional
  public boolean eventManager(Actor actor, UUID event, UUID user, boolean enabled) {
    UUID org = eventOrganization(event);
    organization(org, true);
    access.requireOrganizationManagerSession(actor, org);
    var member =
        data.memberships()
            .findById(new MembershipId(user, org))
            .orElseThrow(() -> new DomainException(DomainErrorCode.NOT_FOUND, "Select an organization member."));
    require(!member.isOwner(), DomainErrorCode.CONFLICT, "Owners already manage every event.");
    var key = new EventManagerId(event, user);
    if (enabled) {
      if (!data.managers().existsById(key)) {
        data.managers().persist(new EventManagerEntity(key));
      }
    } else {
      data.managers().deleteById(key);
    }
    eventInvitations.invalidateIssuer(org, user);
    audit(
        actor, org, enabled ? AccessAuditAction.EVENT_MANAGER_GRANTED : AccessAuditAction.EVENT_MANAGER_REMOVED, user);
    return true;
  }

  public record AccessRow(UUID id, String title, String eventDate, List<String> managers) {}

  public record AccessOverview(List<AccessRow> items, int total, List<String> allEvents) {}

  public AccessOverview overview(Actor actor, UUID org, int first, int offset) {
    access.requireOrganizationManagerSession(actor, org);
    Specification<EventEntity> filter =
        (e, q, criteriaBuilder) -> criteriaBuilder.equal(e.get(EventEntity_.organizationId), org);
    var events = data.events().findAll(filter, RequestPages.page(first, offset, Sort.by("eventDate", "id")));
    var ids = events.stream().map(EventEntity::getId).toList();
    var names =
        data.managers().findByIdEventIdInOrderByUserDisplayName(ids).stream()
            .collect(
                Collectors.groupingBy(
                    g -> g.getId().getEventId(),
                    Collectors.mapping(g -> g.getUser().getDisplayName(), Collectors.toList())));
    var rows =
        events.stream()
            .map(e ->
                new AccessRow(
                    e.getId(), e.getTitle(), e.getEventDate().toString(), names.getOrDefault(e.getId(), List.of())))
            .toList();
    var all =
        data
            .memberships()
            .findByIdOrganizationIdAndCanManageTrueOrIdOrganizationIdAndCanOrganizeTrueOrderByUserDisplayName(org, org)
            .stream()
            .map(m -> m.getUser().getDisplayName())
            .toList();
    return new AccessOverview(rows, Math.toIntExact(events.getTotalElements()), all);
  }

  public List<Member> eventManagers(Actor actor, UUID event, int first, int offset) {
    var page = RequestPages.page(first, offset, Sort.by("user.displayName", "id.userId"));
    UUID org = eventOrganization(event);
    access.requireOrganizationManagerSession(actor, org);
    var managers = data.managers().findByIdEventId(event, page);
    var grants = data.counts().eventGrants(org, managers.stream().map(g -> g.getId().getUserId()).toList());
    return managers.stream()
        .map(g -> {
          var member =
              data.memberships()
                  .findById(new MembershipId(g.getId().getUserId(), org))
                  .orElseThrow(Organizations::unavailable);
          return new Member(
              g.getId().getUserId(),
              g.getUser().getDisplayName(),
              Access.reference(org, g.getId().getUserId()),
              member.isCanManage(),
              member.isCanManage() || member.isCanOrganize(),
              member.isOwner(),
              member.isCanOrganize(),
              grants.getOrDefault(g.getId().getUserId(), 0));
        })
        .toList();
  }

  public List<AuditEntry> audit(Actor actor, UUID org, int first, int offset) {
    var page = RequestPages.page(first, offset, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")));
    access.requireOrganizationManagerSession(actor, org);
    return data.audit().findByOrganizationId(org, page).stream()
        .map(e ->
            new AuditEntry(
                e.getId(),
                e.getActor().getDisplayName(),
                e.getAction().name(),
                e.getTargetId(),
                e.getCreatedAt().toString(),
                e.getRecipientCount()))
        .toList();
  }
}
