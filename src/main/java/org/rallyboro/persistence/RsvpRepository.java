package org.rallyboro.persistence;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;

public interface RsvpRepository extends LockedRepository<RsvpEntity, UUID> {
  Optional<RsvpEntity> findByEventIdAndUserId(UUID event, UUID user);

  List<RsvpEntity> findByEventId(UUID event);

  List<RsvpEntity> findByEventIdIn(Collection<UUID> events);

  @EntityGraph(attributePaths = "event")
  List<RsvpEntity> findByUserId(UUID user);
}
