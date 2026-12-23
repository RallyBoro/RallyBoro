package org.rallyboro.persistence;

import java.time.LocalDate;
import java.util.UUID;

public interface EventRepository extends LockedRepository<EventEntity, UUID> {
  boolean existsBySeriesIdAndEventDate(UUID seriesId, LocalDate eventDate);

  boolean existsByIdAndOrganizationId(UUID id, UUID org);
}
