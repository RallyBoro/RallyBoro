package org.rallyboro.staffing;

import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.UUID;
import org.rallyboro.security.Access;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@Controller
public class CalendarController {
  private final Calendars calendars;
  private final Access access;

  public CalendarController(Calendars calendars, Access access) {
    this.calendars = calendars;
    this.access = access;
  }

  @QueryMapping
  public UUID calendarSubscriptionId(Principal principal) {
    return calendars.subscription(access.actor(principal));
  }

  @QueryMapping
  public String personalCalendar(Principal principal, @Argument UUID registrationId) {
    return calendars.download(access.actor(principal), registrationId);
  }

  @MutationMapping
  public String subscribeCalendar(Principal principal, @Argument UUID replaceId) {
    return calendars.subscribe(access.actor(principal), replaceId);
  }

  @MutationMapping
  public boolean revokeCalendar(Principal principal, @Argument UUID id) {
    return calendars.revoke(access.actor(principal), id);
  }

  @GetMapping("/calendar/{token}.ics")
  public ResponseEntity<byte[]> feed(@PathVariable String token) {
    return calendars
        .feed(token)
        .map(
            body ->
                ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .header("X-Robots-Tag", "noindex, nofollow")
                    .header("Content-Type", "text/calendar; charset=UTF-8")
                    .body(body.getBytes(StandardCharsets.UTF_8)))
        .orElseGet(() -> ResponseEntity.notFound().cacheControl(CacheControl.noStore()).build());
  }
}
