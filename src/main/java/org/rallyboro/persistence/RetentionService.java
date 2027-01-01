package org.rallyboro.persistence;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Duration;
import java.time.Instant;
import java.util.function.Consumer;
import org.rallyboro.domain.AccessAuditAction;
import org.rallyboro.domain.QueueStatus;
import org.rallyboro.domain.RegistrationStatus;
import org.rallyboro.domain.Retention;
import org.rallyboro.security.BrowserSignIns;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Each batch commits independently. Only aggregate counts leave this service. */
@Service
@EnableScheduling
public class RetentionService {
  private static final int BATCH_SIZE = 100;
  private final EntityManager entities;
  private final TransactionTemplate transactions;
  private final PersistenceRepositories data;
  private final PushDeviceRepository devices;
  private final ShiftRequestRepository requests;
  private final MeterRegistry metrics;

  public RetentionService(
      EntityManager entities,
      TransactionTemplate transactions,
      PersistenceRepositories data,
      PushDeviceRepository devices,
      ShiftRequestRepository requests,
      MeterRegistry metrics) {
    this.entities = entities;
    this.transactions = transactions;
    this.data = data;
    this.devices = devices;
    this.requests = requests;
    this.metrics = metrics;
  }

  @Scheduled(cron = "0 15 3 * * *", zone = "UTC")
  public void cleanup() {
    var now = Instant.now();
    cleanupAnswers(now);
    cleanupContacts(now.minus(Retention.CONTACTS));
    cleanupGuests(now);
    cleanupAccess(now);
    cleanupDelivery(now);
    delete(
        AccessAuditEntity.class,
        (audit, query, builder) ->
            builder.and(
                builder.lessThanOrEqualTo(audit.get(AccessAuditEntity_.createdAt), now.minus(Retention.AUDIT)),
                builder.not(
                    audit
                        .get(AccessAuditEntity_.action)
                        .in(
                            AccessAuditAction.ORGANIZATION_CREATED,
                            AccessAuditAction.EVENT_PUBLISHED,
                            AccessAuditAction.EVENT_UNPUBLISHED))));
    delete(
        MutationReceiptEntity.class,
        (receipt, query, builder) -> {
          var ended = query.subquery(Integer.class);
          var event = ended.from(EventEntity.class);
          ended
              .select(builder.literal(1))
              .where(
                  builder.equal(event.get(EventEntity_.id), receipt.get(MutationReceiptEntity_.staffingEventId)),
                  builder.lessThanOrEqualTo(event.get(EventEntity_.endsAt), now.minus(Retention.STAFFING_RECEIPTS)));
          return builder.exists(ended);
        });
  }

  private void cleanupAnswers(Instant now) {
    var cutoff = now.minus(Retention.ANSWERS);
    drain(
        RegistrationEntity.class,
        (booking, query, builder) ->
            builder.and(
                builder.notEqual(booking.get(RegistrationEntity_.answers), "[]"),
                builder.or(
                    builder.equal(booking.get(RegistrationEntity_.status), RegistrationStatus.CANCELLED),
                    builder.lessThanOrEqualTo(
                        booking
                            .get(RegistrationEntity_.shift)
                            .get(ShiftEntity_.job)
                            .get(JobEntity_.event)
                            .get(EventEntity_.endsAt),
                        cutoff))),
        RegistrationEntity::clearAnswers);
    drain(
        ShiftRequest.class,
        (request, query, builder) -> {
          var status = request.get(ShiftRequest_.status);
          var ended =
              builder.lessThanOrEqualTo(
                  request.get(ShiftRequest_.shift).get(ShiftEntity_.job).get(JobEntity_.event).get(EventEntity_.endsAt),
                  cutoff);
          var declined =
              builder.and(
                  builder.equal(status, QueueStatus.DECLINED),
                  builder.lessThanOrEqualTo(request.get(ShiftRequest_.resolvedAt), now.minus(Retention.DECLINED)));
          var stale = builder.and(status.in(QueueStatus.PENDING, QueueStatus.WAITLISTED), ended);
          return builder.or(
              builder.and(
                  builder.notEqual(request.get(ShiftRequest_.answers), "[]"),
                  builder.or(
                      status.in(QueueStatus.CONFIRMED, QueueStatus.WITHDRAWN, QueueStatus.CANCELLED), declined, stale)),
              builder.and(ended, builder.isNotNull(request.get(ShiftRequest_.recipient))));
        },
        request -> {
          request.clearAnswers();
          if (request.getStatus().active() || !request.getShift().getJob().getEvent().getEndsAt().isAfter(cutoff)) {
            request.setRecipient(null);
          }
        });
  }

