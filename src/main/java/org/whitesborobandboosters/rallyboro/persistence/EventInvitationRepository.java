package org.whitesborobandboosters.rallyboro.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface EventInvitationRepository extends LockedRepository<EventInvitationEntity, UUID> {
  Optional<EventInvitationEntity> findByTokenHash(String hash);

  Page<EventInvitationEntity> findByEventId(UUID event, Pageable page);

  long countByEventIdAndRevokedFalseAndAcceptedByIsNullAndExpiresAtAfter(UUID event, Instant now);

  List<EventInvitationEntity>
      findByCreatedByAndAcceptedByIsNullAndRevokedFalseAndEventOrganizationId(
          UUID user, UUID organization);
}
