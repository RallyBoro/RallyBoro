package org.rallyboro.staffing;

import java.util.List;
import java.util.UUID;

public final class Models {
  private Models() {}

  public record EventInput(
      UUID id,
      UUID organizationId,
      String title,
      String description,
      String location,
      String eventDate,
      String timezone,
      String visibility,
      boolean signupOpen,
      Integer revision,
      Double latitude,
      Double longitude,
      boolean discoverable,
      String startsAt,
      String endsAt) {
    public EventInput(UUID id, UUID organizationId, String title, String description, String location,
        String eventDate, String timezone, String visibility, boolean signupOpen, Integer revision,
        Double latitude, Double longitude, boolean discoverable) {
      this(id, organizationId, title, description, location, eventDate, timezone, visibility,
          signupOpen, revision, latitude, longitude, discoverable, null, null);
    }

    public EventInput(
        UUID id,
        UUID organizationId,
        String title,
        String description,
        String location,
        String eventDate,
        String timezone,
        String visibility,
        boolean signupOpen,
        Integer revision) {
      this(
          id,
          organizationId,
          title,
          description,
          location,
          eventDate,
          timezone,
          visibility,
          signupOpen,
          revision,
          null,
          null,
          false);
    }
  }

  public record ShiftRevision(UUID id, int revision) {}

  public record JobInput(
      UUID id,
      UUID eventId,
      String name,
      String description,
      String eligibility,
      Integer revision) {
    public JobInput(UUID id, UUID eventId, String name, String description, String eligibility) {
      this(id, eventId, name, description, eligibility, null);
    }
  }

  public record ShiftInput(
      UUID id, UUID jobId, String startsAt, String endsAt, int capacity, Integer revision) {
    public ShiftInput(UUID id, UUID jobId, String startsAt, String endsAt, int capacity) {
      this(id, jobId, startsAt, endsAt, capacity, null);
    }
  }

  public record AppInfo(
      String name,
      String stage,
      boolean publicDiscoveryEnabled,
      boolean emailEnabled,
      boolean externalMessagingRequired,
      List<Integer> apiKeyLifetimes,
      boolean apiKeyNeverAllowed,
      Integer apiKeyDefaultDays,
      boolean guestEmailEnabled,
      int minimumPasswordLength) {}

  public record Viewer(UUID id, String displayName, List<Membership> memberships) {}

  public record Membership(
      UUID organizationId,
      String organizationName,
      String reference,
      boolean canManage,
      boolean canOrganize) {}

  public record Member(
      UUID id,
      String displayName,
      String reference,
      boolean canManage,
      boolean canOrganize,
      boolean owner,
      boolean directOrganizer,
      Integer eventGrantCount) {}

  public record AssignmentCandidate(UUID id, String displayName, String reference, boolean guest) {}

  public record SeriesDate(UUID id, String eventDate) {}

  public record SeriesSummary(UUID id, String title, int dates) {}

  public record EventPage(List<EventData> items, int total, List<SeriesSummary> series) {}

  public record EventData(
      UUID id,
      UUID seriesId,
      boolean canAddDates,
      UUID organizationId,
      String organizationName,
      String title,
      String description,
      String location,
      String eventDate,
      String timezone,
      String visibility,
      boolean signupOpen,
      int revision,
      boolean canManage,
      boolean canParticipate,
      String reference,
      Double latitude,
      Double longitude,
      boolean discoverable,
      String startsAt,
      String endsAt,
      boolean published,
      String firstPublishedAt,
      String publishedAt,
      List<JobData> jobs) {}

  public record PublicSearchInput(
      String fromDate, String throughDate, Double latitude, Double longitude, Double radiusKm) {}

  public record PublicEventSummary(
      UUID id,
      String title,
      String description,
      String location,
      String eventDate,
      String timezone,
      String organizationName,
      boolean signupOpen,
      Double distanceKm) {}

  public record PublicEventPage(List<PublicEventSummary> items, int total) {}

  public record PublicEventData(
      UUID id,
      UUID organizationId,
      String title,
      String description,
      String location,
      String eventDate,
      String timezone,
      String organizationName,
      boolean signupOpen,
      List<JobData> jobs) {}

  public record JobData(
      UUID id,
      UUID eventId,
      String name,
      String description,
      String eligibility,
      int revision,
      List<ShiftData> shifts) {}

  public record ShiftData(
      UUID id,
      UUID jobId,
      String startsAt,
      String endsAt,
      int capacity,
      int filled,
      int remaining,
      int revision) {}

  public record SignupGuidance(UUID shiftId, UUID registrationId, boolean conflict) {}

  public record BookedSchedule(
      String jobName, String startsAt, String endsAt, String timezone) {}

  public record RegistrationData(
      UUID id,
      String status,
      UUID participantUser,
      String participantName,
      String reference,
      EventData event,
      ShiftData shift,
      BookedSchedule booked) {}

  public record AgentToken(
      UUID id,
      String name,
      UUID organizationId,
      String organizationName,
      boolean writeEnabled,
      String expiresAt,
      String lastUsedAt,
      boolean revoked,
      boolean expired) {}

  public record TokenGrant(String token, AgentToken details) {}
}
