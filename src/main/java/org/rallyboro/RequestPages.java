package org.rallyboro;

import org.rallyboro.domain.DomainErrorCode;
import org.rallyboro.persistence.OffsetPage;
import org.rallyboro.staffing.DomainException;
import org.springframework.data.domain.Sort;

/** API bounds apply to requested pages, not internal Pageable navigation. */
public final class RequestPages {
  private RequestPages() {}

  public static final int MAX_SIZE = 100;
  public static final int MAX_OFFSET = 10_000;

  public static boolean validOffset(int offset) {
    return offset >= 0 && offset <= MAX_OFFSET;
  }

  public static OffsetPage page(int size, int offset, Sort sort) {
    DomainException.require(
        size >= 1 && size <= MAX_SIZE && validOffset(offset),
        DomainErrorCode.INVALID_INPUT,
        "Use a page size of 1–100 and offset of 0–10000.");
    return new OffsetPage(size, offset, sort);
  }
}
