package org.rallyboro.staffing;

import java.util.List;
import java.util.UUID;
import org.rallyboro.billing.BillingPolicy;
import org.rallyboro.persistence.QueueRules;
import org.rallyboro.persistence.RsvpRules;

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
      String endsAt,
      RsvpRules rsvpRules) {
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
        Integer revision,
        Double latitude,
        Double longitude,
        boolean discoverable,
        String startsAt,
        String endsAt) {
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
          latitude,
          longitude,
          discoverable,
          startsAt,
          endsAt,
          null);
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
        Integer revision,
        Double latitude,
        Double longitude,
        boolean discoverable) {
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
          latitude,
          longitude,
          discoverable,
          null,
          null);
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

  public enum QuestionKind {
    YES_NO,
    SHORT_TEXT,
    LONG_TEXT,
    SINGLE_CHOICE,
    MULTIPLE_CHOICE,
    NUMBER,
    DATE
  }

  public record Question(UUID id, String prompt, QuestionKind kind, List<String> choices) {}

  public record AnswerInput(UUID questionId, List<String> values) {}

  public record Answer(UUID questionId, String prompt, List<String> values) {}

  public record JobInput(
      UUID id,
      UUID eventId,
      String name,
      String description,
      String eligibility,
      Integer revision,
      List<Question> questions,
      QueueRules rules) {
    public JobInput(
        UUID id,
        UUID eventId,
        String name,
        String description,
        String eligibility,
        Integer revision,
        List<Question> questions) {
      this(id, eventId, name, description, eligibility, revision, questions, null);
    }

    public JobInput(UUID id, UUID eventId, String name, String description, String eligibility, Integer revision) {
      this(id, eventId, name, description, eligibility, revision, null);
    }

    public JobInput(UUID id, UUID eventId, String name, String description, String eligibility) {
      this(id, eventId, name, description, eligibility, null);
    }
  }

  public record ShiftInput(
      UUID id,
      UUID jobId,
      String startsAt,
      String endsAt,
      int capacity,
      Integer revision,
      List<Question> questions,
      QueueRules rules) {
    public ShiftInput(
        UUID id, UUID jobId, String startsAt, String endsAt, int capacity, Integer revision, List<Question> questions) {
      this(id, jobId, startsAt, endsAt, capacity, revision, questions, null);
    }

    public ShiftInput(UUID id, UUID jobId, String startsAt, String endsAt, int capacity, Integer revision) {
      this(id, jobId, startsAt, endsAt, capacity, revision, null);
    }

    public ShiftInput(UUID id, UUID jobId, String startsAt, String endsAt, int capacity) {
      this(id, jobId, startsAt, endsAt, capacity, null);
    }
  }

  public record AppInfo(
      String name,
      String stage,
      boolean publicDiscoveryEnabled,
      boolean templatesEnabled,
      boolean rsvpsEnabled,
      boolean managedGuestsEnabled,
      BillingPolicy.Mode billingMode,
      boolean emailEnabled,
      boolean externalMessagingRequired,
      List<Integer> apiKeyLifetimes,
      boolean apiKeyNeverAllowed,
      Integer apiKeyDefaultDays,
      boolean guestEmailEnabled,
      int minimumPasswordLength,
      boolean approvalsEnabled,
      boolean waitlistsEnabled) {}

  public record Viewer(
      UUID id,
      String displayName,
      boolean systemAdministrator,
      boolean personalHostingEnabled,
      UUID personalWorkspaceId,
      List<Membership> memberships,
      List<BillingPolicy.Offer> evaluationPricing) {}

  public record Membership(
      UUID organizationId, String organizationName, String reference, boolean canManage, boolean canOrganize) {}

  public record Member(
      UUID id,
      String displayName,
      String reference,
      boolean canManage,
      boolean canOrganize,
      boolean owner,
      boolean directOrganizer,
      Integer eventGrantCount) {}

  public record AssignmentCandidate(
      UUID id,
      String displayName,
      String reference,
      boolean guest,
      boolean managed,
      boolean canIssueClaim,
      boolean cohost) {}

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
      boolean cancelled,
      RsvpRules rsvpRules,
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
      boolean cancelled,
      List<JobData> jobs) {}

  public record JobData(
      UUID id,
      UUID eventId,
      String name,
      String description,
      String eligibility,
      int revision,
      List<Question> questions,
      List<ShiftData> shifts,
      QueueRules rules) {}

  public record ShiftData(
      UUID id,
      UUID jobId,
      String startsAt,
      String endsAt,
      int capacity,
      int filled,
      int remaining,
      int revision,
      List<Question> questions,
      QueueRules rules,
      boolean cancelled) {}

  public record SignupGuidance(
      UUID shiftId, UUID registrationId, boolean awaiting, boolean conflict, ShiftQueue.Info queue) {}

  public record BookedSchedule(String jobName, String startsAt, String endsAt, String timezone) {}

  public record RegistrationData(
      UUID id,
      String status,
      boolean cancelledBySchedule,
      UUID participantUser,
      String participantName,
      String reference,
      EventData event,
      ShiftData shift,
      BookedSchedule booked,
      List<Answer> answers) {}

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
