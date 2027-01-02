package org.rallyboro.staffing;

import static org.rallyboro.staffing.DomainException.require;
import static org.rallyboro.staffing.StaffingService.checkWindow;
import static org.rallyboro.staffing.StaffingService.requireCurrentDate;
import static org.rallyboro.staffing.StaffingService.text;
import static org.rallyboro.staffing.StaffingService.withinEvent;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.persistence.EventEntity;
import org.rallyboro.persistence.EventSeriesEntity;
import org.rallyboro.persistence.EventTemplateEntity;
import org.rallyboro.persistence.EventTemplateRepository;
import org.rallyboro.persistence.JobEntity;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.QueueRules;
import org.rallyboro.persistence.RsvpRules;
import org.rallyboro.persistence.ShiftEntity;
import org.rallyboro.persistence.SupplyEntity;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
@Transactional(readOnly = true)
public class Templates {
  public record TemplateInput(
      UUID organizationId,
      UUID id,
      Integer revision,
      String name,
      String description,
      UUID sourceId,
      boolean entireSeries) {}

  public record Template(UUID id, int revision, String name, String description, List<Occurrence> dates) {}

  public record Occurrence(int offset, String title, String timezone, int jobs, int shifts, int supplies) {}

  // Store relative local times only. Date changes across midnight survive a change of season.
  private record Wall(int day, String time) {
    static Wall from(EventEntity event, Instant instant) {
      var local = instant.atZone(ZoneId.of(event.getTimezone()));
      return new Wall(
          Math.toIntExact(local.toLocalDate().toEpochDay() - event.getEventDate().toEpochDay()),
          local.toLocalTime().toString());
    }

    Instant on(LocalDate date, ZoneId zone) {
      var local = date.plusDays(day).atTime(LocalTime.parse(time));
      var offsets = zone.getRules().getValidOffsets(local);
      require(
          offsets.size() == 1,
          DomainErrorCode.INVALID_INPUT,
          "A clock change makes " + local + " ambiguous or unavailable. Choose a different date.");
      return local.toInstant(offsets.getFirst());
    }
  }

  private record Slot(Wall start, Wall end, int capacity, String questions, QueueRules rules) {}

  private record Job(
      String name, String description, String eligibility, String questions, QueueRules rules, List<Slot> slots) {}

  private record Item(UUID key, String name, String description, boolean durable, int quantity) {}

  private record Plan(
      int offset,
      String title,
      boolean dated,
      String description,
      String location,
      Double latitude,
      Double longitude,
      String timezone,
      Wall start,
      Wall end,
      RsvpRules rsvpRules,
      List<Job> jobs,
      List<Item> supplies) {
    Occurrence summary() {
      return new Occurrence(
          offset, title, timezone, jobs.size(), jobs.stream().mapToInt(j -> j.slots().size()).sum(), supplies.size());
    }
  }

  private final Access access;
  private final PersistenceRepositories data;
  private final EventTemplateRepository repository;
  private final boolean enabled;
  private static final ObjectMapper JSON = new ObjectMapper();

  private final EventCreationLimit creationLimit;

  public Templates(
      EventCreationLimit creationLimit,
      Access access,
      PersistenceRepositories data,
      EventTemplateRepository repository,
      @Value("${rallyboro.templates-enabled:false}") boolean enabled) {
    this.creationLimit = creationLimit;
    this.access = access;
    this.data = data;
    this.repository = repository;
    this.enabled = enabled;
  }

  public boolean enabled() {
    return enabled;
  }

  private void authorize(Actor actor, UUID org, boolean write) {
    require(enabled, DomainErrorCode.FEATURE_DISABLED, "Templates are disabled.");
    access.requireOrganizer(actor, org);
    if (write) {
      access.write(actor);
      data.organizations().lockById(org).orElseThrow(StaffingService::unavailable);
      access.requireOrganizer(actor, org);
    }
  }

