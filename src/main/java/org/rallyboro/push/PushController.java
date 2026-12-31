package org.rallyboro.push;

import static org.rallyboro.staffing.DomainException.require;

import java.security.Principal;
import java.util.Optional;
import java.util.UUID;
import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.PushDevice;
import org.rallyboro.persistence.PushDeviceRepository;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.security.MinuteLimit;
import org.rallyboro.security.SecurityConfig;
import org.rallyboro.staffing.DomainException;
import org.rallyboro.staffing.Guests;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;

@Controller
public class PushController {
  public record Settings(String publicKey, boolean subscribed, int devices) {}

  private static final int MAX_DEVICES = 10;
  private final MinuteLimit changes = new MinuteLimit();
  private final Access access;
  private final Guests guests;
  private final PersistenceRepositories data;
  private final PushDeviceRepository devices;
  private final Optional<WebPush> push;

  public PushController(
      Access access,
      Guests guests,
      PersistenceRepositories data,
      PushDeviceRepository devices,
      Optional<WebPush> push) {
    this.access = access;
    this.guests = guests;
    this.data = data;
    this.devices = devices;
    this.push = push;
  }

  private UUID owner(Principal principal, String returnKey) {
    if (principal instanceof Authentication auth && auth.getPrincipal() instanceof Actor actor && actor.agent()) {
      Access.denied();
    }
    if (returnKey != null) {
      return guests.supplyActor(returnKey).id();
    }
    var actor = access.actor(principal);
    Access.requireSession(actor);
    return actor.id();
  }

  @QueryMapping
  @Transactional(readOnly = true)
  public Settings pushSettings(
      Principal principal,
      @Argument String returnKey,
      @Argument String endpoint,
      @ContextValue("browserHash") String browserHash) {
    if (push.isEmpty()) {
      return new Settings(null, false, 0);
    }
    var user = owner(principal, returnKey);
    boolean current =
        endpoint != null
            && devices
                .findByEndpointHash(SecurityConfig.digest(endpoint))
                .filter(d ->
                    d.getUserId().equals(user)
                        && (returnKey == null
                            ? browserHash.equals(d.getBrowserHash())
                            : SecurityConfig.digest(returnKey).equals(d.getGuestHash())))
                .isPresent();
    return new Settings(push.get().publicKey(), current, (int) devices.countByUserId(user));
  }

  @MutationMapping
  @Transactional
  public boolean subscribePush(
      Principal principal,
      @Argument String returnKey,
      @Argument String endpoint,
      @ContextValue("browserHash") String browserHash) {
    require(push.isPresent(), DomainErrorCode.FEATURE_DISABLED, "Web Push is disabled.");
    var user = owner(principal, returnKey);
    require(
        changes.allow(user.toString(), 12),
        DomainErrorCode.LIMIT_EXCEEDED,
        "Please wait before adding another device.");
    if (returnKey == null
        && !data.browserSignIns().findById(browserHash).filter(b -> b.getUserId().equals(user)).isPresent()) {
      Access.denied();
    }
    if (returnKey != null) {
      var guest = data.guests().lockById(user).orElseThrow();
      if (guest.isExpired() || !guest.getTokenHash().equals(SecurityConfig.digest(returnKey))) {
        Access.denied();
      }
    }
    data.users().lockById(user).orElseThrow();
    byte[] sealed;
    try {
      sealed = push.get().seal(user, endpoint);
    } catch (IllegalArgumentException invalid) {
      throw new DomainException(DomainErrorCode.INVALID_INPUT, "This push service is not supported.");
    }
    String hash = SecurityConfig.digest(endpoint);
    var existing = devices.findByEndpointHash(hash);
    if (existing.isPresent()) {
      require(
          existing.get().getUserId().equals(user),
          DomainErrorCode.CONFLICT,
          "Remove the previous subscription on this device first.");
      devices.delete(existing.get());
      devices.flush();
    }
    if (returnKey == null) {
      devices.deleteByBrowserHash(browserHash);
      devices.flush();
    }
    require(
        devices.countByUserId(user) < MAX_DEVICES, DomainErrorCode.LIMIT_EXCEEDED, "Remove an existing device first.");
    devices.persist(
        new PushDevice(
            user,
            returnKey == null ? browserHash : null,
            returnKey == null ? null : SecurityConfig.digest(returnKey),
            hash,
            sealed));
    return true;
  }

  @MutationMapping
  @Transactional
  public boolean unsubscribePush(
      Principal principal, @Argument String returnKey, @Argument String endpoint, @Argument boolean all) {
    var user = owner(principal, returnKey);
    data.users().lockById(user).orElseThrow();
    if (all) {
      devices.deleteByUserId(user);
    } else if (endpoint != null) {
      devices
          .findByEndpointHash(SecurityConfig.digest(endpoint))
          .filter(d -> d.getUserId().equals(user))
          .ifPresent(devices::delete);
    }
    return true;
  }
}
