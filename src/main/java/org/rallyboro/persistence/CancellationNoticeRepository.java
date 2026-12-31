package org.rallyboro.persistence;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;

public interface CancellationNoticeRepository extends LockedRepository<CancellationNotice, UUID> {
  void deleteByUserId(UUID user);

  List<CancellationNotice> findTop20ByDueAtLessThanEqualOrderByDueAt(Instant now);

  List<CancellationNotice> findByUserIdAndCreatedAtAfterOrderByCreatedAtDescIdDesc(
      UUID user, Instant cutoff, Pageable page);
}
