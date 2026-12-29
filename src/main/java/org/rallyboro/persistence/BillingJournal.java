package org.rallyboro.persistence;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Append only, inside the transaction changing the organization balance. */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class BillingJournal {
  private final EntityManager entities;

  public BillingJournal(EntityManager entities) {
    this.entities = entities;
  }

  public void append(CreditLedgerEntity entry) {
    entities.persist(entry);
  }

  public void append(PassLedgerEntity entry) {
    entities.persist(entry);
  }
}
