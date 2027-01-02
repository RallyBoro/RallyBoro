package org.rallyboro.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface EventInvitationRepository extends LockedRepository<EventInvitationEntity, UUID> {
  List<EventInvitationEntity> findByEventIdAndRevokedFalse(UUID event);

  List<EventInvitationEntity> findByCreatedByAndAcceptedByIsNull(UUID user);

  Optional<EventInvitationEntity> findByTokenHash(String hash);

  Optional<EventInvitationEntity> findByEventIdAndReusableTrueAndRevokedFalse(UUID eventId);

  Page<EventInvitationEntity> findByEventIdAndReusableFalse(UUID event, Pageable page);

  long countByEventIdAndReusableFalseAndRevokedFalseAndAcceptedByIsNullAndExpiresAtAfter(UUID event, Instant now);

  List<EventInvitationEntity> findByCreatedByAndAcceptedByIsNullAndRevokedFalseAndEventOrganizationId(
      UUID user, UUID organization);
}
