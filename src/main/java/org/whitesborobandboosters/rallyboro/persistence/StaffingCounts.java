package org.whitesborobandboosters.rallyboro.persistence;

import jakarta.persistence.EntityManager;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public class StaffingCounts {
  private final EntityManager entities;

  public StaffingCounts(EntityManager entities) {
    this.entities = entities;
  }

  public Map<UUID, Integer> eventGrants(UUID organization, List<UUID> users) {
    if (users.isEmpty()) return Map.of();
    var cb = entities.getCriteriaBuilder();
    var query = cb.createTupleQuery();
    var grant = query.from(EventManagerEntity.class);
    var user = grant.get(EventManagerEntity_.id).get(EventManagerId_.userId);
    var count = cb.count(grant);
    query
        .select(cb.tuple(user, count))
        .where(
            user.in(users),
            cb.equal(
                grant.get(EventManagerEntity_.event).get(EventEntity_.organizationId),
                organization))
        .groupBy(user);
    var result = new HashMap<UUID, Integer>();
    for (var row : entities.createQuery(query).getResultList())
      result.put(row.get(user), Math.toIntExact(row.get(count)));
    return result;
  }

  public Map<UUID, Integer> confirmed(UUID eventId) {
    var cb = entities.getCriteriaBuilder();
    var query = cb.createTupleQuery();
    var registration = query.from(RegistrationEntity.class);
    var shift = registration.get(RegistrationEntity_.shiftId);
    var count = cb.count(registration);
    query
        .select(cb.tuple(shift, count))
        .where(
            cb.equal(registration.get(RegistrationEntity_.status), "CONFIRMED"),
            cb.equal(
                registration
                    .get(RegistrationEntity_.shift)
                    .get(ShiftEntity_.job)
                    .get(JobEntity_.eventId),
                eventId))
        .groupBy(shift);
    var result = new HashMap<UUID, Integer>();
    for (var row : entities.createQuery(query).getResultList())
      result.put(row.get(shift), Math.toIntExact(row.get(count)));
    return result;
  }
}
