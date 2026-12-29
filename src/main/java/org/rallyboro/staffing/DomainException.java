package org.rallyboro.staffing;

import org.rallyboro.domain.DomainErrorCode;

public class DomainException extends RuntimeException {
  private final DomainErrorCode code;

  public DomainException(DomainErrorCode code, String message) {
    super(message);
    this.code = code;
  }

  public static void require(boolean valid, DomainErrorCode code, String message) {
    if (!valid) {
      throw new DomainException(code, message);
    }
  }

  public String code() {
    return code.name();
  }

  public DomainErrorCode errorCode() {
    return code;
  }
}
