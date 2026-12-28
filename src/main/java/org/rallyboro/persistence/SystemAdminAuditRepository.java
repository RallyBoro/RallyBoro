package org.rallyboro.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.repository.Repository;

// Expose no update or deletion operations for immutable audit records.
public interface SystemAdminAuditRepository extends Repository<SystemAdminAuditEntity, UUID> {
  SystemAdminAuditEntity save(SystemAdminAuditEntity entry);

  List<SystemAdminAuditEntity> findTop25ByOrganizationIdOrderByCreatedAtDescIdDesc(UUID organizationId);
}
