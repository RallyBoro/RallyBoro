package org.rallyboro.staffing;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.rallyboro.domain.EventVisibility;
import org.rallyboro.domain.RegistrationStatus;
import org.rallyboro.persistence.CommitmentEntity;
import org.rallyboro.persistence.EventAttendeeEntity;
import org.rallyboro.persistence.EventEntity;
import org.rallyboro.persistence.GuestAccessEntity;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.RegistrationEntity;
import org.rallyboro.persistence.RsvpEntity;
import org.rallyboro.persistence.ShiftRequest;
import org.rallyboro.persistence.ShiftRequestRepository;
import org.rallyboro.persistence.UserEntity;
import org.rallyboro.security.SecurityConfig;

/** The same review runs again under locks before any ownership changes. */
final class GuestImportPlan {
  private final UserEntity account;
  private final List<EventAttendeeEntity> grants;
  private final List<RegistrationEntity> bookings;
  private final List<ShiftRequest> requests;
  private final List<CommitmentEntity> supplies;
  private final List<RsvpEntity> attendance;
  private final Map<UUID, RsvpEntity> existingResponses = new HashMap<>();
  private final Map<UUID, CommitmentEntity> combined = new HashMap<>();
  private final Set<UUID> historicalDuplicates = new HashSet<>();
  private final List<String> items = new ArrayList<>();
  private final Set<String> conflicts = new TreeSet<>();
  private final Set<String> revisions = new TreeSet<>();
  private final GuestImports.Preview preview;

  GuestImportPlan(PersistenceRepositories data, ShiftRequestRepository queue, GuestAccessEntity guest, UUID accountId) {
    var guestId = guest.getUserId();
    account = data.users().findById(accountId).orElseThrow();
    var name = data.users().findById(guestId).orElseThrow().getDisplayName();
    grants = data.attendees().findByIdUserId(guestId);
    bookings = data.registrations().findByParticipantUserId(guestId);
    requests = queue.findByUserId(guestId);
    supplies = data.commitments().findByUserId(guestId);
    var dates = new ArrayList<String>();
    for (var grant : grants) {
      if (grant.getEvent().getVisibility() != EventVisibility.HIDDEN) {
        dates.add(label(grant.getEvent()));
      }
      revisions.add(grant.getId().getEventId() + ":" + grant.isSeriesSource());
    }
    reviewShifts(data.registrations().findByParticipantUserId(accountId), queue.findByUserId(accountId));
    reviewSupplies(data);
    attendance = data.rsvps().findByUserId(guestId);
    for (var row : attendance) {
      revisions.add(row.getVersion().toString());
      var other = data.rsvps().findByEventIdAndUserId(row.getEventId(), accountId).orElse(null);
      String description =
          label(row.getEvent()) + " · RSVP " + row.getAnswer() + " · Additional guests " + row.getGuests();
      if (other != null) {
        revisions.add(other.getVersion().toString());
        existingResponses.put(row.getEventId(), other);
        if (other.getAnswer() != row.getAnswer() || other.getGuests() != row.getGuests()) {
          conflicts.add("Review different account and guest RSVPs before combining · " + label(row.getEvent()));
        }
        description += " (counted once)";
      }
      items.add(
          description + (row.isAwaiting() || other != null && other.isAwaiting() ? " · Awaiting reconfirmation" : ""));
    }
    dates.sort(null);
    items.sort(null);
    revisions.addAll(items);
    revisions.addAll(dates);
    revisions.addAll(conflicts);
    revisions.add(guestId + ":" + guest.getTokenHash() + ":" + name);
    revisions.add(accountId + ":" + account.getDisplayName() + ":" + account.getContactRevision());
    var version = SecurityConfig.digest(revisions.toString());
    preview =
        new GuestImports.Preview(
            version,
            name,
            account.getDisplayName(),
            dates,
            grants.stream().anyMatch(EventAttendeeEntity::isSeriesSource),
            items,
            List.copyOf(conflicts));
  }

  private static String label(EventEntity event) {
    return event.getEventDate() + " · " + event.getTitle();
  }

