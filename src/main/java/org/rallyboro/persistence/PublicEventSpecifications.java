package org.rallyboro.persistence;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Root;
import java.time.LocalDate;
import org.rallyboro.domain.EventVisibility;
import org.springframework.data.jpa.domain.Specification;

public final class PublicEventSpecifications {
  private static final double DEGREES_TO_RADIANS = Math.PI / 180;
  private static final double EARTH_MEAN_RADIUS_KM = 6371.0088;

  private PublicEventSpecifications() {}

  public static Specification<EventEntity> search(
      LocalDate from, LocalDate through, Double latitude, Double longitude, Double radiusKm) {
    return (event, query, criteriaBuilder) -> {
      boolean countQuery = query.getResultType() == Long.class || query.getResultType() == long.class;
      var visible =
          criteriaBuilder.and(
              criteriaBuilder.equal(event.get(EventEntity_.visibility), EventVisibility.PUBLIC),
              criteriaBuilder.isTrue(event.get(EventEntity_.discoverable)),
              criteriaBuilder.between(event.get(EventEntity_.eventDate), from, through));
      if (latitude != null) {
        var distance = distance(event, criteriaBuilder, latitude, longitude);
        visible =
            criteriaBuilder.and(
                visible,
                criteriaBuilder.isNotNull(event.get(EventEntity_.latitude)),
                criteriaBuilder.isNotNull(event.get(EventEntity_.longitude)),
                criteriaBuilder.le(distance, radiusKm));
        if (!countQuery) {
          query.orderBy(
              criteriaBuilder.asc(distance),
              criteriaBuilder.asc(event.get(EventEntity_.eventDate)),
              criteriaBuilder.asc(event.get(EventEntity_.id)));
        }
      } else if (!countQuery) {
        query.orderBy(
            criteriaBuilder.asc(event.get(EventEntity_.eventDate)), criteriaBuilder.asc(event.get(EventEntity_.id)));
      }
      return visible;
    };
  }

  private static Expression<Double> distance(
      Root<EventEntity> event, CriteriaBuilder criteriaBuilder, double latitude, double longitude) {
    var eventLatitudeRadians = criteriaBuilder.prod(event.get(EventEntity_.latitude), DEGREES_TO_RADIANS);
    var longitudeDeltaRadians =
        criteriaBuilder.prod(criteriaBuilder.diff(event.get(EventEntity_.longitude), longitude), DEGREES_TO_RADIANS);
    var centralAngleCosine =
        criteriaBuilder.sum(
            criteriaBuilder.prod(
                criteriaBuilder.function("sin", Double.class, eventLatitudeRadians),
                Math.sin(latitude * DEGREES_TO_RADIANS)),
            criteriaBuilder.prod(
                criteriaBuilder.prod(
                    criteriaBuilder.function("cos", Double.class, eventLatitudeRadians),
                    Math.cos(latitude * DEGREES_TO_RADIANS)),
                criteriaBuilder.function("cos", Double.class, longitudeDeltaRadians)));
    // Clamp round-off at coincident/antipodal points to acos's valid range.
    var clampedCosine =
        criteriaBuilder.function(
            "least",
            Double.class,
            criteriaBuilder.literal(1d),
            criteriaBuilder.function("greatest", Double.class, criteriaBuilder.literal(-1d), centralAngleCosine));
    return criteriaBuilder.prod(criteriaBuilder.function("acos", Double.class, clampedCosine), EARTH_MEAN_RADIUS_KM);
  }
}
