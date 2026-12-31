package org.rallyboro.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface EventAttendeeRepository extends LockedRepository<EventAttendeeEntity, EventAttendeeId> {
  Page<EventAttendeeEntity> findByIdEventId(UUID event, Pageable page);

  List<EventAttendeeEntity> findByIdUserId(UUID user);

  List<EventAttendeeEntity> findByEventSeriesIdAndSeriesSourceTrue(UUID series);

  void deleteByIdEventId(UUID eventId);
}
