package org.rallyboro.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;

public interface MembershipRepository extends LockedRepository<MembershipEntity, MembershipId> {
  @EntityGraph(attributePaths = "user")
  List<MembershipEntity> findByIdOrganizationIdAndInvitationConsentIsNotNullOrderByUserDisplayNameAscIdUserIdAsc(
      UUID org);

  Optional<MembershipEntity> findByInvitationConsent(UUID consent);

  List<MembershipEntity> findByIdUserId(UUID user);

  List<MembershipEntity> findByIdOrganizationId(UUID org, Pageable page);

  List<MembershipEntity>
      findByIdOrganizationIdAndCanManageTrueOrIdOrganizationIdAndCanOrganizeTrueOrderByUserDisplayName(
          UUID managing, UUID organizing);

  int countByIdOrganizationIdAndOwnerTrue(UUID org);

  long countByIdUserIdAndCanManageTrue(UUID user);

  long countByIdOrganizationIdAndCanManageTrue(UUID org);

  boolean existsByIdUserIdAndIdOrganizationIdAndCanManageTrue(UUID user, UUID org);
}
