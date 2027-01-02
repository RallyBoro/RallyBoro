package org.rallyboro.staffing;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.rallyboro.persistence.RegistrationEntity;
import org.rallyboro.persistence.RsvpEntity;

/** RFC 5545 text, UTC times and UTF-8 line folding. Never include participant or access details. */
final class RallyCalendar {
  private static final Pattern CONTROL_CHARACTERS = Pattern.compile("[\\p{Cntrl}&&[^\\t]]");

  private static final DateTimeFormatter UTC =
      DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'", Locale.ROOT).withZone(ZoneOffset.UTC);

  private RallyCalendar() {}

  private static StringBuilder header() {
    return new StringBuilder("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//RallyBoro//Volunteer shifts//EN\r\n");
  }

  static String schedule(Models.EventData event) {
    var out = header();
    var stamp = UTC.format(Instant.now());
    for (var job : event.jobs()) {
      for (var shift : job.shifts()) {
        if (shift.cancelled()) {
          continue;
        }
        line(out, "BEGIN:VEVENT");
        line(out, "UID:" + shift.id() + "@rallyboro.org");
        line(out, "DTSTAMP:" + stamp);
        line(out, "DTSTART:" + UTC.format(Instant.parse(shift.startsAt())));
        line(out, "DTEND:" + UTC.format(Instant.parse(shift.endsAt())));
        line(out, "SUMMARY:" + escape(job.name() + " — " + event.title()));
        if (!event.location().isBlank()) {
          line(out, "LOCATION:" + escape(event.location()));
        }
        line(out, "CLASS:PRIVATE");
        line(out, "TRANSP:TRANSPARENT");
        line(out, "END:VEVENT");
      }
    }
    return out.append("END:VCALENDAR\r\n").toString();
  }

  static String render(List<RegistrationEntity> registrations) {
    return render(registrations, List.of());
  }

  static String render(List<RegistrationEntity> registrations, List<RsvpEntity> attendance) {
    var out = header();
    for (var row : attendance) {
      var event = row.getEvent();
      line(out, "BEGIN:VEVENT");
      line(out, "UID:" + row.getId() + "@rallyboro.org");
      line(out, "DTSTAMP:" + UTC.format(row.getUpdatedAt()));
      line(out, "DTSTART:" + UTC.format(event.getStartsAt()));
      line(out, "DTEND:" + UTC.format(event.getEndsAt()));
      line(out, "SUMMARY:" + escape(event.getTitle()));
      if (!event.getLocation().isBlank()) {
        line(out, "LOCATION:" + escape(event.getLocation()));
      }
      line(out, "CLASS:PRIVATE");
      line(out, "STATUS:CONFIRMED");
      line(out, "END:VEVENT");
    }
    for (var booking : registrations) {
      var event = booking.getShift().getJob().getEvent();
      line(out, "BEGIN:VEVENT");
      line(out, "UID:" + booking.getId() + "@rallyboro.org");
      line(out, "DTSTAMP:" + UTC.format(booking.getUpdatedAt()));
      line(out, "DTSTART:" + UTC.format(booking.getBookedStart()));
      line(out, "DTEND:" + UTC.format(booking.getBookedEnd()));
      line(out, "SUMMARY:" + escape(booking.getBookedJob() + " — " + event.getTitle()));
      if (!event.getLocation().isBlank()) {
        line(out, "LOCATION:" + escape(event.getLocation()));
      }
      line(out, "CLASS:PRIVATE");
      line(out, "STATUS:CONFIRMED");
      line(out, "END:VEVENT");
    }
    return out.append("END:VCALENDAR\r\n").toString();
  }

  private static String escape(String text) {
    String escaped =
        text.replace("\\", "\\\\")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace("\n", "\\n")
            .replace(",", "\\,")
            .replace(";", "\\;");
    return CONTROL_CHARACTERS.matcher(escaped).replaceAll(" ");
  }

  private static void line(StringBuilder out, String value) {
    int bytes = 0;
    for (int i = 0; i < value.length(); ) {
      int point = value.codePointAt(i);
      int width = point < 128 ? 1 : point < 2048 ? 2 : point < 65536 ? 3 : 4;
      if (bytes + width > 75) {
        out.append("\r\n ");
        bytes = 1;
      }
      out.appendCodePoint(point);
      bytes += width;
      i += Character.charCount(point);
    }
    out.append("\r\n");
  }
}
