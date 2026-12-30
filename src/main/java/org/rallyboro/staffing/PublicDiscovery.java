package org.rallyboro.staffing;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.rallyboro.RequestPages;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.domain.EventVisibility;
import org.rallyboro.persistence.EventEntity;
import org.rallyboro.persistence.OffsetPage;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.PublicEventSpecifications;
import org.rallyboro.staffing.Models.PublicEventData;
import org.rallyboro.staffing.Models.PublicEventPage;
import org.rallyboro.staffing.Models.PublicEventSummary;
import org.rallyboro.staffing.Models.PublicSearchInput;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class PublicDiscovery {
  private final PersistenceRepositories data;
  private final ScheduleReader reader;
  private final boolean enabled;

  public PublicDiscovery(
      PersistenceRepositories data,
      ScheduleReader reader,
      @Value("${rallyboro.public-discovery:false}") boolean enabled) {
    this.data = data;
    this.reader = reader;
    this.enabled = enabled;
  }

  public boolean enabled() {
    return enabled;
  }

  public static void validateCoordinates(Double latitude, Double longitude) {
    if ((latitude == null) != (longitude == null)
        || (latitude != null
            && (!Double.isFinite(latitude)
                || Math.abs(latitude) > 90
                || !Double.isFinite(longitude)
                || Math.abs(longitude) > 180))) {
      throw new DomainException(
          DomainErrorCode.INVALID_INPUT,
          "Provide both latitude (−90 to 90) and longitude (−180 to 180), or leave both empty.");
    }
  }

  public PublicEventPage search(PublicSearchInput input, int first, int offset) {
    if (!enabled) {
      throw new DomainException(
          DomainErrorCode.FEATURE_DISABLED, "Public event discovery is disabled on this deployment.");
    }
    validateCoordinates(input.latitude(), input.longitude());
    if ((input.latitude() == null) != (input.radiusKm() == null)
        || (input.radiusKm() != null
            && (!Double.isFinite(input.radiusKm()) || input.radiusKm() < 0.1 || input.radiusKm() > 500))) {
      throw new DomainException(
          DomainErrorCode.INVALID_INPUT, "A nearby search needs coordinates and a radius of 0.1–500 km.");
    }
    LocalDate from = LocalDate.parse(input.fromDate()), through = LocalDate.parse(input.throughDate());
    if (through.isBefore(from)
        || ChronoUnit.DAYS.between(from, through) > 365
        || first < 1
        || first > 50
        || !RequestPages.validOffset(offset)) {
      throw new DomainException(
          DomainErrorCode.INVALID_INPUT, "Select a date window of up to 366 days, page size 1–50, and offset 0–10000.");
    }
    var events =
        data.events()
            .findAll(
                PublicEventSpecifications.search(from, through, input.latitude(), input.longitude(), input.radiusKm()),
                new OffsetPage(first, offset, Sort.unsorted()));
    return new PublicEventPage(
        events.stream()
            .map(event ->
                new PublicEventSummary(
                    event.getId(),
                    event.getTitle(),
                    event.getDescription(),
                    event.getLocation(),
                    event.getEventDate().toString(),
                    event.getTimezone(),
                    event.getOrganization().getName(),
                    event.isSignupOpen(),
                    input.latitude() == null
                        ? null
                        : distanceKm(input.latitude(), input.longitude(), event.getLatitude(), event.getLongitude())))
            .toList(),
        Math.toIntExact(events.getTotalElements()));
  }

  public PublicEventData event(UUID id) {
    EventEntity event =
        data.events()
            .findById(id)
            .filter(e -> e.getVisibility() == EventVisibility.PUBLIC)
            .orElseThrow(() -> new DomainException(DomainErrorCode.NOT_FOUND, "This event is unavailable."));
    return new PublicEventData(
        event.getId(),
        event.getOrganizationId(),
        event.getTitle(),
        event.getDescription(),
        event.getLocation(),
        event.getEventDate().toString(),
        event.getTimezone(),
        event.getOrganization().getName(),
        event.isSignupOpen(),
        event.isCancelled(),
        reader.schedule(id));
  }

  private static double distanceKm(double lat, double lon, double targetLat, double targetLon) {
    double radians = Math.PI / 180;
    double cosine =
        Math.sin(lat * radians) * Math.sin(targetLat * radians)
            + Math.cos(lat * radians) * Math.cos(targetLat * radians) * Math.cos((lon - targetLon) * radians);
    return 6371.0088 * Math.acos(Math.clamp(cosine, -1d, 1d));
  }
}