  private void cleanupContacts(Instant cutoff) {
    drain(
        ParticipantEntity.class,
        (participant, query, builder) -> {
          var expired = query.subquery(Integer.class);
          var owner = expired.correlate(participant);
          var consent = owner.join(ParticipantEntity_.eventConsent);
          var event = expired.from(EventEntity.class);
          expired
              .select(builder.literal(1))
              .where(
                  builder.equal(event.get(EventEntity_.id), consent.key()),
                  builder.lessThanOrEqualTo(event.get(EventEntity_.endsAt), cutoff));
          return builder.exists(expired);
        },
        participant -> {
          var permissions = participant.getEventConsent();
          for (var event : data.events().findAllById(permissions.keySet())) {
            if (!event.getEndsAt().isAfter(cutoff)) {
              permissions.remove(event.getId());
            }
          }
        });
  }

  private void cleanupAccess(Instant now) {
    delete(
        BrowserSignInEntity.class,
        (session, query, builder) ->
            builder.lessThanOrEqualTo(session.get(BrowserSignInEntity_.renewedAt), now.minus(BrowserSignIns.LIFETIME)));
    var cutoff = now.minus(Retention.TOKENS);
    delete(
        AgentTokenEntity.class,
        (token, query, builder) ->
            builder.or(
                builder.lessThanOrEqualTo(token.get(AgentTokenEntity_.revokedAt), cutoff),
                builder.lessThanOrEqualTo(token.get(AgentTokenEntity_.expiresAt), cutoff)));
    drain(
        InvitationEntity.class,
        (invite, query, builder) ->
            builder.and(
                builder.isNotNull(invite.get(InvitationEntity_.tokenHash)),
                builder.or(
                    builder.isTrue(invite.get(InvitationEntity_.revoked)),
                    builder.lessThanOrEqualTo(invite.get(InvitationEntity_.expiresAt), now))),
        invite -> invite.setTokenHash(null));
    drain(
        EventInvitationEntity.class,
        (invite, query, builder) ->
            builder.and(
                builder.isNotNull(invite.get(EventInvitationEntity_.tokenHash)),
                builder.or(
                    builder.isTrue(invite.get(EventInvitationEntity_.revoked)),
                    builder.lessThanOrEqualTo(invite.get(EventInvitationEntity_.expiresAt), now))),
        invite -> invite.setTokenHash(null));
    drain(
        GuestAccessEntity.class,
        (guest, query, builder) -> builder.lessThanOrEqualTo(guest.get(GuestAccessEntity_.claimExpires), now),
        GuestAccessEntity::revokeClaim);
  }

