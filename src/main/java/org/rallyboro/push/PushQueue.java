package org.rallyboro.push;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.rallyboro.persistence.PushDelivery;
import org.rallyboro.persistence.PushDeliveryRepository;
import org.rallyboro.persistence.PushDeviceRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class PushQueue {
  private final boolean enabled;
  private final PushDeviceRepository devices;
  private final PushDeliveryRepository deliveries;

  public PushQueue(
      @Value("${rallyboro.web-push.enabled}") boolean enabled,
      PushDeviceRepository devices,
      PushDeliveryRepository deliveries) {
    this.enabled = enabled;
    this.devices = devices;
    this.deliveries = deliveries;
  }

  // A single action can release several shifts and supplies or both approve and assign.
  // Coalesce by recipient in the transaction, before any delivery becomes visible.
  private final class Batch implements TransactionSynchronization {
    private final UUID operation;
    private final Map<UUID, UUID> events = new HashMap<>();

    private Batch(UUID operation) {
      this.operation = operation;
    }

    @Override
    public void beforeCommit(boolean readOnly) {
      for (var device : devices.findByUserIdIn(events.keySet())) {
        deliveries.persist(new PushDelivery(operation, device.getId(), events.get(device.getUserId())));
      }
    }
  }

  private Batch batch(UUID operation) {
    for (var listener : TransactionSynchronizationManager.getSynchronizations()) {
      if (listener instanceof Batch current) {
        return current;
      }
    }
    var batch = new Batch(operation);
    TransactionSynchronizationManager.registerSynchronization(batch);
    return batch;
  }

  public void notifyUser(UUID event, UUID user) {
    if (enabled) {
      batch(UUID.randomUUID()).events.put(user, event);
    }
  }

  public void notifyGroup(UUID operation, UUID event, Set<UUID> users) {
    if (enabled && !users.isEmpty()) {
      var batch = batch(operation);
      users.forEach(user -> batch.events.put(user, event));
    }
  }

  public void enqueue(UUID operation, Map<UUID, UUID> events) {
    if (enabled && !events.isEmpty()) {
      batch(operation).events.putAll(events);
    }
  }
}
