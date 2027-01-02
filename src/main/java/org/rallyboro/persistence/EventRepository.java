package org.rallyboro.persistence;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface EventRepository extends LockedRepository<EventEntity, UUID> {
  List<EventEntity> findByOrganizationId(UUID organizationId);

  List<EventEntity> findBySeriesIdOrderByEventDate(UUID seriesId);

  boolean existsBySeriesIdAndEventDate(UUID seriesId, LocalDate eventDate);

  boolean existsByIdAndOrganizationId(UUID id, UUID org);
}
