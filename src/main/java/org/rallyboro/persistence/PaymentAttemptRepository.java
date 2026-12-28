package org.rallyboro.persistence;

import java.util.UUID;

public interface PaymentAttemptRepository extends LockedRepository<PaymentAttemptEntity, UUID> {}
