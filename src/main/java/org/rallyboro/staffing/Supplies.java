package org.rallyboro.staffing;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.persistence.CommitmentEntity;
import org.rallyboro.persistence.EventEntity;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.SupplyEntity;
import org.rallyboro.persistence.UserEntity;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class Supplies {
  public record SupplyInput(
      UUID eventId, UUID id, Integer revision, String name, String description, boolean durable, int quantity) {}

  public record SupplySelection(UUID id, int revision, int previous, String eventDate) {}

  public record Mine(
      UUID id,
      UUID eventId,
      String title,
      String eventDate,
      String name,
      int quantity,
      int revision,
      boolean awaiting) {}

  public record Contributor(String reference, String name, int quantity, boolean awaiting) {}

  public record DateOption(UUID id, String eventDate, int revision, int remaining, int mine, boolean open) {}

  public record Request(
      UUID id,
      String name,
      String description,
      boolean durable,
      int quantity,
      int revision,
      int remaining,
      int mine,
      boolean awaiting,
      List<DateOption> dates,
      List<Contributor> contributors) {}

  private final PersistenceRepositories data;
  private final Access access;
  private final StaffingService staffing;

  public Supplies(PersistenceRepositories data, Access access, StaffingService staffing) {
    this.data = data;
    this.access = access;
    this.staffing = staffing;
  }

  private static DomainException unavailable() {
    return new DomainException(DomainErrorCode.NOT_FOUND, "Supply request unavailable.");
  }

  private static void check(boolean valid, String message) {
    if (!valid) {
      throw new DomainException(DomainErrorCode.INVALID_INPUT, message);
    }
  }

  private static void current(boolean valid) {
    if (!valid) {
      throw new DomainException(DomainErrorCode.CONFLICT, "Supplies changed. Refresh and try again.");
    }
  }

  private static boolean open(EventEntity event) {
    return event.isPublished() && event.isSignupOpen() && event.getEndsAt().isAfter(Instant.now());
  }

  private static int total(List<CommitmentEntity> rows) {
    return rows.stream().mapToInt(CommitmentEntity::getQuantity).sum();
  }

  private static CommitmentEntity own(List<CommitmentEntity> rows, Actor actor) {
    return rows.stream().filter(c -> c.getUserId().equals(actor.id())).findFirst().orElse(null);
  }

  public List<Mine> mine(Actor actor) {
    var rows = data.commitments().findByUserIdAndCancelledFalse(actor.id());
    if (rows.isEmpty()) {
      return List.of();
    }
    var requests =
        data.supplies().findAllById(rows.stream().map(CommitmentEntity::getRequestId).toList()).stream()
            .collect(Collectors.toMap(SupplyEntity::getId, Function.identity()));
    var events =
        data.events().findAllById(requests.values().stream().map(SupplyEntity::getEventId).toList()).stream()
            .collect(Collectors.toMap(EventEntity::getId, Function.identity()));
    return rows.stream()
        .filter(c -> requests.containsKey(c.getRequestId()))
        .map(c -> {
          var item = requests.get(c.getRequestId());
          var e = events.get(item.getEventId());
          if (!e.getEndsAt().isAfter(Instant.now())
              || (actor.organizationId() != null && !actor.organizationId().equals(e.getOrganizationId()))) {
            return null;
          }
          boolean visible = e.isPublished() && access.participate(actor, e.getId(), e.getOrganizationId());
          return new Mine(
              item.getId(),
              visible ? e.getId() : null,
              visible ? e.getTitle() : null,
              e.getEventDate().toString(),
              item.getName(),
              c.getQuantity(),
              item.getRevision(),
              c.getResponseId() != null);
        })
        .filter(Objects::nonNull)
        .sorted(Comparator.comparing(Mine::eventDate).thenComparing(Mine::name))
        .toList();
  }

  public List<Request> list(Actor actor, UUID eventId) {
    var event = data.events().findById(eventId).orElseThrow(Supplies::unavailable);
    boolean manager = access.manageEvent(actor, eventId, event.getOrganizationId());
    if (!manager && (!event.isPublished() || !access.participate(actor, eventId, event.getOrganizationId()))) {
      Access.denied();
    }
    var local = data.supplies().findByEventIdOrderByName(eventId);
    if (local.isEmpty()) {
      return List.of();
    }
    var allowed = staffing.seriesDates(actor, eventId).stream().map(d -> d.id()).collect(Collectors.toSet());
    var items =
        data.supplies().findByItemKeyIn(local.stream().map(SupplyEntity::getItemKey).toList()).stream()
            .filter(i -> allowed.contains(i.getEventId()) || i.getEventId().equals(eventId))
            .toList();
    var events =
        data.events().findAllById(items.stream().map(SupplyEntity::getEventId).distinct().toList()).stream()
            .collect(Collectors.toMap(EventEntity::getId, Function.identity()));
    var rows = data.commitments().findByRequestIdInAndCancelledFalse(items.stream().map(SupplyEntity::getId).toList());
    var byRequest = rows.stream().collect(Collectors.groupingBy(CommitmentEntity::getRequestId));
    var localIds = local.stream().map(SupplyEntity::getId).collect(Collectors.toSet());
    Map<UUID, String> names =
        manager
            ? data
                .users()
                .findAllById(
                    rows.stream()
                        .filter(c -> localIds.contains(c.getRequestId()))
                        .map(CommitmentEntity::getUserId)
                        .distinct()
                        .toList())
                .stream()
                .collect(Collectors.toMap(UserEntity::getId, UserEntity::getDisplayName))
            : Map.of();
    var byKey = items.stream().collect(Collectors.groupingBy(SupplyEntity::getItemKey));
    return local.stream()
        .map(item -> {
          var commitments = byRequest.getOrDefault(item.getId(), List.of());
          var contributors =
              manager
                  ? commitments.stream()
                      .map(c ->
                          new Contributor(
                              Access.reference(eventId, c.getUserId()),
                              names.get(c.getUserId()),
                              c.getQuantity(),
                              c.getResponseId() != null))
                      .toList()
                  : List.<Contributor>of();
          var mine = own(commitments, actor);
          var dates =
              byKey.get(item.getItemKey()).stream()
                  .filter(i ->
                      i.getId().equals(item.getId())
                          || (item.isDurable()
                              && i.isDurable()
                              && item.getName().equals(i.getName())
                              && item.getDescription().equals(i.getDescription())))
                  .filter(i -> {
                    var e = events.get(i.getEventId());
                    return e.isPublished()
                        && e.getEndsAt().isAfter(Instant.now())
                        && access.participate(actor, e.getId(), e.getOrganizationId());
                  })
                  .map(i -> {
                    var e = events.get(i.getEventId());
                    var entries = byRequest.getOrDefault(i.getId(), List.of());
                    var own = own(entries, actor);
                    return new DateOption(
                        i.getId(),
                        e.getEventDate().toString(),
                        i.getRevision(),
                        i.getQuantity() - total(entries),
                        own == null ? 0 : own.getQuantity(),
                        open(e));
                  })
                  .filter(d -> d.open() || d.mine() > 0)
                  .sorted(Comparator.comparing(DateOption::eventDate))
                  .toList();
          return new Request(
              item.getId(),
              item.getName(),
              item.getDescription(),
              item.isDurable(),
              item.getQuantity(),
              item.getRevision(),
              item.getQuantity() - total(commitments),
              mine == null ? 0 : mine.getQuantity(),
              mine != null && mine.getResponseId() != null,
              dates,
              contributors);
        })
        .toList();
  }

  private EventEntity managed(Actor actor, UUID id) {
    access.write(actor);
    var event = data.events().lockById(id).orElseThrow(Supplies::unavailable);
    access.requireEvent(actor, id, event.getOrganizationId());
    check(!event.isCancelled(), "Event cancelled.");
    check(event.getEndsAt().isAfter(Instant.now()), "The event has ended.");
    return event;
  }

  @Transactional
  public UUID save(Actor actor, SupplyInput input) {
    var event = managed(actor, input.eventId());
    check(
        !input.name().isBlank()
            && input.name().length() <= 120
            && input.description().length() <= 1000
            && input.quantity() > 0,
        "Enter an item name, a positive quantity and a description up to 1,000 characters.");
    String name = input.name().strip(), description = input.description().strip();
    if (input.id() == null) {
      return data.supplies()
          .persist(
              new SupplyEntity(event.getId(), UUID.randomUUID(), name, description, input.durable(), input.quantity()))
          .getId();
    }
    var item =
        data.supplies()
            .findById(input.id())
            .filter(i -> i.getEventId().equals(event.getId()))
            .orElseThrow(Supplies::unavailable);
    current(input.revision() != null && input.revision() == item.getRevision());
    var entries = data.commitments().findByRequestIdInAndCancelledFalse(List.of(item.getId()));
    check(input.quantity() >= total(entries), "Quantity cannot be below the committed amount.");
    check(
        entries.isEmpty()
            || (item.isDurable() == input.durable()
                && item.getName().equals(name)
                && item.getDescription().equals(description)),
        "Resolve commitments before changing the item.");
    item.revise(name, description, input.durable(), input.quantity());
    return item.getId();
  }

  @Transactional
  public boolean remove(Actor actor, UUID id, int revision) {
    var item = data.supplies().findById(id).orElseThrow(Supplies::unavailable);
    managed(actor, item.getEventId());
    item = data.supplies().lockById(id).orElseThrow(Supplies::unavailable);
    current(item.getRevision() == revision);
    check(!data.commitments().existsByRequestIdIn(List.of(id)), "This item still has commitments.");
    data.supplies().delete(item);
    return true;
  }

  @Transactional
  public boolean commit(Actor actor, List<SupplySelection> dates, int quantity) {
    access.write(actor);
    check(quantity >= 0 && !dates.isEmpty() && dates.size() <= 366, "Check quantity and dates.");
    var ids = dates.stream().map(SupplySelection::id).distinct().toList();
    check(ids.size() == dates.size(), "Select each date once.");
    var initial = data.supplies().findAllById(ids);
    if (initial.size() != ids.size()) {
      throw unavailable();
    }
    // Serialize with schedule and request edits. Every batch takes event locks in the same order.
    var events =
        initial.stream()
            .map(SupplyEntity::getEventId)
            .distinct()
            .sorted()
            .map(id -> data.events().lockById(id).orElseThrow(Supplies::unavailable))
            .collect(Collectors.toMap(EventEntity::getId, Function.identity()));
    data.users().lockActive(actor.id());
    var first = data.supplies().lockById(ids.getFirst()).orElseThrow(Supplies::unavailable);
    var rows =
        data.commitments().findByRequestIdInAndCancelledFalse(ids).stream()
            .collect(Collectors.groupingBy(CommitmentEntity::getRequestId));
    for (var selection : dates) {
      var item = data.supplies().lockById(selection.id()).orElseThrow(Supplies::unavailable);
      var event = events.get(item.getEventId());
      check(!event.isCancelled(), "Event cancelled.");
      boolean personalWithdrawal =
          quantity == 0
              && own(rows.getOrDefault(item.getId(), List.of()), actor) != null
              && (actor.organizationId() == null || actor.organizationId().equals(event.getOrganizationId()));
      if (!personalWithdrawal
          && (!event.isPublished() || !access.participate(actor, event.getId(), event.getOrganizationId()))) {
        Access.denied();
      }
      current(
          item.getRevision() == selection.revision() && event.getEventDate().toString().equals(selection.eventDate()));
      check(
          dates.size() == 1
              || (first.isDurable()
                  && item.isDurable()
                  && first.getItemKey().equals(item.getItemKey())
                  && first.getName().equals(item.getName())
                  && first.getDescription().equals(item.getDescription())),
          "Select matching durable items only.");
      var entries = rows.getOrDefault(item.getId(), List.of());
      var mine = own(entries, actor);
      int previous = mine == null ? 0 : mine.getQuantity();
      current(previous == selection.previous() || previous == quantity);
      if (previous == quantity) {
        continue;
      }
      check(
          event.getEndsAt().isAfter(Instant.now()) && (open(event) || quantity < previous),
          "Signup is closed for " + event.getEventDate() + ".");
      check(
          quantity <= item.getQuantity() - total(entries) + previous,
          "Not enough remaining on " + event.getEventDate() + ". Refresh and choose fewer items or dates.");
      if (quantity == 0) {
        data.commitments().delete(mine);
      } else if (mine == null) {
        data.commitments().persist(new CommitmentEntity(item.getId(), actor.id(), quantity));
      } else {
        mine.setQuantity(quantity);
      }
    }
    return true;
  }
}