  private void reviewShifts(List<RegistrationEntity> existing, List<ShiftRequest> accountRequests) {
    var now = Instant.now();
    var occupied = new HashSet<UUID>();
    for (var request : accountRequests) {
      if (request.getStatus().active()) {
        occupied.add(request.getShift().getId());
      }
    }
    for (var other : existing) {
      if (held(other) && other.getBookedEnd().isAfter(now)) {
        occupied.add(other.getShiftId());
      }
    }
    for (var booking : bookings) {
      var description =
          booking.getBookedJob()
              + " · "
              + ScheduleChanges.range(booking.getBookedStart(), booking.getBookedEnd(), booking.getBookedZone());
      items.add(description + " · " + booking.participationStatus());
      revisions.add(booking.getId() + ":" + booking.getResponseId() + ":" + booking.getUpdatedAt());
      if (!held(booking)) {
        continue;
      }
      boolean active = booking.getBookedEnd().isAfter(now);
      if (active && occupied.contains(booking.getShiftId())) {
        conflicts.add("Already booked or requested on your account · " + description);
      }
      for (var other : existing) {
        if (!held(other)) {
          continue;
        }
        if (booking.getShiftId().equals(other.getShiftId())) {
          if (!active && !other.getBookedEnd().isAfter(now)) {
            historicalDuplicates.add(booking.getId());
          } else {
            conflicts.add("Already booked or requested on your account · " + description);
          }
        } else if (active
            && other.getBookedEnd().isAfter(now)
            && booking.getResponseId() == null
            && other.getResponseId() == null
            && booking.getBookedStart().isBefore(other.getBookedEnd())
            && other.getBookedStart().isBefore(booking.getBookedEnd())) {
          conflicts.add(
              description
                  + " overlaps "
                  + other.getBookedJob()
                  + " · "
                  + ScheduleChanges.range(other.getBookedStart(), other.getBookedEnd(), other.getBookedZone()));
        }
      }
    }
    for (var request : requests) {
      revisions.add(request.getId() + ":" + request.getStatus() + ":" + (request.getRecipient() != null));
      if (!request.getStatus().active()) {
        continue;
      }
      var shift = request.getShift();
      var description =
          shift.getJob().getName()
              + " · "
              + ScheduleChanges.range(shift.getStartsAt(), shift.getEndsAt(), shift.getJob().getEvent().getTimezone());
      items.add(description + " · " + request.getStatus());
      if (occupied.contains(shift.getId())) {
        conflicts.add("Already booked or requested on your account · " + description);
      }
    }
  }

  private static boolean held(RegistrationEntity booking) {
    return booking.getStatus() == RegistrationStatus.CONFIRMED;
  }

  private void reviewSupplies(PersistenceRepositories data) {
    for (var other : data.commitments().findByUserId(account.getId())) {
      combined.put(other.getRequestId(), other);
    }
    for (var supply : supplies) {
      var request = data.supplies().findById(supply.getRequestId()).orElseThrow();
      var event = data.events().findById(request.getEventId()).orElseThrow();
      var other = combined.get(request.getId());
      revisions.add(supply.getId() + ":" + supply.getResponseId());
      if (other != null) {
        revisions.add(other.getId() + ":" + other.getResponseId());
      }
      boolean pending = supply.getResponseId() != null || (other != null && other.getResponseId() != null);
      items.add(
          label(event)
              + " · "
              + request.getName()
              + " × "
              + supply.getQuantity()
              + (other == null ? "" : " (combined total " + (supply.getQuantity() + other.getQuantity()) + ")")
              + (supply.isCancelled() ? " · Cancelled" : pending ? " · Awaiting reconfirmation" : ""));
    }
  }

  GuestImports.Preview preview() {
    return preview;
  }

  List<EventAttendeeEntity> grants() {
    return grants;
  }

  void transfer(PersistenceRepositories data) {
    for (var row : attendance) {
      var other = existingResponses.get(row.getEventId());
      if (other == null) {
        row.transfer(account.getId());
      } else {
        if (row.isAwaiting()) {
          other.reconfirm();
        }
        data.rsvps().delete(row);
      }
    }
    var participant = data.participants().findByUserId(account.getId()).orElseThrow();
    for (var booking : bookings) {
      booking.transfer(participant.getId(), historicalDuplicates.contains(booking.getId()));
    }
    for (var request : requests) {
      request.transfer(account);
    }
    for (var supply : supplies) {
      var other = combined.get(supply.getRequestId());
      if (other == null) {
        supply.transfer(account.getId());
      } else {
        other.setQuantity(other.getQuantity() + supply.getQuantity());
        if (supply.getResponseId() != null && other.getResponseId() == null) {
          other.requestResponse();
        }
        data.commitments().delete(supply);
      }
    }
  }
}
