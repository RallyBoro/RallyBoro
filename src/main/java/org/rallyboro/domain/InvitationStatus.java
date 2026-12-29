package org.rallyboro.domain;

import java.time.Instant;
import java.util.function.BooleanSupplier;

public enum InvitationStatus {
  ACCEPTED,
  REVOKED,
  EXPIRED,
  ISSUER_REMOVED,
  AVAILABLE;

  /** Only look up issuer permissions for invitations that are still open. */
  public static InvitationStatus resolve(
      boolean accepted, boolean revoked, Instant expiresAt, BooleanSupplier issuerAuthorized) {
    if (accepted) {
      return ACCEPTED;
    }
    if (revoked) {
      return REVOKED;
    }
    if (expiresAt != null && !expiresAt.isAfter(Instant.now())) {
      return EXPIRED;
    }
    return issuerAuthorized.getAsBoolean() ? AVAILABLE : ISSUER_REMOVED;
  }

  public boolean usableBy(boolean acceptedByCaller) {
    return this == AVAILABLE || (this == ACCEPTED && acceptedByCaller);
  }
}
