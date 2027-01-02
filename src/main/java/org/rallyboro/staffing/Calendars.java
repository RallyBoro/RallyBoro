package org.rallyboro.staffing;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.domain.RegistrationStatus;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.UserEntity;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.security.Accounts;
import org.rallyboro.security.SecurityConfig;
import org.rallyboro.security.TokenFormat;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class Calendars {
  private final Rsvps rsvps;
  private final PersistenceRepositories data;

  public Calendars(Rsvps rsvps, PersistenceRepositories data) {
    this.rsvps = rsvps;
    this.data = data;
  }

  public UUID subscription(Actor actor) {
    Access.requireSession(actor);
    return data.users().findById(actor.id()).orElseThrow().getCalendarId();
  }

  private UserEntity lock(Actor actor, UUID expected) {
    Access.requireSession(actor);
    var owner = data.users().lockActive(actor.id());
    if (actor.localVersion() != null && actor.localVersion() != owner.getAuthVersion()) {
      Access.denied();
    }
    if (!Objects.equals(expected, owner.getCalendarId())) {
      throw new DomainException(DomainErrorCode.CONFLICT, "The calendar link changed. Refresh and try again.");
    }
    return owner;
  }

  @Transactional
  public String subscribe(Actor actor, UUID replaceId) {
    var owner = lock(actor, replaceId);
    String token = Accounts.secret();
    owner.setCalendar(UUID.randomUUID(), SecurityConfig.digest(token));
    return token;
  }

  @Transactional
  public boolean revoke(Actor actor, UUID id) {
    lock(actor, id).setCalendar(null, null);
    return true;
  }

  public Optional<String> feed(String token) {
    if (!TokenFormat.isValid(token)) {
      return Optional.empty();
    }
    return data.users().findByCalendarHash(SecurityConfig.digest(token)).map(owner -> upcoming(owner.getId()));
  }

  public String download(Actor actor, UUID registrationId) {
    Access.requireSession(actor);
    return registrationId == null ? upcoming(actor.id()) : single(actor.id(), registrationId);
  }

  private String upcoming(UUID owner) {
    return RallyCalendar.render(
        data.registrations()
            .findByParticipantUserIdAndStatusAndResponseIdIsNullAndBookedEndAfterOrderByBookedStartAscIdAsc(
                owner, RegistrationStatus.CONFIRMED, Instant.now()),
        rsvps.upcoming(owner));
  }

  private String single(UUID owner, UUID id) {
    var booking =
        data.registrations()
            .findById(id)
            .filter(r ->
                owner.equals(r.getParticipant().getUserId())
                    && r.getStatus() == RegistrationStatus.CONFIRMED
                    && r.getResponseId() == null
                    && r.getBookedEnd().isAfter(Instant.now()))
            .orElseThrow(() -> new DomainException(DomainErrorCode.NOT_FOUND, "This shift is unavailable."));
    return RallyCalendar.render(List.of(booking));
  }
}
