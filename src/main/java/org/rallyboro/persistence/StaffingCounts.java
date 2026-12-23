package org.rallyboro.persistence;

import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Repository;

@Repository
public class StaffingCounts {
  private final EntityManager entities;

  public StaffingCounts(EntityManager entities) {
    this.entities = entities;
  }

  public record SeriesRow(UUID id, LocalDate date, int dates) {}

  public record SeriesPage(List<SeriesRow> rows, int total) {}

  // Apply exactly the same entitlement and period filters before grouping and counting.
  public SeriesPage seriesPage(Specification<EventEntity> visible, Pageable page, boolean past) {
    var cb = entities.getCriteriaBuilder();
    var count = cb.createQuery(Long.class);
    var all = count.from(EventEntity.class);
    count
        .select(cb.countDistinct(all.get(EventEntity_.seriesId)))
        .where(visible.toPredicate(all, count, cb));
    int total = Math.toIntExact(entities.createQuery(count).getSingleResult());
    var query = cb.createTupleQuery();
    var event = query.from(EventEntity.class);
    var series = event.get(EventEntity_.seriesId);
    var date = event.get(EventEntity_.eventDate);
    var first = past ? cb.greatest(date) : cb.least(date);
    var dates = cb.count(event);
    query
        .select(cb.tuple(series, first, dates))
        .where(visible.toPredicate(event, query, cb))
        .groupBy(series)
        .orderBy(past ? cb.desc(first) : cb.asc(first), cb.asc(series));
    return new SeriesPage(
        entities
            .createQuery(query)
            .setFirstResult(Math.toIntExact(page.getOffset()))
            .setMaxResults(page.getPageSize())
            .getResultList()
            .stream()
            .map(r -> new SeriesRow(r.get(series), r.get(first), Math.toIntExact(r.get(dates))))
            .toList(),
        total);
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