  private EventTemplateEntity lock(UUID org, UUID id, Integer revision) {
    var row =
        repository
            .lockById(id)
            .filter(t -> t.getOrganizationId().equals(org))
            .orElseThrow(StaffingService::unavailable);
    require(
        revision != null && revision == row.getRevision(),
        DomainErrorCode.CONFLICT,
        "Template changed. Reload and review it again.");
    return row;
  }

  private List<Plan> plans(EventTemplateEntity row) {
    return List.of(JSON.readValue(row.getSnapshot(), Plan[].class));
  }

  private Template summary(EventTemplateEntity row) {
    return new Template(
        row.getId(),
        row.getRevision(),
        row.getName(),
        row.getDescription(),
        plans(row).stream().map(Plan::summary).toList());
  }

  public List<Template> list(Actor actor, UUID org) {
    authorize(actor, org, false);
    return repository.findByOrganizationIdOrderByName(org).stream().map(this::summary).toList();
  }

  @Transactional
  public Template save(Actor actor, TemplateInput input) {
    var org = input.organizationId();
    authorize(actor, org, true);
    var row = input.id() == null ? new EventTemplateEntity(org) : lock(org, input.id(), input.revision());
    String snapshot = row.getSnapshot();
    if (input.sourceId() != null) {
      var source =
          data.events()
              .findById(input.sourceId())
              .filter(e -> e.getOrganizationId().equals(org))
              .orElseThrow(StaffingService::unavailable);
      var events =
          input.entireSeries() ? data.events().findBySeriesIdOrderByEventDate(source.getSeriesId()) : List.of(source);
      var ordered =
          events.stream()
              .map(EventEntity::getId)
              .sorted()
              .map(id -> data.events().lockById(id).orElseThrow(StaffingService::unavailable))
              .sorted(Comparator.comparing(EventEntity::getEventDate))
              .toList();
      var keys = new HashMap<UUID, UUID>();
      var first = ordered.getFirst().getEventDate();
      snapshot = JSON.writeValueAsString(ordered.stream().map(e -> capture(e, first, keys)).toList());
    }
    require(snapshot != null, DomainErrorCode.INVALID_INPUT, "Choose an existing event or series.");
    row.revise(text(input.name(), 120, true), text(input.description(), 1000, false), snapshot);
    if (input.id() == null) {
      repository.persist(row);
    }
    return summary(row);
  }

  private Plan capture(EventEntity event, LocalDate first, Map<UUID, UUID> keys) {
    var id = event.getId();
    var slots =
        data.shifts().findByJobEventIdAndRemovedFalseOrderByStartsAtAscIdAsc(id).stream()
            .collect(Collectors.groupingBy(ShiftEntity::getJobId));
    var jobs =
        data.jobs().findByEventIdAndRemovedFalseOrderById(id).stream()
            .map(j ->
                new Job(
                    j.getName(),
                    j.getDescription(),
                    j.getEligibility(),
                    j.getQuestions(),
                    j.getQueueRules(),
                    slots.getOrDefault(j.getId(), List.of()).stream()
                        .map(s ->
                            new Slot(
                                Wall.from(event, s.getStartsAt()),
                                Wall.from(event, s.getEndsAt()),
                                s.getCapacity(),
                                s.getQuestions(),
                                s.getQueueRules()))
                        .toList()))
            .toList();
    var items =
        data.supplies().findByEventIdOrderByName(id).stream()
            .map(s ->
                new Item(
                    keys.computeIfAbsent(s.getItemKey(), ignored -> UUID.randomUUID()),
                    s.getName(),
                    s.getDescription(),
                    s.isDurable(),
                    s.getQuantity()))
            .toList();
    String suffix = " · " + event.getEventDate();
    String title = event.getTitle();
    boolean dated = title.endsWith(suffix) && title.length() > suffix.length();
    if (dated) {
      title = title.substring(0, title.length() - suffix.length());
    }
    return new Plan(
        Math.toIntExact(event.getEventDate().toEpochDay() - first.toEpochDay()),
        title,
        dated,
        event.getDescription(),
        event.getLocation(),
        event.getLatitude(),
        event.getLongitude(),
        event.getTimezone(),
        Wall.from(event, event.getStartsAt()),
        Wall.from(event, event.getEndsAt()),
        event.getRsvpRules(),
        jobs,
        items);
  }

