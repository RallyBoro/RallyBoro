package org.rallyboro.persistence;

import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.rallyboro.domain.RegistrationStatus;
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
    var criteriaBuilder = entities.getCriteriaBuilder();
    var count = criteriaBuilder.createQuery(Long.class);
    var all = count.from(EventEntity.class);
    count
        .select(criteriaBuilder.countDistinct(all.get(EventEntity_.seriesId)))
        .where(visible.toPredicate(all, count, criteriaBuilder));
    int total = Math.toIntExact(entities.createQuery(count).getSingleResult());
    var query = criteriaBuilder.createTupleQuery();
    var event = query.from(EventEntity.class);
    var series = event.get(EventEntity_.seriesId);
    var date = event.get(EventEntity_.eventDate);
    var first = past ? criteriaBuilder.greatest(date) : criteriaBuilder.least(date);
    var dates = criteriaBuilder.count(event);
    query
        .select(criteriaBuilder.tuple(series, first, dates))
        .where(visible.toPredicate(event, query, criteriaBuilder))
        .groupBy(series)
        .orderBy(past ? criteriaBuilder.desc(first) : criteriaBuilder.asc(first), criteriaBuilder.asc(series));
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
    if (users.isEmpty()) {
      return Map.of();
    }
    var criteriaBuilder = entities.getCriteriaBuilder();
    var query = criteriaBuilder.createTupleQuery();
    var grant = query.from(EventManagerEntity.class);
    var user = grant.get(EventManagerEntity_.id).get(EventManagerId_.userId);
    var count = criteriaBuilder.count(grant);
    query
        .select(criteriaBuilder.tuple(user, count))
        .where(
            user.in(users),
            criteriaBuilder.equal(grant.get(EventManagerEntity_.event).get(EventEntity_.organizationId), organization))
        .groupBy(user);
    var result = new HashMap<UUID, Integer>();
    for (var row : entities.createQuery(query).getResultList()) {
      result.put(row.get(user), Math.toIntExact(row.get(count)));
    }
    return result;
  }

  public Map<UUID, Integer> confirmed(UUID eventId) {
    var criteriaBuilder = entities.getCriteriaBuilder();
    var query = criteriaBuilder.createTupleQuery();
    var registration = query.from(RegistrationEntity.class);
    var shift = registration.get(RegistrationEntity_.shiftId);
    var count = criteriaBuilder.count(registration);
    query
        .select(criteriaBuilder.tuple(shift, count))
        .where(
            criteriaBuilder.equal(registration.get(RegistrationEntity_.status), RegistrationStatus.CONFIRMED),
            criteriaBuilder.equal(
                registration.get(RegistrationEntity_.shift).get(ShiftEntity_.job).get(JobEntity_.eventId), eventId))
        .groupBy(shift);
    var result = new HashMap<UUID, Integer>();
    for (var row : entities.createQuery(query).getResultList()) {
      result.put(row.get(shift), Math.toIntExact(row.get(count)));
    }
    return result;
  }
}
