package org.whitesborobandboosters.rallyboro.persistence;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Root;
import java.time.LocalDate;
import org.springframework.data.jpa.domain.Specification;

public final class PublicEventSpecifications {
  private PublicEventSpecifications() {}

  public static Specification<EventEntity> search(
      LocalDate from, LocalDate through, Double latitude, Double longitude, Double radiusKm) {
    return (event, query, cb) -> {
      var visible =
          cb.and(
              cb.equal(event.get(EventEntity_.visibility), "PUBLIC"),
              cb.isTrue(event.get(EventEntity_.discoverable)),
              cb.between(event.get(EventEntity_.eventDate), from, through));
      if (latitude != null) {
        var distance = distance(event, cb, latitude, longitude);
        visible =
            cb.and(
                visible,
                cb.isNotNull(event.get(EventEntity_.latitude)),
                cb.isNotNull(event.get(EventEntity_.longitude)),
                cb.le(distance, radiusKm));
        if (query.getResultType() != Long.class && query.getResultType() != long.class)
          query.orderBy(
              cb.asc(distance),
              cb.asc(event.get(EventEntity_.eventDate)),
              cb.asc(event.get(EventEntity_.id)));
      } else if (query.getResultType() != Long.class && query.getResultType() != long.class) {
        query.orderBy(
            cb.asc(event.get(EventEntity_.eventDate)), cb.asc(event.get(EventEntity_.id)));
      }
      return visible;
    };
  }

  private static Expression<Double> distance(
      Root<EventEntity> event, CriteriaBuilder cb, double latitude, double longitude) {
    double radians = Math.PI / 180;
    var lat = cb.prod(event.get(EventEntity_.latitude), radians);
    var deltaLon = cb.prod(cb.diff(event.get(EventEntity_.longitude), longitude), radians);
    var cosine =
        cb.sum(
            cb.prod(cb.function("sin", Double.class, lat), Math.sin(latitude * radians)),
            cb.prod(
                cb.prod(cb.function("cos", Double.class, lat), Math.cos(latitude * radians)),
                cb.function("cos", Double.class, deltaLon)));
    // Clamp round-off at coincident/antipodal points to acos's valid range.
    var clamped =
        cb.function(
            "least",
            Double.class,
            cb.literal(1d),
            cb.function("greatest", Double.class, cb.literal(-1d), cosine));
    return cb.prod(cb.function("acos", Double.class, clamped), 6371.0088);
  }
}
