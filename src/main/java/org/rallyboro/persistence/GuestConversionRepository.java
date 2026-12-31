package org.rallyboro.persistence;

import java.util.List;
import java.util.UUID;

public interface GuestConversionRepository extends LockedRepository<GuestConversion, UUID> {
  List<GuestConversion> findByAccountId(UUID accountId);
}
