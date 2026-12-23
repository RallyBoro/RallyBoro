package org.rallyboro.persistence;

import java.util.UUID;

public interface EventSeriesRepository extends LockedRepository<EventSeriesEntity, UUID> {}
