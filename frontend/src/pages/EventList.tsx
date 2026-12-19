import { useContext, useEffect } from "react";
import { Link, useLocation, useSearchParams } from "react-router-dom";
import { ArrowRight, CalendarCheck, Clock3, MapPin, Plus } from "lucide-react";
import { client } from "../api";
import {
  Session,
  Empty,
  useLoad,
  Loader,
  LoadError,
  dateLabel,
  Badge,
  count,
  shiftRange,
  availability,
  useNow,
} from "../ui";
import * as G from "../generated";

export function useListing(size: number) {
  const [query, setQuery] = useSearchParams();
  const past = query.get("view") === "past";
  const page = Number(query.get("page"));
  const offset =
    Number.isSafeInteger(page) && page > 1 && (page - 1) * size <= 10000
      ? (page - 1) * size
      : 0;
  function change(history: boolean, start = 0) {
    const params = new URLSearchParams();
    if (history) params.set("view", "past");
    if (start) params.set("page", String(start / size + 1));
    setQuery(params);
    window.scrollTo(0, 0);
  }
  return { past, offset, change };
}

function NextShift({ now }: { now: number }) {
  // Retain the result during refresh. If the device clock runs ahead of
  // the server, retry on the next clock tick instead of on every response.
  const load = useLoad(
    () => client.request(G.NextRegistrationDocument),
    [],
    true,
  );
  const next = load.data?.myRegistrations[0];
  const ended = !!next && Date.parse(next.booked.endsAt) <= now;
  useEffect(() => {
    if (ended) load.refresh();
  }, [ended, now]);
  if (!next || ended) return null;
  return (
    <Link className="next-shift" to="/my-registrations">
      <CalendarCheck aria-hidden />
      <div>
        <strong>My next shift · {next.booked.jobName}</strong>
        <span>
          {next.event.title} · {shiftRange(next.booked, next.booked.timezone)} ·{" "}
          {next.booked.timezone}
        </span>
      </div>
      <ArrowRight aria-hidden />
    </Link>
  );
}

export function EventList({ invited = false }: { invited?: boolean }) {
  const { past, offset, change } = useListing(12);
  const organization = useContext(Session)?.organization;
  const now = useNow();
  const location = useLocation();
  const load = useLoad(
    async () =>
      invited
        ? (await client.request(G.InvitedEventsDocument, { offset, past }))
            .invitedEvents
        : (
            await client.request(G.EventsDocument, {
              organizationId: organization!.organizationId,
              offset,
              past,
            })
          ).events,
    [organization?.organizationId, offset, past, invited],
  );
  const organizer = !invited && organization?.canOrganize;
  return (
    <>
      <div className="page-heading">
        <h1>
          {invited
            ? "Invited events"
            : organizer
              ? "Your events"
              : "Find your next shift"}
        </h1>
        {organizer && (
          <Link className="button primary" to="/events/new">
            <Plus size={18} />
            Create event
          </Link>
        )}
      </div>
      {!past && !offset && <NextShift now={now} />}
      <div className="list-tools">
        <div className="tabs" role="group" aria-label="Show events">
          <button aria-pressed={!past} onClick={() => change(false)}>
            Upcoming
          </button>
          <button aria-pressed={past} onClick={() => change(true)}>
            Past
          </button>
        </div>
        {load.data && (
          <span className="small muted">{count(load.data.total, "event")}</span>
        )}
      </div>
      {load.loading ? (
        <Loader />
      ) : load.error ? (
        <LoadError error={load.error} retry={load.refresh} />
      ) : (
        load.data && (
          <>
            {load.data.items.length === 0 ? (
              <Empty
                title={
                  past
                    ? "No past events"
                    : invited
                      ? "No invitations accepted yet"
                      : organizer
                        ? "No events yet"
                        : "No upcoming events"
                }
              >
                {past ? (
                  <button onClick={() => change(false)}>
                    View upcoming events
                  </button>
                ) : invited ? (
                  "Open the invitation link from your organizer to join an event. Events you accept will appear here."
                ) : organizer ? (
                  "Create an event, then add jobs and shifts."
                ) : (
                  "Check back when your organization adds an event."
                )}
              </Empty>
            ) : (
              <div className="event-list">
                {load.data.items.map((event) => {
                  const { open, openings, active, shifts } = availability(
                    event,
                    now,
                  );
                  const next = active
                    .filter((s) => s.remaining > 0)
                    .sort(
                      (a, b) => Date.parse(a.startsAt) - Date.parse(b.startsAt),
                    )[0];
                  const capacity = shifts.reduce((n, s) => n + s.capacity, 0);
                  const filled = shifts.reduce((n, s) => n + s.filled, 0);
                  const date = new Date(event.eventDate + "T12:00:00Z");
                  return (
                    <article className="event-card agenda" key={event.id}>
                      <time
                        dateTime={event.eventDate}
                        className="date-tile"
                        aria-label={dateLabel(event.eventDate)}
                      >
                        {date.toLocaleDateString(undefined, {
                          month: "short",
                          timeZone: "UTC",
                        })}
                        <b>{date.getUTCDate()}</b>
                      </time>
                      <div className="event-summary">
                        <div className="event-kicker">
                          <span>{dateLabel(event.eventDate)}</span>
                          <Badge event={event} now={now} />
                        </div>
                        <h2>
                          <Link
                            to={"/events/" + event.id}
                            state={{
                              from: location.pathname + location.search,
                            }}
                            aria-label={"View event · " + event.title}
                          >
                            {event.title}
                          </Link>
                        </h2>
                        {invited && <p>{event.organizationName}</p>}
                        <p>
                          <MapPin />
                          {event.location || "Location to be confirmed"}
                        </p>
                        {open && next && !event.canManage && (
                          <p>
                            <Clock3 />
                            {shiftRange(next, event.timezone)} ·{" "}
                            {event.timezone}
                          </p>
                        )}
                        {event.description && (
                          <p className="card-description">
                            {event.description}
                          </p>
                        )}
                      </div>
                      <div className="event-capacity">
                        {event.canManage && capacity > 0 ? (
                          <>
                            <strong>
                              {filled} of {capacity} filled
                            </strong>
                            <progress
                              aria-label={event.title + " staffing coverage"}
                              value={filled}
                              max={capacity}
                            />
                          </>
                        ) : (
                          open && (
                            <strong>{count(openings, "place")} open</strong>
                          )
                        )}
                        <small>
                          {count(event.jobs.length, "job")} ·{" "}
                          {count(shifts.length, "shift")}
                        </small>
                      </div>
                      <ArrowRight
                        className="card-action"
                        size={20}
                        aria-hidden
                      />
                    </article>
                  );
                })}
              </div>
            )}
            {(offset > 0 || load.data.total > 12) && (
              <div className="pagination">
                <button
                  disabled={!offset}
                  onClick={() => change(past, offset - 12)}
                >
                  Previous
                </button>
                <span>Page {offset / 12 + 1}</span>
                <button
                  disabled={offset + 12 >= load.data.total}
                  onClick={() => change(past, offset + 12)}
                >
                  Next
                </button>
              </div>
            )}
          </>
        )
      )}
      {!organization && (
        <p className="muted onboarding-help">
          Organizing an event?{" "}
          <Link to="/organizations/new">Create organization</Link>
        </p>
      )}
    </>
  );
}
