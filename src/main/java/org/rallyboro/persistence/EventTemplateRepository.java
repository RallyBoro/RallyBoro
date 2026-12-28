package org.rallyboro.persistence;

import java.util.List;
import java.util.UUID;

public interface EventTemplateRepository extends LockedRepository<EventTemplateEntity, UUID> {
  List<EventTemplateEntity> findByOrganizationIdOrderByName(UUID organizationId);
}
