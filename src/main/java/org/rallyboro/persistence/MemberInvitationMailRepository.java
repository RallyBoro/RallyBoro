package org.rallyboro.persistence;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface MemberInvitationMailRepository extends LockedRepository<MemberInvitationMail, UUID> {
  List<MemberInvitationMail> findTop20ByDueAtLessThanEqualOrderByDueAt(Instant now);

  List<MemberInvitationMail> findBySeriesIdAndFailedFalse(UUID seriesId);

  List<MemberInvitationMail> findByOrganizationIdAndReservedAtAfterAndFailedFalse(UUID org, Instant cutoff);

  long countByOrganizationIdAndUserIdAndReservedAtAfterAndFailedFalseAndIdNot(
      UUID org, UUID user, Instant cutoff, UUID id);
}
