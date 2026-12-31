package org.rallyboro.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;

public interface EventManagerRepository extends LockedRepository<EventManagerEntity, EventManagerId> {
  void deleteByIdUserId(UUID user);

  boolean existsByIdUserIdAndEventOrganizationId(UUID user, UUID org);

  List<EventManagerEntity> findByIdUserIdAndEventOrganizationId(UUID user, UUID org);

  List<EventManagerEntity> findByIdEventIdInOrderByUserDisplayName(List<UUID> events);

  List<EventManagerEntity> findByIdEventId(UUID event, Pageable page);

  void deleteByIdEventId(UUID eventId);
}
