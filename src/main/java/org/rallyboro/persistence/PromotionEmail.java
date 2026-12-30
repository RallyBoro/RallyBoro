package org.rallyboro.persistence;

import jakarta.persistence.Entity;
import java.util.UUID;

@Entity
public class PromotionEmail extends MailAttempt {
  protected PromotionEmail() {}

  public PromotionEmail(UUID request) {
    super(request, true);
  }
}
