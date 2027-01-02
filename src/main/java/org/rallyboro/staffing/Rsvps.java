package org.rallyboro.staffing;

import static org.rallyboro.staffing.DomainException.require;

import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.domain.RegistrationStatus;
import org.rallyboro.persistence.EventEntity;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.RsvpEntity;
import org.rallyboro.persistence.RsvpEntity.Answer;
import org.rallyboro.persistence.RsvpRules;
import org.rallyboro.persistence.UserEntity;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class Rsvps {
  public record Response(UUID version, Answer answer, int guests, boolean awaiting) {}

  public record Person(UUID userId, String name, String reference, Response response) {}

  public record DateOption(
      UUID eventId, String date, int revision, Response mine, boolean open, Integer remaining, RsvpRules rules) {}

  public record Summary(
      long attending,
      long maybe,
      int declined,
      Integer remaining,
      Response mine,
      boolean holdsShift,
      List<DateOption> dates,
      List<Person> people) {}

  public record Selection(UUID eventId, int revision, UUID version) {}

  public record Input(List<Selection> dates, Answer answer, int guests, UUID userId) {}

  private final PersistenceRepositories data;
  private final Access access;
  private final boolean enabled;
  private final ManagedGuestPolicy managed;

  public boolean enabled() {
    return enabled;
  }

  public Rsvps(
      PersistenceRepositories data,
      Access access,
      ManagedGuestPolicy managed,
      @Value("${rallyboro.rsvps-enabled:false}") boolean enabled) {
    this.managed = managed;
    this.data = data;
    this.access = access;
    this.enabled = enabled;
  }

  RsvpRules settings(EventEntity event) {
    return enabled ? event.getRsvpRules() : null;
  }

  boolean active(EventEntity event) {
    return enabled && event.getRsvpRules().enabled();
  }

  private void checkEnabled() {
    require(enabled, DomainErrorCode.FEATURE_DISABLED, "RSVPs are disabled.");
  }

  private static long count(List<RsvpEntity> rows) {
    return rows.stream().mapToLong(RsvpEntity::attending).sum();
  }

  private static Integer remaining(EventEntity event, List<RsvpEntity> rows) {
    var limit = event.getRsvpRules().capacity();
    return limit == null ? null : Math.toIntExact(limit - count(rows));
  }

  private static boolean fits(RsvpRules rules, int guests) {
    return guests >= 0
        && guests < Integer.MAX_VALUE
        && (guests == 0 || rules.allowGuests() && (rules.guestLimit() == null || guests <= rules.guestLimit()));
  }

  // Caller holds the event lock. Enabling attendance includes all existing confirmed volunteers.
  void configure(EventEntity event, RsvpRules rules, boolean creating) {
    if (rules == null) {
      return;
    }
    checkEnabled();
    require(
        (rules.capacity() == null || rules.capacity() > 0)
            && (rules.guestLimit() == null || rules.allowGuests() && rules.guestLimit() > 0),
        DomainErrorCode.INVALID_INPUT,
        "Use positive limits or leave them blank.");
    var previous = event.getRsvpRules();
    if (rules.equals(previous)) {
      return;
    }
    var rows = creating ? List.<RsvpEntity>of() : data.rsvps().findByEventId(event.getId());
    require(
        rules.enabled() || rows.isEmpty(), DomainErrorCode.CONFLICT, "Remove existing RSVPs before disabling them.");
    require(
        rows.stream().allMatch(r -> fits(rules, r.getGuests())),
        DomainErrorCode.CONFLICT,
        "An RSVP already includes more guests than this limit.");
    var volunteers = new HashSet<UUID>();
    if (!creating && rules.enabled() && !previous.enabled()) {
      data.registrations()
          .findByShiftJobEventIdAndStatus(event.getId(), RegistrationStatus.CONFIRMED, Pageable.unpaged())
          .forEach(r -> volunteers.add(r.getParticipant().getUserId()));
    }
    require(
        rules.capacity() == null || count(rows) + volunteers.size() <= rules.capacity(),
        DomainErrorCode.FULL,
        "Capacity must cover all attending guests and volunteers.");
    event.setRsvpRules(rules.enabled() ? rules : RsvpRules.OFF);
    for (var user : volunteers) {
      data.rsvps().persist(new RsvpEntity(event.getId(), user, Answer.ATTENDING, 0));
    }
  }

  boolean canRegister(EventEntity event, UUID user) {
    if (!active(event) || event.getRsvpRules().capacity() == null) {
      return true;
    }
    var mine = data.rsvps().findByEventIdAndUserId(event.getId(), user);
    if (mine.isPresent() && mine.get().getAnswer() == Answer.ATTENDING) {
      return true;
    }
    return count(data.rsvps().findByEventId(event.getId())) + 1 + mine.map(RsvpEntity::getGuests).orElse(0)
        <= event.getRsvpRules().capacity();
  }

  void register(EventEntity event, UUID user) {
    if (!active(event)) {
      return;
    }
    require(canRegister(event, user), DomainErrorCode.FULL, "There is not enough event capacity for this RSVP.");
    var row = data.rsvps().findByEventIdAndUserId(event.getId(), user);
    if (row.isEmpty()) {
      data.rsvps().persist(new RsvpEntity(event.getId(), user, Answer.ATTENDING, 0));
    } else {
      row.get().respond(Answer.ATTENDING, row.get().getGuests());
    }
  }

  private static Response response(RsvpEntity row) {
    return new Response(row.getVersion(), row.getAnswer(), row.getGuests(), row.isAwaiting());
  }

  private static Response mine(List<RsvpEntity> rows, UUID user) {
    return rows.stream().filter(row -> row.getUserId().equals(user)).findFirst().map(Rsvps::response).orElse(null);
  }

  private boolean held(UUID event, UUID user) {
    return data.registrations()
        .existsByParticipantUserIdAndShiftJobEventIdAndStatus(user, event, RegistrationStatus.CONFIRMED);
  }

  private static boolean published(EventEntity event) {
    return event.isPublished() && !event.isCancelled();
  }

  private static boolean open(EventEntity event, Response mine, Instant now) {
    return published(event)
        && event.getStartsAt().isAfter(now)
        && (event.isSignupOpen() || mine != null && mine.awaiting());
  }

  List<Person> roster(EventEntity event, List<RsvpEntity> rows) {
    var names =
        data.users().findAllById(rows.stream().map(RsvpEntity::getUserId).toList()).stream()
            .collect(Collectors.toMap(UserEntity::getId, UserEntity::getDisplayName));
    return rows.stream()
        .map(r ->
            new Person(
                r.getUserId(), names.get(r.getUserId()), Access.reference(event.getId(), r.getUserId()), response(r)))
        .sorted(Comparator.comparing(Person::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Person::reference))
        .toList();
  }

  List<RsvpEntity> participants(EventEntity event) {
    if (!active(event)) {
      return List.of();
    }
    return data.rsvps().findByEventId(event.getId()).stream()
        .filter(row -> row.getAnswer() != Answer.DECLINED)
        .toList();
  }

  List<RsvpEntity> upcoming(UUID user) {
    if (!enabled) {
      return List.of();
    }
    var now = Instant.now();
    return data.rsvps().findByUserId(user).stream()
        .filter(row ->
            active(row.getEvent())
                && published(row.getEvent())
                && row.getEvent().getEndsAt().isAfter(now)
                && row.getAnswer() == Answer.ATTENDING
                && !row.isAwaiting())
        .toList();
  }

  public record Upcoming(UUID eventId, String title, String date, Response response) {}

  public List<Upcoming> mine(Actor actor) {
    if (!enabled) {
      return List.of();
    }
    var now = Instant.now();
    return data.rsvps().findByUserId(actor.id()).stream()
        .filter(row ->
            active(row.getEvent())
                && published(row.getEvent())
                && row.getEvent().getEndsAt().isAfter(now)
                && access.participate(actor, row.getEventId(), row.getEvent().getOrganizationId()))
        .sorted(Comparator.comparing(row -> row.getEvent().getStartsAt()))
        .map(row ->
            new Upcoming(
                row.getEventId(), row.getEvent().getTitle(), row.getEvent().getEventDate().toString(), response(row)))
        .toList();
  }

  public Summary summary(Actor actor, UUID id) {
    checkEnabled();
    var event = data.events().findById(id).orElseThrow(StaffingService::unavailable);
    var manager = access.manageEvent(actor, id, event.getOrganizationId());
    if (!active(event)
        || event.isCancelled()
        || !manager && !(published(event) && access.participate(actor, id, event.getOrganizationId()))) {
      Access.denied();
    }
    var now = Instant.now();
    var events =
        data.events().findBySeriesIdOrderByEventDate(event.getSeriesId()).stream()
            .filter(e ->
                e.getId().equals(id)
                    || active(e)
                        && published(e)
                        && e.getStartsAt().isAfter(now)
                        && !e.getEventDate().isBefore(event.getEventDate())
                        && access.participate(actor, e.getId(), e.getOrganizationId()))
            .toList();
    var grouped =
        data.rsvps().findByEventIdIn(events.stream().map(EventEntity::getId).toList()).stream()
            .collect(Collectors.groupingBy(RsvpEntity::getEventId));
    var dates =
        events.stream()
            .map(e -> {
              var rows = grouped.getOrDefault(e.getId(), List.of());
              var own = mine(rows, actor.id());
              return new DateOption(
                  e.getId(),
                  e.getEventDate().toString(),
                  e.getRevision(),
                  own,
                  open(e, own, now),
                  remaining(e, rows),
                  e.getRsvpRules());
            })
            .toList();
    var rows = grouped.getOrDefault(id, List.of());
    return new Summary(
        count(rows),
        rows.stream().filter(r -> r.getAnswer() == Answer.MAYBE).mapToLong(r -> 1L + r.getGuests()).sum(),
        manager ? (int) rows.stream().filter(r -> r.getAnswer() == Answer.DECLINED).count() : 0,
        remaining(event, rows),
        mine(rows, actor.id()),
        held(id, actor.id()),
        dates,
        manager ? roster(event, rows) : List.of());
  }

  @Transactional
  public boolean respond(Actor actor, Input input) {
    checkEnabled();
    access.write(actor);
    var dates = input.dates();
    boolean manager = input.userId() != null;
    require(
        !dates.isEmpty()
            && dates.size() <= (manager ? 1 : 366)
            && dates.stream().map(Selection::eventId).distinct().count() == dates.size(),
        DomainErrorCode.INVALID_INPUT,
        "Choose distinct event dates.");
    var user = manager ? input.userId() : actor.id();
    var events =
        dates.stream()
            .map(Selection::eventId)
            .sorted()
            .map(id -> data.events().lockById(id).orElseThrow(StaffingService::unavailable))
            .toList();
    require(
        events.stream().allMatch(e -> e.getSeriesId().equals(events.getFirst().getSeriesId())),
        DomainErrorCode.INVALID_INPUT,
        "Choose dates in one series.");
    var now = Instant.now();
    if (manager) {
      var target = events.getFirst();
      access.requireEvent(actor, target.getId(), target.getOrganizationId());
    }
    data.users().lockActive(user);
    for (var event : events) {
      var id = event.getId();
      if (!manager && !access.participate(actor, id, event.getOrganizationId())) {
        Access.denied();
      }
      var selection = dates.stream().filter(d -> id.equals(d.eventId())).findFirst().orElseThrow();
      var previous = data.rsvps().findByEventIdAndUserId(id, user).orElse(null);
      if (manager
          && previous == null
          && !(data.guests()
                  .findById(user)
                  .filter(g ->
                      managed.canIssue(actor, g, id, event.getOrganizationId()) && !data.guests().pastRetention(user))
                  .isPresent()
              && access.participate(new Actor(user, null, false, true), id, event.getOrganizationId()))) {
        Access.denied();
      }
      require(
          active(event)
              && published(event)
              && (manager
                  ? event.getEndsAt().isAfter(now)
                  : open(event, previous == null ? null : response(previous), now)),
          DomainErrorCode.CLOSED,
          "RSVPs are closed for " + event.getEventDate() + ".");
      require(
          selection.revision() == event.getRevision()
              && Objects.equals(selection.version(), previous == null ? null : previous.getVersion()),
          DomainErrorCode.CONFLICT,
          "The event or RSVP changed. Refresh and review your response.");
      require(
          fits(event.getRsvpRules(), input.guests())
              && (input.guests() == 0 || input.answer() != null && input.answer() != Answer.DECLINED),
          DomainErrorCode.INVALID_INPUT,
          "Check the additional guest limit for " + event.getEventDate() + ".");
      if (input.answer() != Answer.ATTENDING) {
        require(
            !held(id, user),
            DomainErrorCode.CONFLICT,
            "Drop confirmed shifts before changing attendance for " + event.getEventDate() + ".");
      }
      if (input.answer() == null) {
        if (previous != null) {
          data.rsvps().delete(previous);
        }
        continue;
      }
      if (input.answer() == Answer.ATTENDING && event.getRsvpRules().capacity() != null) {
        long total =
            count(data.rsvps().findByEventId(id)) - (previous == null ? 0 : previous.attending()) + 1 + input.guests();
        require(
            total <= event.getRsvpRules().capacity(),
            DomainErrorCode.FULL,
            "Not enough places on " + event.getEventDate() + ".");
      }
      if (previous == null) {
        data.rsvps().persist(new RsvpEntity(id, user, input.answer(), input.guests()));
      } else {
        previous.respond(input.answer(), input.guests());
      }
    }
    return true;
  }
}
