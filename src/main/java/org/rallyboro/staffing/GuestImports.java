package org.rallyboro.staffing;

import static org.rallyboro.staffing.DomainException.require;

import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.persistence.EventAttendeeEntity;
import org.rallyboro.persistence.EventAttendeeId;
import org.rallyboro.persistence.GuestAccessEntity;
import org.rallyboro.persistence.GuestConversion;
import org.rallyboro.persistence.GuestConversionRepository;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.PushDeviceRepository;
import org.rallyboro.persistence.ShiftRequestRepository;
import org.rallyboro.security.Access;
import org.rallyboro.security.MinuteLimit;
import org.rallyboro.security.SecurityConfig;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;

@Controller
public class GuestImports {
  public record Preview(
      String version,
      String guestName,
      String accountName,
      List<String> dates,
      boolean futureDates,
      List<String> commitments,
      List<String> conflicts) {}

  private static final Duration RECENT_LOGIN = Duration.ofMinutes(10);
  private final MinuteLimit attempts = new MinuteLimit();
  private final Access access;
  private final Guests guests;
  private final PersistenceRepositories data;
  private final ShiftRequestRepository requests;
  private final PushDeviceRepository devices;
  private final GuestConversionRepository conversions;

  public GuestImports(
      Access access,
      Guests guests,
      PersistenceRepositories data,
      ShiftRequestRepository requests,
      PushDeviceRepository devices,
      GuestConversionRepository conversions) {
    this.access = access;
    this.guests = guests;
    this.data = data;
    this.requests = requests;
    this.devices = devices;
    this.conversions = conversions;
  }

  private UUID account(Principal principal, String browserHash) {
    var actor = access.actor(principal);
    Access.requireSession(actor);
    require(
        attempts.allow(actor.id().toString(), 30),
        DomainErrorCode.LIMIT_EXCEEDED,
        "Please wait before trying another link.");
    require(
        data.browserSignIns()
            .findById(browserHash)
            .filter(
                b -> b.getUserId().equals(actor.id()) && b.getSignedInAt().plus(RECENT_LOGIN).isAfter(Instant.now()))
            .isPresent(),
        DomainErrorCode.UNAUTHENTICATED,
        "Sign out and sign back in to review guest commitments. You have ten minutes after signing in.");
    return actor.id();
  }

  @QueryMapping
  @Transactional(readOnly = true)
  public Preview guestImportPreview(
      Principal principal, @ContextValue("browserHash") String browserHash, @Argument String returnKey) {
    var accountId = account(principal, browserHash);
    return new GuestImportPlan(data, requests, guests.entry(returnKey), accountId).preview();
  }

  // Serialize series additions and event edits before locking either participant.
  private GuestAccessEntity lock(String key, UUID accountId) {
    var guest = guests.entry(key);
    var event = data.events().findById(guest.getEventId()).orElseThrow(Guests::unavailable);
    data.organizations().lockById(event.getOrganizationId()).orElseThrow(Guests::unavailable);
    data.events().findBySeriesIdOrderByEventDate(event.getSeriesId()).stream()
        .map(date -> date.getId())
        .sorted()
        .forEach(id -> data.events().lockById(id).orElseThrow(Guests::unavailable));
    var current = data.guests().lockById(guest.getUserId()).orElseThrow(Guests::unavailable);
    if (current.isExpired() || !current.getTokenHash().equals(SecurityConfig.digest(key))) {
      throw Guests.unavailable();
    }
    var users = List.of(current.getUserId(), accountId).stream().sorted().toList();
    for (var id : users) {
      data.users().lockById(id).orElseThrow();
    }
    users.stream()
        .map(id -> data.participants().findByUserId(id).orElseThrow().getId())
        .sorted(Comparator.naturalOrder())
        .forEach(id -> data.participants().lockById(id).orElseThrow());
    return current;
  }

  @MutationMapping
  @Transactional
  public boolean importGuestCommitments(
      Principal principal,
      @ContextValue("browserHash") String browserHash,
      @Argument String returnKey,
      @Argument String version,
      @Argument boolean confirmed) {
    var accountId = account(principal, browserHash);
    require(confirmed, DomainErrorCode.INVALID_INPUT, "Confirm the permanent import first.");
    var guest = lock(returnKey, accountId);
    var plan = new GuestImportPlan(data, requests, guest, accountId);
    var preview = plan.preview();
    require(
        preview.version().equals(version) && preview.conflicts().isEmpty(),
        DomainErrorCode.CONFLICT,
        "Review the current commitments and resolve any conflicts before importing.");
    plan.transfer(data);
    for (var grant : plan.grants()) {
      var target = new EventAttendeeId(grant.getId().getEventId(), accountId);
      if (grant.isSeriesSource()) {
        data.attendees()
            .findById(target)
            .orElseGet(() -> data.attendees().persist(new EventAttendeeEntity(target)))
            .enableSeries();
      } else if (!data.attendees().existsById(target)) {
        data.attendees().persist(new EventAttendeeEntity(target));
      }
      data.attendees().delete(grant);
    }
    var guestId = guest.getUserId();
    devices.deleteByUserId(guestId);
    data.participants().findByUserId(guestId).orElseThrow().getEventConsent().clear();
    var user = data.users().findById(guestId).orElseThrow();
    user.setContact(null, null);
    user.setCancellationRecipient(null);
    guest.retire();
    conversions.persist(new GuestConversion(guestId, accountId, preview.guestName()));
    return true;
  }
}