  private void cleanupDelivery(Instant now) {
    // Keep deduplication while a series is active, and the rolling recipient window after it ends.
    delete(
        MemberInvitationMail.class,
        (mail, query, builder) -> {
          var upcoming = query.subquery(Integer.class);
          var event = upcoming.from(EventEntity.class);
          upcoming
              .select(builder.literal(1))
              .where(
                  builder.equal(event.get(EventEntity_.seriesId), mail.get(MemberInvitationMail_.seriesId)),
                  builder.greaterThan(event.get(EventEntity_.startsAt), now));
          return builder.and(
              builder.lessThanOrEqualTo(mail.get(MemberInvitationMail_.reservedAt), now.minus(Duration.ofDays(1))),
              builder.or(builder.isTrue(mail.get(MailAttempt_.failed)), builder.not(builder.exists(upcoming))));
        });
    delete(
        CancellationNotice.class,
        (notice, query, builder) ->
            builder.lessThanOrEqualTo(notice.get(CancellationNotice_.createdAt), now.minus(Retention.NOTICES)));
    delete(
        PromotionEmail.class,
        (mail, query, builder) ->
            builder.and(
                builder.isNull(mail.get(MailAttempt_.dueAt)),
                builder.or(
                    builder.isFalse(mail.get(MailAttempt_.failed)),
                    builder.lessThanOrEqualTo(
                        mail.get(PromotionEmail_.finishedAt), now.minus(Retention.FAILED_MAIL)))));
    delete(
        PushDelivery.class,
        (delivery, query, builder) -> builder.lessThanOrEqualTo(delivery.get(PushDelivery_.expiresAt), now));
    delete(
        PushDevice.class,
        (device, query, builder) -> {
          var valid = query.subquery(Integer.class);
          var guest = valid.from(GuestAccessEntity.class);
          valid
              .select(builder.literal(1))
              .where(
                  builder.equal(guest.get(GuestAccessEntity_.userId), device.get(PushDevice_.userId)),
                  builder.equal(guest.get(GuestAccessEntity_.tokenHash), device.get(PushDevice_.guestHash)),
                  builder.or(
                      builder.isNull(guest.get(GuestAccessEntity_.expiresAt)),
                      builder.greaterThan(guest.get(GuestAccessEntity_.expiresAt), now)));
          return builder.and(builder.isNotNull(device.get(PushDevice_.guestHash)), builder.not(builder.exists(valid)));
        });
  }

  private void cleanupGuests(Instant now) {
    var due = GuestAccessRepository.due(now);
    while (true) {
      var candidates = data.guests().findBy(due, query -> query.limit(BATCH_SIZE).all());
      for (var guest : candidates) {
        boolean changed = transactions.execute(status -> anonymize(guest, due));
        if (changed) {
          count("guest", 1);
        }
      }
      if (candidates.size() < BATCH_SIZE) {
        return;
      }
    }
  }

  // Match the ordering used by guest import, including a fresh check after waiting for locks.
  private boolean anonymize(GuestAccessEntity candidate, Specification<GuestAccessEntity> due) {
    var source = data.events().findById(candidate.getEventId()).orElseThrow();
    data.organizations().lockById(source.getOrganizationId()).orElseThrow();
    data.events().findBySeriesIdOrderByEventDate(source.getSeriesId()).stream()
        .map(EventEntity::getId)
        .sorted()
        .forEach(id -> data.events().lockById(id).orElseThrow());
    var id = candidate.getUserId();
    var guest = data.guests().lockById(id).orElseThrow();
    if (!data.guests()
        .exists(due.and((row, query, builder) -> builder.equal(row.get(GuestAccessEntity_.userId), id)))) {
      return false;
    }
    var user = data.users().lockById(id).orElseThrow();
    var participant = data.participants().findByUserId(id).orElseThrow();
    data.participants().lockById(participant.getId()).orElseThrow().getEventConsent().clear();
    user.setContact(null, null);
    user.setCancellationRecipient(null);
    user.setDisplayName("Former guest");
    user.setCalendar(null, null);
    devices.deleteByUserId(id);
    data.attendees().deleteAll(data.attendees().findByIdUserId(id));
    for (var request : requests.findByUserId(id)) {
      request.clearAnswers();
      request.setRecipient(null);
    }
    guest.anonymize();
    return true;
  }

  private <T> void delete(Class<T> type, Specification<T> due) {
    drain(type, due, entities::remove);
  }

  private <T> void drain(Class<T> type, Specification<T> due, Consumer<T> action) {
    int size;
    do {
      size =
          transactions.execute(status -> {
            var builder = entities.getCriteriaBuilder();
            var query = builder.createQuery(type);
            var row = query.from(type);
            query.select(row).where(due.toPredicate(row, query, builder));
            var batch =
                entities
                    .createQuery(query)
                    .setMaxResults(BATCH_SIZE)
                    .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                    .getResultList();
            batch.forEach(action);
            return batch.size();
          });
      count(type.getSimpleName(), size);
    } while (size == BATCH_SIZE);
  }

  private void count(String category, int amount) {
    metrics.counter("rallyboro.retention.processed", "category", category).increment(amount);
  }
}
