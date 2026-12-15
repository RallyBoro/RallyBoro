package org.whitesborobandboosters.rallyboro.persistence;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface EventAttendeeRepository
    extends LockedRepository<EventAttendeeEntity, EventAttendeeId> {
  Page<EventAttendeeEntity> findByIdEventId(UUID event, Pageable page);
}
