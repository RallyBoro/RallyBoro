package org.rallyboro.push;

import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.time.Instant;
import java.util.UUID;
import org.rallyboro.persistence.PersistenceRepositories;
import org.rallyboro.persistence.PushDelivery;
import org.rallyboro.persistence.PushDeliveryRepository;
import org.rallyboro.persistence.PushDevice;
import org.rallyboro.persistence.PushDeviceRepository;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.security.BrowserSignIns;
import org.rallyboro.security.MinuteLimit;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@EnableScheduling
@ConditionalOnProperty("rallyboro.web-push.enabled")
public class PushDeliveryWorker {
  private record Claim(UUID device, UUID user, byte[] endpoint, int attempt) {}

  private enum Outcome {
    ACCEPTED,
    RETRY,
    EXPIRED,
    REJECTED,
    SKIPPED
  }

  private final PushDeviceRepository devices;
  private final PushDeliveryRepository deliveries;
  private final PersistenceRepositories data;
  private final Access access;
  private final WebPush push;
  private final TransactionTemplate transactions;
  private final MeterRegistry metrics;
  private final MinuteLimit limit = new MinuteLimit();

  public PushDeliveryWorker(
      PushDeviceRepository devices,
      PushDeliveryRepository deliveries,
      PersistenceRepositories data,
      Access access,
      WebPush push,
      TransactionTemplate transactions,
      MeterRegistry metrics) {
    this.devices = devices;
    this.deliveries = deliveries;
    this.data = data;
    this.access = access;
    this.push = push;
    this.transactions = transactions;
    this.metrics = metrics;
  }

  private boolean current(PushDevice device) {
    UUID user = device.getUserId();
    if (device.getBrowserHash() == null) {
      return data.guests()
          .findById(user)
          .filter(g -> !g.isExpired() && g.getTokenHash().equals(device.getGuestHash()))
          .isPresent();
    }
    return data.browserSignIns()
        .findById(device.getBrowserHash())
        .filter(
            b -> b.getUserId().equals(user) && b.getRenewedAt().plus(BrowserSignIns.LIFETIME).isAfter(Instant.now()))
        .filter(b -> data.users().findById(user).filter(u -> u.getAuthVersion() == b.getAuthVersion()).isPresent())
        .isPresent();
  }

  private Claim claim(UUID id) {
    var row = deliveries.lockById(id).filter(PushDelivery::due).orElse(null);
    if (row == null) {
      return null;
    }
    var device = devices.findById(row.getDeviceId()).orElseThrow();
    var actor = new Actor(device.getUserId(), null, false, true);
    if (!current(device)) {
      devices.delete(device);
      count(Outcome.EXPIRED);
      return null;
    }
    if (row.expired()
        || data.events()
            .findById(row.getEventId())
            .filter(e -> access.participate(actor, e.getId(), e.getOrganizationId()))
            .isEmpty()
        || !limit.allow(device.getId().toString(), 6)) {
      deliveries.delete(row);
      count(Outcome.SKIPPED);
      return null;
    }
    return new Claim(device.getId(), device.getUserId(), device.getSealedEndpoint(), row.claim());
  }

  private void count(Outcome outcome) {
    metrics.counter("rallyboro.push.delivery", "outcome", outcome.name()).increment();
  }

  private Outcome send(Claim claim) {
    try {
      int code = push.send(claim.user(), claim.endpoint());
      if (code == 404 || code == 410) {
        return Outcome.EXPIRED;
      }
      if (code >= 200 && code < 300) {
        return Outcome.ACCEPTED;
      }
      if (code == 429 || code == 408 || code >= 500) {
        return Outcome.RETRY;
      }
      return Outcome.REJECTED;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return Outcome.RETRY;
    } catch (IOException e) {
      return Outcome.RETRY;
    } catch (Exception e) {
      return Outcome.REJECTED;
    }
  }

  @Scheduled(fixedDelay = 15000)
  public void deliver() {
    for (var pending : deliveries.findTop40ByDueAtLessThanEqualOrderByDueAt(Instant.now())) {
      if (Thread.currentThread().isInterrupted()) {
        return;
      }
      UUID id = pending.getId();
      var claim = transactions.execute(status -> claim(id));
      if (claim == null) {
        continue;
      }
      // The database lease prevents concurrent sends without keeping locks during network I/O.
      Outcome outcome = send(claim);
      count(outcome);
      transactions.executeWithoutResult(status ->
          deliveries
              .lockById(id)
              .filter(d -> d.getAttempts() == claim.attempt())
              .ifPresent(d -> {
                if (outcome == Outcome.EXPIRED) {
                  devices.deleteById(claim.device());
                } else if (outcome != Outcome.RETRY || d.expired()) {
                  deliveries.delete(d);
                }
              }));
    }
  }
}
