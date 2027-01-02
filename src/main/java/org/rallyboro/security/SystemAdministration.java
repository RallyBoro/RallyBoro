package org.rallyboro.security;

import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.rallyboro.RequestPages;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.persistence.OffsetPage;
import org.rallyboro.persistence.OrganizationEntity;
import org.rallyboro.persistence.OrganizationRepository;
import org.rallyboro.persistence.SystemAdminAuditEntity;
import org.rallyboro.persistence.SystemAdminAuditRepository;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.staffing.DomainException;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class SystemAdministration {
  private static final Pattern ORGANIZATION_ID = Pattern.compile("(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");

  public record OrganizationSummary(UUID id, String name) {
    OrganizationSummary(OrganizationEntity org) {
      this(org.getId(), org.getName());
    }
  }

  public record Activity(UUID id, UUID actorId, String action, String createdAt, Integer quantity, String reason) {}

  public record Review(OrganizationSummary organization, List<Activity> activity) {}

  private final SystemAdministrators administrators;
  private final OrganizationRepository organizations;
  private final SystemAdminAuditRepository audit;

  public SystemAdministration(
      SystemAdministrators administrators, OrganizationRepository organizations, SystemAdminAuditRepository audit) {
    this.administrators = administrators;
    this.organizations = organizations;
    this.audit = audit;
  }

  public List<OrganizationSummary> search(Actor actor, String query, int offset) {
    administrators.require(actor);
    var term = query.strip();
    if (term.isEmpty() || term.length() > 120 || !RequestPages.validOffset(offset)) {
      throw new DomainException(DomainErrorCode.INVALID_INPUT, "Check the organization name or ID and page.");
    }
    if (ORGANIZATION_ID.matcher(term).matches()) {
      if (offset != 0) {
        return List.of();
      }
      return organizations.findById(UUID.fromString(term)).filter(o -> o.getPersonalOwnerId() == null).stream()
          .map(OrganizationSummary::new)
          .toList();
    }
    var page = new OffsetPage(21, offset, Sort.by("name", "id"));
    return organizations.findByPersonalOwnerIdIsNullAndNameContainingIgnoreCase(term, page).stream()
        .map(OrganizationSummary::new)
        .toList();
  }

  @Transactional
  public Review review(Actor actor, UUID organizationId) {
    administrators.require(actor);
    var org =
        organizations
            .findById(organizationId)
            .filter(o -> o.getPersonalOwnerId() == null)
            .orElseThrow(() -> new DomainException(DomainErrorCode.NOT_FOUND, "Organization unavailable."));
    audit.save(new SystemAdminAuditEntity(org.getId(), actor.id()));
    return new Review(new OrganizationSummary(org), recent(actor, organizationId));
  }

  public List<Activity> recent(Actor actor, UUID organizationId) {
    administrators.require(actor);
    return audit.findTop25ByOrganizationIdOrderByCreatedAtDescIdDesc(organizationId).stream()
        .map(entry ->
            new Activity(
                entry.getId(),
                entry.getActorId(),
                entry.getAction().name(),
                entry.getCreatedAt().toString(),
                entry.getQuantity(),
                entry.getReason()))
        .toList();
  }
}