  @Transactional
  public boolean delete(Actor actor, UUID org, UUID id, int revision) {
    authorize(actor, org, true);
    repository.delete(lock(org, id, revision));
    return true;
  }

  @Transactional
  public List<UUID> apply(Actor actor, UUID org, UUID id, int revision, String startDate, List<Integer> offsets) {
    authorize(actor, org, true);
    var plans = plans(lock(org, id, revision));
    var selected = Set.copyOf(offsets);
    var dates = plans.stream().filter(p -> selected.contains(p.offset())).toList();
    require(
        !dates.isEmpty() && dates.size() == offsets.size(),
        DomainErrorCode.INVALID_INPUT,
        "Choose at least one date and select each date once.");
    var start = LocalDate.parse(startDate);
    var first = start.plusDays(dates.getFirst().offset());
    require(
        start.plusDays(dates.getLast().offset()).isBefore(first.plusYears(1)),
        DomainErrorCode.INVALID_INPUT,
        "A series must fit within 12 months.");
    creationLimit.reserve(actor.id(), dates.size());
    var series = new EventSeriesEntity(org);
    if (dates.size() > 1) {
      series.setTitle(plans.getFirst().title());
    }
    data.series().persist(series);
    var keys = new HashMap<UUID, UUID>();
    return dates.stream().map(p -> create(org, series.getId(), p, start.plusDays(p.offset()), keys)).toList();
  }

  private UUID create(UUID org, UUID series, Plan plan, LocalDate date, Map<UUID, UUID> keys) {
    requireCurrentDate(date, plan.timezone());
    var zone = ZoneId.of(plan.timezone());
    var event = new EventEntity(UUID.randomUUID());
    event.setOrganizationId(org);
    event.setSeriesId(series);
    event.setTitle(plan.title() + (plan.dated() ? " · " + date : ""));
    event.setDescription(plan.description());
    event.setRsvpRules(plan.rsvpRules() == null ? RsvpRules.OFF : plan.rsvpRules());
    event.setLocation(plan.location());
    event.setLatitude(plan.latitude());
    event.setLongitude(plan.longitude());
    event.setTimezone(plan.timezone());
    event.setEventDate(date);
    event.setWindow(plan.start().on(date, zone), plan.end().on(date, zone));
    checkWindow(event.getStartsAt(), event.getEndsAt());
    data.events().persist(event);
    for (var item : plan.supplies()) {
      data.supplies()
          .persist(
              new SupplyEntity(
                  event.getId(),
                  keys.computeIfAbsent(item.key(), ignored -> UUID.randomUUID()),
                  item.name(),
                  item.description(),
                  item.durable(),
                  item.quantity()));
    }
    for (var original : plan.jobs()) {
      var job = new JobEntity(UUID.randomUUID());
      job.setEventId(event.getId());
      job.setName(original.name());
      job.setDescription(original.description());
      job.setEligibility(original.eligibility());
      job.setQuestions(original.questions());
      job.setQueueRules(original.rules());
      data.jobs().persist(job);
      for (var slot : original.slots()) {
        var shift = new ShiftEntity(UUID.randomUUID());
        shift.setJobId(job.getId());
        shift.setCapacity(slot.capacity());
        shift.setQuestions(slot.questions());
        shift.setQueueRules(slot.rules());
        shift.setStartsAt(slot.start().on(date, zone));
        shift.setEndsAt(slot.end().on(date, zone));
        require(
            shift.getEndsAt().isAfter(shift.getStartsAt()), DomainErrorCode.INVALID_INPUT, "Check shifts on " + date);
        withinEvent(event, shift.getStartsAt(), shift.getEndsAt());
        data.shifts().persist(shift);
      }
    }
    return event.getId();
  }
}
