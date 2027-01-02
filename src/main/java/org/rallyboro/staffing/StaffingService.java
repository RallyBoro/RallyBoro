package org.rallyboro.staffing;

import static org.rallyboro.persistence.StaffingSpecifications.eventCandidates;
import static org.rallyboro.persistence.StaffingSpecifications.eventPeriod;
import static org.rallyboro.persistence.StaffingSpecifications.invitedEventFilter;
import static org.rallyboro.persistence.StaffingSpecifications.ownRegistrations;
import static org.rallyboro.persistence.StaffingSpecifications.registrationPeriod;
import static org.rallyboro.persistence.StaffingSpecifications.visibleEvents;
import static org.rallyboro.staffing.DomainException.require;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.rallyboro.RequestPages;
import org.rallyboro.billing.BillingService;
import org.rallyboro.domain.AccessAuditAction;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.domain.EventVisibility;
import org.rallyboro.domain.RegistrationStatus;
import org.rallyboro.persistence.AccessAuditEntity;
import org.rallyboro.persistence.EventAttendeeEntity;
import org.rallyboro.persistence.EventAttendeeId;
import org.rallyboro.persistence.EventEntity;
import org.rallyboro.persistence.EventEntity_;
import org.rallyboro.persistence.EventSeriesEntity;
import org.rallyboro.persistence.GuestAccessEntity;
import org.rallyboro.persistence.JobEntity;
import org.rallyboro.persistence.MutationReceiptEntity;
import org.rallyboro.persistence.OrganizationEntity;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.ReceiptId;
import org.rallyboro.persistence.RegistrationEntity;
import org.rallyboro.persistence.ShiftEntity;
import org.rallyboro.persistence.UserEntity;
import org.rallyboro.push.PushQueue;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.security.SecurityConfig;
import org.rallyboro.security.SystemAdministrators;
import org.rallyboro.staffing.Models.Answer;
import org.rallyboro.staffing.Models.AnswerInput;
import org.rallyboro.staffing.Models.AssignmentCandidate;
import org.rallyboro.staffing.Models.EventData;
import org.rallyboro.staffing.Models.EventInput;
import org.rallyboro.staffing.Models.EventPage;
import org.rallyboro.staffing.Models.JobData;
import org.rallyboro.staffing.Models.JobInput;
import org.rallyboro.staffing.Models.Member;
import org.rallyboro.staffing.Models.Membership;
import org.rallyboro.staffing.Models.RegistrationData;
import org.rallyboro.staffing.Models.SeriesDate;
import org.rallyboro.staffing.Models.SeriesSummary;
import org.rallyboro.staffing.Models.ShiftData;
import org.rallyboro.staffing.Models.ShiftInput;
import org.rallyboro.staffing.Models.ShiftRevision;
import org.rallyboro.staffing.Models.SignupGuidance;
import org.rallyboro.staffing.Models.Viewer;
import org.rallyboro.staffing.ScheduleReader.Schedule;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class StaffingService {
  private static final Set<String> ZONES = ZoneId.getAvailableZoneIds();
  private final PersistenceRepositories data;
  private final Access access;
  private final ShiftQueue queue;
  private final BillingService billing;
  private final ScheduleChanges changes;

  private final ScheduleReader reader;

  private final SystemAdministrators administrators;

  private final PushQueue push;
  private final ManagedGuestPolicy managed;

  private final EventCreationLimit creationLimit;

  public StaffingService(
      EventCreationLimit creationLimit,
      ManagedGuestPolicy managed,
      PushQueue push,
      PersistenceRepositories data,
      Access access,
      ScheduleReader reader,
      SystemAdministrators administrators,
      BillingService billing,
      ShiftQueue queue,
      ScheduleChanges changes) {
    this.push = push;
    this.managed = managed;
    this.changes = changes;
    this.queue = queue;
    this.billing = billing;
    this.administrators = administrators;
    this.reader = reader;
    this.data = data;
    this.creationLimit = creationLimit;
    this.access = access;
  }

  static DomainException unavailable() {
    return new DomainException(DomainErrorCode.NOT_FOUND, "This record is unavailable.");
  }

  static String text(String value, int max, boolean required) {
    require(
        value != null && value.length() <= max && (!required || !value.isBlank()),
        DomainErrorCode.INVALID_INPUT,
        "Please check the required fields and length limits.");
    return value.strip();
  }

  private EventEntity eventRow(UUID id) {
    return data.events().findById(id).orElseThrow(StaffingService::unavailable);
  }

  private ShiftEntity shiftRow(UUID id) {
    return data.shifts().findById(id).orElseThrow(StaffingService::unavailable);
  }

  private JobEntity jobRow(UUID id) {
    return data.jobs().findById(id).orElseThrow(StaffingService::unavailable);
  }

  private void visible(Actor actor, EventEntity event) {
    UUID org = event.getOrganizationId();
    if (actor.organizationId() != null && !actor.organizationId().equals(org)) {
      Access.denied();
    }
    if (!access.manageEvent(actor, event.getId(), org)
        && !data.registrations().existsByParticipantUserIdAndShiftJobEventId(actor.id(), event.getId())) {
      if (event.getVisibility() == EventVisibility.HIDDEN
          || (event.getVisibility() == EventVisibility.PRIVATE && !access.participate(actor, event.getId(), org))) {
        Access.denied();
      }
    }
  }

  public Viewer viewer(Actor actor) {
    var user = data.users().findById(actor.id()).orElseThrow(StaffingService::unavailable);
    var memberships =
        data.memberships().findByIdUserId(actor.id()).stream()
            .filter(m -> actor.organizationId() == null || actor.organizationId().equals(m.getId().getOrganizationId()))
            .map(m ->
                new Membership(
                    m.getId().getOrganizationId(),
                    m.getOrganization().getName(),
                    Access.reference(m.getId().getOrganizationId(), actor.id()),
                    !actor.personalKey() && m.isCanManage(),
                    !actor.personalKey() && (m.isCanManage() || m.isCanOrganize())))
            .toList();
    return new Viewer(
        user.getId(),
        user.getDisplayName(),
        administrators.allows(actor),
        access.personalHosting(actor),
        access.personalHosting(actor)
            ? data.organizations().findByPersonalOwnerId(actor.id()).map(OrganizationEntity::getId).orElse(null)
            : null,
        memberships,
        !actor.agent() && memberships.stream().anyMatch(Membership::canOrganize)
            ? billing.evaluationPricing()
            : List.of());
  }

  public EventPage events(Actor actor, UUID org, int first, int offset) {
    return events(actor, org, first, offset, null);
  }

  public EventPage events(Actor actor, UUID org, int first, int offset, Boolean past) {
    return events(actor, org, first, offset, past, false, null);
  }

  public EventPage events(
      Actor actor, UUID org, int first, int offset, Boolean past, boolean groupSeries, UUID seriesId) {
    if (!access.member(actor, org) && !access.personalOwner(actor, org)) {
      Access.denied();
    }
    var filter = visibleEvents(org, actor.personalKey() ? null : actor.id(), access.organizer(actor, org));
    return eventPage(actor, filter, first, offset, past, groupSeries, seriesId);
  }

  public EventPage invitedEvents(Actor actor, int first, int offset) {
    return invitedEvents(actor, first, offset, null);
  }

  public EventPage invitedEvents(Actor actor, int first, int offset, Boolean past) {
    return invitedEvents(actor, first, offset, past, false, null);
  }

  public EventPage invitedEvents(Actor actor, int first, int offset, Boolean past, boolean groupSeries, UUID seriesId) {
    var filter = invitedEventFilter(actor.id(), actor.organizationId());
    return eventPage(actor, filter, first, offset, past, groupSeries, seriesId);
  }

  private EventPage eventPage(
      Actor actor,
      Specification<EventEntity> filter,
      int first,
      int offset,
      Boolean past,
      boolean groupSeries,
      UUID seriesId) {
    if (seriesId != null) {
      filter = filter.and((e, q, criteriaBuilder) -> criteriaBuilder.equal(e.get(EventEntity_.seriesId), seriesId));
    }
    if (past != null) {
      filter = filter.and(eventPeriod(past, Instant.now()));
    }
    if (groupSeries) {
      var groups =
          data.counts()
              .seriesPage(filter, RequestPages.page(first, offset, Sort.unsorted()), Boolean.TRUE.equals(past));
      var items = new ArrayList<EventData>();
      var series = new ArrayList<SeriesSummary>();
      for (var group : groups.rows()) {
        var match =
            filter.and((e, q, criteriaBuilder) ->
                criteriaBuilder.and(
                    criteriaBuilder.equal(e.get(EventEntity_.seriesId), group.id()),
                    criteriaBuilder.equal(e.get(EventEntity_.eventDate), group.date())));
        var event = data.events().findOne(match);
        if (event.isEmpty()) {
          continue;
        }
        var row = event.get();
        items.add(reader.eventData(actor, row));
        String label =
            group.dates() == 1 ? row.getTitle() : data.series().findById(group.id()).orElseThrow().getTitle();
        series.add(new SeriesSummary(group.id(), label == null ? row.getTitle() : label, group.dates()));
      }
      return new EventPage(items, groups.total(), series);
    }
    var date = Boolean.TRUE.equals(past) ? Sort.Order.desc("eventDate") : Sort.Order.asc("eventDate");
    var result = data.events().findAll(filter, RequestPages.page(first, offset, Sort.by(date, Sort.Order.asc("id"))));
    return new EventPage(
        result.stream().map(e -> reader.eventData(actor, e)).toList(),
        Math.toIntExact(result.getTotalElements()),
        List.of());
  }

  public List<AssignmentCandidate> assignmentCandidates(Actor actor, UUID eventId, int first, int offset) {
    var event = eventRow(eventId);
    access.requireEvent(actor, eventId, event.getOrganizationId());
    return candidates(
        actor,
        event,
        data.users()
            .findAll(
                eventCandidates(eventId, event.getOrganizationId()),
                RequestPages.page(first, offset, Sort.by("displayName", "id")))
            .getContent());
  }

  List<AssignmentCandidate> candidates(Actor actor, EventEntity event, List<UserEntity> users) {
    var guests =
        data.guests().findAllById(users.stream().map(UserEntity::getId).toList()).stream()
            .collect(Collectors.toMap(GuestAccessEntity::getUserId, g -> g));
    var cohosts =
        access.personalOwner(actor, event.getOrganizationId())
            ? data.managers().findByIdEventId(event.getId(), Pageable.unpaged()).stream()
                .map(grant -> grant.getId().getUserId())
                .collect(Collectors.toSet())
            : Set.<UUID>of();
    return users.stream()
        .map(user -> {
          var guest = guests.get(user.getId());
          return new AssignmentCandidate(
              user.getId(),
              user.getDisplayName(),
              Access.reference(event.getId(), user.getId()),
              guest != null,
              guest != null && guest.isManaged(),
              managed.canIssue(actor, guest, event.getId(), event.getOrganizationId()),
              cohosts.contains(user.getId()));
        })
        .toList();
  }

  public EventData event(Actor actor, UUID id) {
    var event = eventRow(id);
    visible(actor, event);
    return reader.eventData(actor, event);
  }

  public List<SeriesDate> seriesDates(Actor actor, UUID eventId) {
    var source = eventRow(eventId);
    visible(actor, source);
    var org = source.getOrganizationId();
    var allowed =
        access.member(actor, org) || access.personalOwner(actor, org)
            ? visibleEvents(org, actor.personalKey() ? null : actor.id(), access.organizer(actor, org))
            : invitedEventFilter(actor.id(), org);
    return data
        .events()
        .findAll(
            allowed.and(
                (e, q, criteriaBuilder) -> criteriaBuilder.equal(e.get(EventEntity_.seriesId), source.getSeriesId())),
            Sort.by("eventDate"))
        .stream()
        .map(e -> new SeriesDate(e.getId(), e.getEventDate().toString()))
        .toList();
  }

  public Set<UUID> guestParticipants(List<UUID> ids) {
    return data.guests().findAllById(ids).stream().map(GuestAccessEntity::getUserId).collect(Collectors.toSet());
  }

  public List<SignupGuidance> signupGuidance(Actor actor, UUID eventId) {
    visible(actor, eventRow(eventId));
    var shifts = data.shifts().findByJobEventIdAndRemovedFalseOrderByStartsAtAscIdAsc(eventId);
    if (shifts.isEmpty()) {
      return List.of();
    }
    Instant first = shifts.getFirst().getStartsAt(),
        last = shifts.stream().map(ShiftEntity::getEndsAt).max(Instant::compareTo).orElseThrow();
    var own =
        data.registrations()
            .findByParticipantUserIdAndStatusAndShiftStartsAtLessThanAndShiftEndsAtGreaterThan(
                actor.id(), RegistrationStatus.CONFIRMED, last, first);
    var guidance = queue.guidance(actor, eventId, shifts);
    return shifts.stream()
        .map(shift -> {
          var registered = own.stream().filter(r -> r.getShiftId().equals(shift.getId())).findFirst().orElse(null);
          boolean conflict =
              own.stream()
                  .anyMatch(r ->
                      r.getResponseId() == null
                          && !r.getShiftId().equals(shift.getId())
                          && r.getShift().getStartsAt().isBefore(shift.getEndsAt())
                          && r.getShift().getEndsAt().isAfter(shift.getStartsAt()));
          return new SignupGuidance(
              shift.getId(),
              registered == null ? null : registered.getId(),
              registered != null && registered.getResponseId() != null,
              conflict,
              guidance.get(shift.getId()));
        })
        .toList();
  }

  private EventEntity lockEvent(UUID id) {
    return data.events().lockById(id).orElseThrow(StaffingService::unavailable);
  }

  private EventEntity editable(Actor actor, UUID id) {
    var event = lockEvent(id);
    access.requireEvent(actor, id, event.getOrganizationId());
    access.write(actor);
    require(!event.isCancelled(), DomainErrorCode.CLOSED, "Event cancelled.");
    return event;
  }

  static void requireCurrentDate(LocalDate day, String zone) {
    require(
        !day.isBefore(LocalDate.now(ZoneId.of(zone))),
        DomainErrorCode.INVALID_INPUT,
        "Choose today or a future date in the event timezone.");
  }

  private void validateSeries(EventEntity event, List<LocalDate> dates, UUID replacing) {
    data.series().lockById(event.getSeriesId()).orElseThrow(StaffingService::unavailable);
    var first = dates.getFirst();
    var last = dates.getLast();
    for (var other : data.events().findBySeriesIdOrderByEventDate(event.getSeriesId())) {
      if (other.getId().equals(replacing)) {
        continue;
      }
      if (other.getEventDate().isBefore(first)) {
        first = other.getEventDate();
      }
      if (other.getEventDate().isAfter(last)) {
        last = other.getEventDate();
      }
    }
    require(
        !last.isAfter(first.plusYears(1).minusDays(1)),
        DomainErrorCode.INVALID_INPUT,
        "A series can cover 12 months starting " + first + ". Start a new series for later dates.");
  }

  static void checkWindow(Instant start, Instant end) {
    require(
        end.isAfter(start) && !end.isAfter(start.plusSeconds(86400)),
        DomainErrorCode.INVALID_INPUT,
        "Choose an event end after the start and within 24 hours.");
  }

  static void withinEvent(EventEntity event, Instant start, Instant end) {
    require(
        !start.isBefore(event.getStartsAt()) && !end.isAfter(event.getEndsAt()),
        DomainErrorCode.INVALID_INPUT,
        "The entire shift must fit within the event.");
  }

  private void setWindow(EventEntity event, EventInput input, LocalDate day) {
    var zone = ZoneId.of(input.timezone());
    boolean existing = input.id() != null;
    boolean moved = existing && (!day.equals(event.getEventDate()) || !input.timezone().equals(event.getTimezone()));
    require(
        (input.startsAt() == null) == (input.endsAt() == null),
        DomainErrorCode.INVALID_INPUT,
        "Supply both event times.");
    if (existing && !moved && input.startsAt() == null) {
      return;
    }
    Instant start = input.startsAt() == null ? day.atStartOfDay(zone).toInstant() : Instant.parse(input.startsAt());
    Instant end =
        input.endsAt() == null ? day.plusDays(1).atStartOfDay(zone).toInstant() : Instant.parse(input.endsAt());
    if (input.endsAt() == null && end.isAfter(start.plusSeconds(86400))) {
      end = start.plusSeconds(86400);
    }
    require(
        start.atZone(zone).toLocalDate().equals(day),
        DomainErrorCode.INVALID_INPUT,
        "Event start must match the selected local date.");
    if (existing && !moved && start.equals(event.getStartsAt()) && end.equals(event.getEndsAt())) {
      return;
    }
    checkWindow(start, end);
    if (existing) {
      Instant now = Instant.now();
      require(
          event.getFirstPublishedAt() == null || event.getStartsAt().isAfter(now),
          DomainErrorCode.CONFLICT,
          "Published event times are locked once the event begins.");
      require(start.isAfter(now), DomainErrorCode.INVALID_INPUT, "You cannot reschedule into the past.");
      if (!day.equals(event.getEventDate())) {
        validateSeries(event, List.of(day), event.getId());
      }
    }
    event.setWindow(start, end);
    if (!existing) {
      return;
    }
    for (var shift : data.shifts().findByJobEventIdAndRemovedFalseOrderByStartsAtAscIdAsc(event.getId())) {
      if (shift.isCancelled()) {
        continue;
      }
      if (moved) {
        var movedStart = moveTime(shift.getStartsAt(), event, day, zone);
        var movedEnd = moveTime(shift.getEndsAt(), event, day, zone);
        checkWindow(movedStart, movedEnd);
        shift.setStartsAt(movedStart);
        shift.setEndsAt(movedEnd);
        shift.advanceRevision();
      }
      withinEvent(event, shift.getStartsAt(), shift.getEndsAt());
    }
  }

  @Transactional
  public EventData saveEvent(Actor actor, EventInput input) {
    return saveEvent(actor, input, false);
  }

  private UUID personalWorkspace(Actor actor) {
    if (!access.personalHosting(actor)) {
      Access.denied();
    }
    var existing = data.organizations().findByPersonalOwnerId(actor.id());
    if (existing.isPresent()) {
      return existing.get().getId();
    }
    // Serialize first use with account deletion and other creation requests.
    var owner = data.users().lockActive(actor.id());
    return data.organizations()
        .findByPersonalOwnerId(actor.id())
        .orElseGet(() -> {
          var created = data.organizations().persist(OrganizationEntity.personal(owner));
          data.organizations().flush();
          return created;
        })
        .getId();
  }

  @Transactional
  public EventData saveEvent(Actor actor, EventInput input, boolean confirmCredit) {
    access.write(actor);
    UUID workspaceId = input.organizationId();
    if (workspaceId == null) {
      require(input.id() == null, DomainErrorCode.INVALID_INPUT, "Specify the existing event workspace.");
      workspaceId = personalWorkspace(actor);
    }
    if (input.id() == null) {
      access.requireOrganizer(actor, workspaceId);
    } else {
      access.requireEvent(actor, input.id(), workspaceId);
    }
    String title = text(input.title(), 120, true),
        description = text(input.description(), 2000, false),
        location = text(input.location(), 200, false);
    LocalDate date = LocalDate.parse(input.eventDate());
    require(
        ZONES.contains(input.timezone())
            && (input.timezone().equals("UTC")
                || input.timezone().contains("/") && !input.timezone().startsWith("SystemV/")),
        DomainErrorCode.INVALID_INPUT,
        "Use an IANA timezone such as America/Chicago or UTC.");
    EventVisibility visibility;
    try {
      visibility = EventVisibility.valueOf(Objects.requireNonNullElse(input.visibility(), ""));
    } catch (IllegalArgumentException invalid) {
      throw new DomainException(DomainErrorCode.INVALID_INPUT, "Select an event visibility.");
    }
    require(
        !input.signupOpen() || visibility != EventVisibility.HIDDEN,
        DomainErrorCode.INVALID_INPUT,
        "Make the event visible before opening signup.");
    PublicDiscovery.validateCoordinates(input.latitude(), input.longitude());
    require(
        !input.discoverable() || visibility == EventVisibility.PUBLIC,
        DomainErrorCode.INVALID_INPUT,
        "Only public events can be listed in discovery.");
    boolean publish = visibility != EventVisibility.HIDDEN;
    if (input.id() == null && access.personalOwner(actor, workspaceId)) {
      require(!publish, DomainErrorCode.INVALID_INPUT, "Create a personal draft before publishing.");
      data.organizations().lockById(workspaceId).orElseThrow(StaffingService::unavailable);
      data.users().lockActive(actor.id());
    }
    // Acquire locks in the same order as settlement. Never refresh the event after applying edits.
    var fundingOrg =
        publish && billing.enabled()
            ? data.organizations().lockById(workspaceId).orElseThrow(StaffingService::unavailable)
            : null;
    EventEntity event;
    if (input.id() == null) {
      access.requireOrganizer(actor, workspaceId);
      requireCurrentDate(date, input.timezone());
      require(!input.signupOpen(), DomainErrorCode.INVALID_INPUT, "New events start with signup closed.");
      creationLimit.reserve(actor.id(), 1);
      event = new EventEntity(UUID.randomUUID());
      event.setOrganizationId(workspaceId);
      var series = data.series().persist(new EventSeriesEntity(workspaceId));
      event.setSeriesId(series.getId());
    } else {
      event = editable(actor, input.id());
      require(
          publish || !event.isPublished(),
          DomainErrorCode.CONFLICT,
          "Published events cannot return to draft. Close signup or cancel instead.");
      require(
          event.getOrganizationId().equals(workspaceId),
          DomainErrorCode.INVALID_INPUT,
          "An event cannot change organizations.");
      require(
          input.revision() != null && input.revision() == event.getRevision(),
          DomainErrorCode.CONFLICT,
          "This event changed. Reload before saving.");
      if (!event.getEventDate().equals(date) || !event.getTimezone().equals(input.timezone())) {
        requireCurrentDate(date, input.timezone());
      }
      if (!event.getEventDate().equals(date) && data.events().existsBySeriesIdAndEventDate(event.getSeriesId(), date)) {
        throw new DomainException(DomainErrorCode.CONFLICT, "This series already has an event on that date.");
      }
      event.setRevision(event.getRevision() + 1);
    }
    boolean dateChanged = !date.equals(event.getEventDate());
    boolean zoneChanged = !input.timezone().equals(event.getTimezone());
    boolean locationChanged = !location.equals(event.getLocation());
    Instant previousStart = event.getStartsAt();
    Instant previousEnd = event.getEndsAt();
    setWindow(event, input, date);
    if (input.signupOpen() && !event.isSignupOpen()) {
      require(event.getEndsAt().isAfter(Instant.now()), DomainErrorCode.INVALID_INPUT, "The event has ended.");
    }
    if (fundingOrg != null
        && (!event.isPublished()
            || !event.getStartsAt().equals(previousStart)
            || !event.getEndsAt().equals(previousEnd))) {
      billing.fundOccurrence(actor, fundingOrg, event, confirmCredit);
    }
    if (publish && !event.isPublished()) {
      data.audit()
          .persist(
              new AccessAuditEntity(
                  event.getOrganizationId(), actor.id(), AccessAuditAction.EVENT_PUBLISHED, event.getId()));
      event.publish();
    }
    event.setTitle(title);
    event.setDescription(description);
    event.setLocation(location);
    event.setLatitude(input.latitude());
    event.setLongitude(input.longitude());
    event.setDiscoverable(input.discoverable());
    event.setEventDate(date);
    event.setTimezone(input.timezone());
    event.setVisibility(visibility);
    event.setSignupOpen(input.signupOpen());
    if (input.id() == null) {
      data.events().persist(event);
    } else if (event.isPublished()) {
      boolean intervalChanged =
          dateChanged
              || zoneChanged
              || !event.getStartsAt().equals(previousStart)
              || !event.getEndsAt().equals(previousEnd);
      if (intervalChanged || locationChanged) {
        changes.event(event, dateChanged || zoneChanged, intervalChanged, locationChanged);
      }
    }
    return reader.eventData(actor, event);
  }

  @Transactional
  public List<EventData> addEventDates(Actor actor, UUID sourceId, int revision, List<String> dates) {
    access.write(actor);
    require(!dates.isEmpty() && dates.size() <= 12, DomainErrorCode.INVALID_INPUT, "Choose 1–12 dates.");
    var requested = dates.stream().map(LocalDate::parse).sorted().toList();
    require(Set.copyOf(requested).size() == dates.size(), DomainErrorCode.INVALID_INPUT, "Select each date once.");
    var initial = eventRow(sourceId);
    var org = initial.getOrganizationId();
    access.requireOrganizer(actor, org);
    data.organizations().lockById(org).orElseThrow(StaffingService::unavailable);
    access.requireOrganizer(actor, org);
    var source = lockEvent(sourceId);
    require(!source.isCancelled(), DomainErrorCode.CLOSED, "Event cancelled.");
    require(source.getRevision() == revision, DomainErrorCode.CONFLICT, "Event changed. Refresh and try again.");
    validateSeries(source, requested, null);
    var series = data.series().findById(source.getSeriesId()).orElseThrow();
    if (series.getTitle() == null) {
      series.setTitle(source.getTitle());
    }
    requireCurrentDate(requested.getFirst(), source.getTimezone());
    for (var day : requested) {
      require(
          !data.events().existsBySeriesIdAndEventDate(series.getId(), day),
          DomainErrorCode.CONFLICT,
          "This series already includes " + day + ".");
    }
    creationLimit.reserve(actor.id(), requested.size());
    var jobs = data.jobs().findByEventIdAndRemovedFalseOrderById(sourceId);
    var shifts =
        data.shifts().findByJobEventIdAndRemovedFalseOrderByStartsAtAscIdAsc(sourceId).stream()
            .collect(Collectors.groupingBy(ShiftEntity::getJobId));
    var recipients =
        data.attendees().findByEventSeriesIdAndSeriesSourceTrue(series.getId()).stream()
            .map(a -> a.getId().getUserId())
            .distinct()
            .toList();
    var created = new ArrayList<EventData>();
    var supplies = data.supplies().findByEventIdOrderByName(sourceId);
    var zone = ZoneId.of(source.getTimezone());
    for (var day : requested) {
      var event = new EventEntity(UUID.randomUUID());
      event.setOrganizationId(org);
      event.setSeriesId(series.getId());
      String suffix = " · " + day;
      String base = source.getTitle();
      String previousSuffix = " · " + source.getEventDate();
      if (base.endsWith(previousSuffix)) {
        base = base.substring(0, base.length() - previousSuffix.length());
      }
      int titleEnd = Math.min(base.length(), 120 - suffix.length());
      if (titleEnd > 0 && Character.isHighSurrogate(base.charAt(titleEnd - 1))) {
        titleEnd--;
      }
      event.setTitle(base.substring(0, titleEnd).stripTrailing() + suffix);
      event.setDescription(source.getDescription());
      event.setLocation(source.getLocation());
      event.setLatitude(source.getLatitude());
      event.setLongitude(source.getLongitude());
      event.setTimezone(source.getTimezone());
      event.setEventDate(day);
      event.setWindow(
          moveTime(source.getStartsAt(), source, day, zone), moveTime(source.getEndsAt(), source, day, zone));
      checkWindow(event.getStartsAt(), event.getEndsAt());
      data.events().persist(event);
      for (var request : supplies) {
        data.supplies().persist(request.copy(event.getId()));
      }
      for (var recipient : recipients) {
        data.attendees().persist(new EventAttendeeEntity(new EventAttendeeId(event.getId(), recipient)));
      }
      for (var original : jobs) {
        var job = new JobEntity(UUID.randomUUID());
        job.setEventId(event.getId());
        job.setName(original.getName());
        job.setDescription(original.getDescription());
        job.setEligibility(original.getEligibility());
        job.setQuestions(original.getQuestions());
        job.setQueueRules(original.getQueueRules());
        data.jobs().persist(job);
        for (var slot : shifts.getOrDefault(original.getId(), List.of())) {
          var copy = new ShiftEntity(UUID.randomUUID());
          copy.setJobId(job.getId());
          copy.setCapacity(slot.getCapacity());
          copy.setQuestions(slot.getQuestions());
          copy.setQueueRules(slot.getQueueRules());
          var start = moveTime(slot.getStartsAt(), source, day, zone);
          var end = moveTime(slot.getEndsAt(), source, day, zone);
          require(
              end.isAfter(start) && !end.isAfter(start.plusSeconds(86400)),
              DomainErrorCode.INVALID_INPUT,
              "Check shift duration on " + day + ".");
          withinEvent(event, start, end);
          copy.setStartsAt(start);
          copy.setEndsAt(end);
          data.shifts().persist(copy);
        }
      }
      created.add(reader.eventData(actor, event));
    }
    return created;
  }

  private static Instant moveTime(Instant time, EventEntity source, LocalDate target, ZoneId destination) {
    var zone = ZoneId.of(source.getTimezone());
    var wall = time.atZone(zone).toLocalDateTime().plusDays(target.toEpochDay() - source.getEventDate().toEpochDay());
    var offsets = destination.getRules().getValidOffsets(wall);
    require(
        offsets.size() == 1,
        DomainErrorCode.INVALID_INPUT,
        "A clock change makes " + wall + " unavailable or ambiguous. Choose another date.");
    return wall.toInstant(offsets.getFirst());
  }

  // The event lock serializes all schedule changes and signups. Refresh rows looked up
  // before acquiring it so concurrent removals or edits cannot be overwritten.
  private JobEntity activeJob(UUID id) {
    return data.jobs().lockById(id).filter(job -> !job.isRemoved()).orElseThrow(StaffingService::unavailable);
  }

  private ShiftEntity activeShift(UUID id) {
    return data.shifts()
        .lockById(id)
        .filter(shift -> !shift.isRemoved() && !shift.isCancelled())
        .orElseThrow(StaffingService::unavailable);
  }

  private void requireUnbookedJob(UUID jobId) {
    require(
        !data.registrations().existsByShiftJobIdAndStatus(jobId, RegistrationStatus.CONFIRMED),
        DomainErrorCode.CONFLICT,
        "Remove confirmed registrations before changing this job.");
  }

  @Transactional
  public boolean deleteDraft(Actor actor, UUID id, int revision) {
    var event = editable(actor, id);
    require(
        event.getFirstPublishedAt() == null && !event.isPublished() && event.getRevision() == revision,
        DomainErrorCode.CONFLICT,
        "Only an unchanged, never-published draft can be deleted.");
    require(
        !data.invitations().existsByEventId(id),
        DomainErrorCode.CONFLICT,
        "A manager invitation references this draft.");
    data.attendees().deleteByIdEventId(id);
    data.managers().deleteByIdEventId(id);
    data.supplies().deleteAll(data.supplies().findByEventIdOrderByName(id));
    data.shifts().deleteByJobEventId(id);
    data.jobs().deleteByEventId(id);
    data.events().delete(event);
    return true;
  }

  @Transactional
  public boolean deleteShift(Actor actor, UUID id, int revision) {
    editable(actor, shiftRow(id).getJob().getEventId());
    var shift = activeShift(id);
    require(shift.getRevision() == revision, DomainErrorCode.CONFLICT, "Shift changed. Reload before deleting.");
    require(
        data.registrations().countByShiftIdAndStatus(id, RegistrationStatus.CONFIRMED) == 0,
        DomainErrorCode.CONFLICT,
        "Remove confirmed registrations before deleting this shift.");
    queue.requireEmptyShift(id);
    shift.remove();
    return true;
  }

  @Transactional
  public boolean deleteJob(Actor actor, UUID id, int revision, List<ShiftRevision> shifts) {
    editable(actor, jobRow(id).getEventId());
    var job = activeJob(id);
    var current = data.shifts().findByJobIdAndRemovedFalseOrderByStartsAtAscIdAsc(id);
    var expected = Set.copyOf(shifts);
    require(
        job.getRevision() == revision
            && current.size() == shifts.size()
            && current.stream().allMatch(s -> expected.contains(new ShiftRevision(s.getId(), s.getRevision()))),
        DomainErrorCode.CONFLICT,
        "Job or shifts changed. Reload before deleting.");
    require(
        current.stream().noneMatch(ShiftEntity::isCancelled),
        DomainErrorCode.CONFLICT,
        "Keep cancelled shifts for history.");
    requireUnbookedJob(id);
    queue.requireEmptyJob(id);
    current.forEach(ShiftEntity::remove);
    job.remove();
    return true;
  }

  @Transactional
  public JobData saveJob(Actor actor, JobInput input) {
    editable(actor, input.eventId());
    String name = text(input.name(), 120, true),
        description = text(input.description(), 1000, false),
        eligibility = text(input.eligibility(), 1000, false);
    JobEntity job;
    if (input.id() == null) {
      require(
          data.jobs().countByEventIdAndRemovedFalse(input.eventId()) < 20,
          DomainErrorCode.LIMIT_EXCEEDED,
          "Pilot events support at most 20 jobs.");
      job = new JobEntity(UUID.randomUUID());
      job.setEventId(input.eventId());
    } else {
      job = activeJob(input.id());
      require(job.getEventId().equals(input.eventId()), DomainErrorCode.NOT_FOUND, "Job unavailable.");
      require(
          input.revision() != null && input.revision() == job.getRevision(),
          DomainErrorCode.CONFLICT,
          "Job changed. Copy your edits and reload before saving.");
      if (!name.equals(job.getName())
          || !description.equals(job.getDescription())
          || !eligibility.equals(job.getEligibility())
          || !Objects.equals(job.getQuestions(), Questions.define(job.getQuestions(), input.questions()))) {
        requireUnbookedJob(job.getId());
      }
      job.advanceRevision();
    }
    job.setQueueRules(queue.settings(job.getQueueRules(), input.rules()));
    job.setName(name);
    job.setDescription(description);
    job.setEligibility(eligibility);
    job.setQuestions(Questions.define(job.getQuestions(), input.questions()));
    if (input.id() == null) {
      data.jobs().persist(job);
    }
    return reader.jobData(
        job,
        data.shifts().findByJobIdAndRemovedFalseOrderByStartsAtAscIdAsc(job.getId()),
        data.counts().confirmed(input.eventId()));
  }

  @Transactional
  public ShiftData saveShift(Actor actor, ShiftInput input) {
    UUID eventId = jobRow(input.jobId()).getEventId();
    var event = editable(actor, eventId);
    activeJob(input.jobId());
    Instant start = Instant.parse(input.startsAt()), end = Instant.parse(input.endsAt());
    require(
        end.isAfter(start) && !end.isAfter(start.plusSeconds(86400)),
        DomainErrorCode.INVALID_INPUT,
        "A shift must last more than zero and at most 24 hours.");
    withinEvent(event, start, end);
    require(
        input.capacity() >= 1 && input.capacity() <= 1000, DomainErrorCode.INVALID_INPUT, "Capacity must be 1–1000.");
    ShiftEntity shift;
    boolean moved = false;
    if (input.id() == null) {
      require(
          data.shifts().countByJobIdAndRemovedFalse(input.jobId()) < 100,
          DomainErrorCode.LIMIT_EXCEEDED,
          "Pilot jobs support at most 100 shifts.");
      shift = new ShiftEntity(UUID.randomUUID());
      shift.setJobId(input.jobId());
    } else {
      shift = activeShift(input.id());
      require(shift.getJobId().equals(input.jobId()), DomainErrorCode.NOT_FOUND, "Shift unavailable.");
      require(
          input.revision() != null && input.revision() == shift.getRevision(),
          DomainErrorCode.CONFLICT,
          "Shift changed. Copy your edits and reload before saving.");
      long filled = data.registrations().countByShiftIdAndStatus(shift.getId(), RegistrationStatus.CONFIRMED);
      require(
          input.capacity() >= filled,
          DomainErrorCode.CONFLICT,
          "Capacity cannot be lower than the number of confirmed volunteers.");
      if (!start.equals(shift.getStartsAt()) || !end.equals(shift.getEndsAt())) {
        Instant now = Instant.now();
        require(
            shift.getStartsAt().isAfter(now) && start.isAfter(now),
            DomainErrorCode.CONFLICT,
            "A shift cannot be moved once started or rescheduled into the past.");
        moved = true;
      }
      shift.advanceRevision();
    }
    boolean increased = input.id() != null && input.capacity() > shift.getCapacity();
    shift.setQueueRules(queue.settings(shift.getQueueRules(), input.rules()));
    shift.setStartsAt(start);
    shift.setEndsAt(end);
    shift.setCapacity(input.capacity());
    shift.setQuestions(Questions.define(shift.getQuestions(), input.questions()));
    if (input.id() == null) {
      data.shifts().persist(shift);
    }
    if (moved) {
      changes.shift(event, shift);
    } else if (increased) {
      queue.fill(shift);
    }
    return reader.shiftData(shift);
  }

  private RegistrationData registration(Actor actor, RegistrationEntity registration) {
    var event = registration.getShift().getJob().getEvent();
    if (!registration.getParticipant().getUserId().equals(actor.id())) {
      access.requireEvent(actor, event.getId(), event.getOrganizationId());
    }
    if (actor.organizationId() != null && !actor.organizationId().equals(event.getOrganizationId())) {
      Access.denied();
    }
    return new Schedule(reader.eventData(actor, event)).row(registration);
  }

  private RegistrationData registration(Actor actor, UUID id) {
    return registration(actor, data.registrations().findById(id).orElseThrow(StaffingService::unavailable));
  }

  public List<RegistrationData> myRegistrations(Actor actor, int first, int offset) {
    return myRegistrations(actor, first, offset, null);
  }

  public List<RegistrationData> myRegistrations(Actor actor, int first, int offset, Boolean past) {
    var filter = ownRegistrations(actor.id(), actor.organizationId());
    var order = Sort.Order.desc("createdAt");
    if (past != null) {
      filter = filter.and(registrationPeriod(past, Instant.now()));
      order = past ? Sort.Order.desc("bookedStart") : Sort.Order.asc("bookedStart");
    }
    var schedules = new HashMap<UUID, Schedule>();
    return data
        .registrations()
        .findAll(filter, RequestPages.page(first, offset, Sort.by(order, Sort.Order.asc("id"))))
        .stream()
        .map(r -> {
          var event = r.getShift().getJob().getEvent();
          return schedules.computeIfAbsent(event.getId(), id -> new Schedule(reader.eventData(actor, event))).row(r);
        })
        .toList();
  }

  public List<RegistrationData> coverage(Actor actor, UUID eventId, int first, int offset) {
    var page = RequestPages.page(first, offset, Sort.by("createdAt", "id"));
    var event = eventRow(eventId);
    access.requireEvent(actor, eventId, event.getOrganizationId());
    var rows = data.registrations().findByShiftJobEventIdAndStatus(eventId, RegistrationStatus.CONFIRMED, page);
    if (rows.isEmpty()) {
      return List.of();
    }
    var schedule = new Schedule(reader.eventData(actor, event));
    return rows.stream().map(schedule::row).toList();
  }

  public List<Member> members(Actor actor, UUID org, int first, int offset) {
    var page = RequestPages.page(first, offset, Sort.by("user.displayName", "id.userId"));
    if (!access.memberList(actor, org)) {
      Access.denied();
    }
    boolean manager = access.manageOrganization(actor, org);
    var members = data.memberships().findByIdOrganizationId(org, page);
    var grants =
        manager
            ? data.counts().eventGrants(org, members.stream().map(m -> m.getId().getUserId()).toList())
            : Map.<UUID, Integer>of();
    return members.stream()
        .map(m ->
            new Member(
                m.getId().getUserId(),
                m.getUser().getDisplayName(),
                Access.reference(org, m.getId().getUserId()),
                m.isCanManage(),
                m.isCanManage() || m.isCanOrganize(),
                m.isOwner(),
                m.isCanOrganize(),
                manager ? grants.getOrDefault(m.getId().getUserId(), 0) : null))
        .toList();
  }

  @Transactional
  public RegistrationData signup(Actor actor, UUID shiftId, UUID targetUser, UUID request, boolean assignment) {
    return signup(actor, shiftId, targetUser, request, assignment, null);
  }

  public List<Answer> previousAnswers(Actor actor, UUID shiftId) {
    var shift = shiftRow(shiftId);
    if (shift.isRemoved() || shift.getJob().isRemoved()) {
      throw unavailable();
    }
    var event = shift.getJob().getEvent();
    if (!event.isPublished() || !access.participate(actor, event.getId(), event.getOrganizationId())) {
      Access.denied();
    }
    var wanted = Questions.forShift(shift);
    if (wanted.isEmpty()) {
      return List.of();
    }
    var matches = new HashMap<UUID, Answer>();
    for (var row :
        data.registrations()
            .findByParticipantUserIdAndStatusAndShiftJobEventSeriesIdOrderByCreatedAtDesc(
                actor.id(), RegistrationStatus.CONFIRMED, event.getSeriesId())) {
      for (var answer : Questions.answers(row.visibleAnswers(row.getShift().getJob().getEvent().getEndsAt()))) {
        if (wanted.containsKey(answer.questionId())) {
          matches.putIfAbsent(answer.questionId(), answer);
        }
      }
      if (matches.size() == wanted.size()) {
        break;
      }
    }
    return List.copyOf(matches.values());
  }

  @Transactional
  public RegistrationData signup(
      Actor actor, UUID shiftId, UUID targetUser, UUID request, boolean assignment, List<AnswerInput> answers) {
    access.write(actor);
    var shift = shiftRow(shiftId);
    UUID eventId = shift.getJob().getEventId();
    var event = lockEvent(eventId);
    UUID org = event.getOrganizationId();
    if (!assignment && !actor.id().equals(targetUser)) {
      Access.denied();
    }
    if (assignment) {
      access.requireEvent(actor, eventId, org);
    } else if (!access.participate(actor, eventId, org)) {
      Access.denied();
    }
    require(
        access.participate(new Actor(targetUser, null, false, true), eventId, org),
        DomainErrorCode.FORBIDDEN,
        "Participant does not have access to this event.");
    data.users().lockActive(targetUser);
    var participant = data.participants().findByUserId(targetUser).orElseThrow(StaffingService::unavailable);
    participant = data.participants().lockById(participant.getId()).orElseThrow(StaffingService::unavailable);
    String fingerprint =
        SecurityConfig.digest(
            (assignment ? "assign" : "signup") + shiftId + targetUser + Questions.fingerprint(answers));
    var receiptId = new ReceiptId(actor.id(), request);
    var receipt = data.receipts().findById(receiptId);
    if (receipt.isPresent()) {
      require(
          receipt.get().getFingerprint().equals(fingerprint),
          DomainErrorCode.CONFLICT,
          "This request ID was already used for another action.");
      return registration(actor, receipt.get().getResultId());
    }
    require(event.isSignupOpen() && event.isPublished(), DomainErrorCode.CLOSED, "Signup is closed for this event.");
    shift = data.shifts().lockById(shiftId).orElseThrow(StaffingService::unavailable);
    if (shift.isRemoved() || shift.isCancelled()) {
      throw unavailable();
    }
    require(event.getEndsAt().isAfter(Instant.now()), DomainErrorCode.CLOSED, "This event date has passed.");
    require(shift.getEndsAt().isAfter(Instant.now()), DomainErrorCode.CLOSED, "This shift has ended.");
    var previous =
        data.registrations()
            .findByParticipantIdAndShiftIdAndStatus(participant.getId(), shiftId, RegistrationStatus.CONFIRMED);
    RegistrationEntity registration;
    if (previous.isPresent()) {
      registration = previous.get();
    } else {
      activeJob(shift.getJobId());
      registration = queue.direct(shift, participant, answers, assignment ? actor.id() : null);
      if (assignment && !actor.id().equals(targetUser)) {
        push.notifyUser(eventId, targetUser);
      }
    }
    var savedReceipt = new MutationReceiptEntity(receiptId, eventId);
    savedReceipt.setFingerprint(fingerprint);
    savedReceipt.setResultId(registration.getId());
    data.receipts().persist(savedReceipt);
    // New entities use scalar FK setters; retrieve navigations only after the insert is visible.
    data.registrations().flush();
    return new Schedule(reader.eventData(actor, event))
        .row(
            registration,
            targetUser,
            data.users().findById(targetUser).orElseThrow(StaffingService::unavailable).getDisplayName());
  }

  @Transactional
  public RegistrationData cancel(Actor actor, UUID id, boolean manager) {
    access.write(actor);
    var registration = data.registrations().findById(id).orElseThrow(StaffingService::unavailable);
    var participant = registration.getParticipant();
    var event = registration.getShift().getJob().getEvent();
    lockEvent(event.getId());
    if (manager) {
      access.requireEvent(actor, event.getId(), event.getOrganizationId());
    } else if (!participant.getUserId().equals(actor.id())) {
      Access.denied();
    }
    if (actor.organizationId() != null && !actor.organizationId().equals(event.getOrganizationId())) {
      Access.denied();
    }
    data.participants().lockById(participant.getId()).orElseThrow(StaffingService::unavailable);
    registration = data.registrations().lockById(id).orElseThrow(StaffingService::unavailable);
    if (!registration.getParticipantId().equals(participant.getId())) {
      throw unavailable();
    }
    if (registration.isCancelledBySchedule()) {
      return registration(actor, registration);
    }
    boolean released = registration.getStatus() == RegistrationStatus.CONFIRMED;
    registration.setStatus(RegistrationStatus.CANCELLED);
    registration.setUpdatedAt(Instant.now());
    if (!data.registrations()
        .existsByParticipantIdAndShiftJobEventIdAndStatus(
            participant.getId(), event.getId(), RegistrationStatus.CONFIRMED)) {
      participant.getEventConsent().remove(event.getId());
    }
    if (released) {
      if (manager && !actor.id().equals(participant.getUserId())) {
        push.notifyUser(event.getId(), participant.getUserId());
      }
      data.registrations().flush();
      var shift = activeShift(registration.getShiftId());
      activeJob(shift.getJobId());
      queue.fill(shift);
    }
    return registration(actor, registration);
  }
}
