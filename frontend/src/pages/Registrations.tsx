import { describeRsvp } from "./Rsvps";
import { Reconfirmations } from "./Reconfirmations";
import { CancellationInbox } from "./Cancellations";
import { Requests } from "./ShiftQueue";
import { MySupplies } from "./Supplies";
import { CalendarTools, ShiftCalendar } from "./Calendar";
import { useState } from "react";
import { Link, useLocation } from "react-router-dom";
import { client, message } from "../api";
import {
  ActionResult,
  Empty,
  useLoad,
  Loader,
  LoadError,
  BookingTime,
  dateLabel,
  shiftRange,
  useNow,
  shiftOpen,
} from "../ui";
import * as G from "../generated";
import { useListing } from "./EventList";

export function Registrations() {
  const { offset, change } = useListing(25);
  const location = useLocation();
  const now = useNow();
  const load = useLoad(() => client.request(G.RegistrationsDocument, { offset, past: false }), [offset]);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState("");
  async function cancel(r: G.RegistrationFieldsFragment) {
    if (
      !confirm(
        "Cancel " +
          r.booked.jobName +
          " at " +
          r.event.title +
          " on " +
          shiftRange(r.booked, r.booked.timezone) +
          " and free your place?",
      )
    ) {
      return;
    }
    setBusy(r.id);
    setError("");
    setNotice("");
    try {
      await client.request(G.CancelDocument, { id: r.id });
      setNotice("Cancelled · " + r.booked.jobName + " at " + r.event.title);
      if (offset && load.data?.myRegistrations.length === 1) {
        change(false, offset - 25);
      } else {
        load.refresh();
      }
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy("");
    }
  }
  return (
    <>
      <div className="page-heading">
        <h1>My registrations</h1>
      </div>
      <CalendarTools />
      <Reconfirmations version={load.data} changed={load.refresh} />
      <CancellationInbox />
      {!!load.data?.myRsvps.length && (
        <section>
          <h2>My RSVPs</h2>
          <ul>
            {load.data.myRsvps.map((r) => (
              <li key={r.eventId}>
                <Link to={"/events/" + r.eventId} state={{ from: "/my-registrations" }}>
                  {r.title} · {dateLabel(r.date)}
                </Link>{" "}
                · {describeRsvp(r.response)}
              </li>
            ))}
          </ul>
        </section>
      )}
      <MySupplies version={load.data} changed={load.refresh} />
      <Requests changed={load.refresh} />
      <ActionResult notice={notice} error={error} />
      {load.loading ? (
        <Loader />
      ) : load.error ? (
        <LoadError error={load.error} retry={load.refresh} />
      ) : (
        load.data && (
          <>
            {!load.data.myRegistrations.length && (
              <Empty title="No upcoming shifts">
                <Link to="/">View events</Link>
              </Empty>
            )}
            {load.data.myRegistrations.slice(0, 25).map((r) => {
              const active = r.status === "CONFIRMED" && shiftOpen(r.booked, now);
              return (
                <article className="registration-card" key={r.id}>
                  <div>
                    <span className={"badge " + (active ? "open" : "closed")}>
                      {r.cancelledBySchedule
                        ? "Cancelled by organizer"
                        : r.status === "CANCELLED"
                          ? "Cancelled"
                          : r.status === "AWAITING_RECONFIRMATION"
                            ? "Awaiting reconfirmation"
                            : active
                              ? "Confirmed"
                              : "Ended"}
                    </span>
                    <h2>
                      <Link
                        to={"/events/" + r.event.id}
                        state={{
                          from: location.pathname + location.search,
                          previous: location.pathname + location.search,
                        }}
                      >
                        {r.event.title}
                      </Link>
                    </h2>
                    <BookingTime booked={r.booked} />
                    <p>{r.event.location || "Location to be confirmed"}</p>
                    <small className="muted">
                      {r.event.organizationName} · Event reference {r.reference}
                    </small>
                  </div>
                  {active && (
                    <div className="action-row">
                      <ShiftCalendar
                        id={r.id}
                        title={r.booked.jobName + " — " + r.event.title}
                        location={r.event.location}
                        shift={r.booked}
                      />
                      <button
                        aria-label={
                          busy === r.id
                            ? "Cancelling…"
                            : [
                                "Cancel registration",
                                r.booked.jobName,
                                r.event.title,
                                shiftRange(r.booked, r.booked.timezone),
                              ].join(" · ")
                        }
                        disabled={!!busy}
                        onClick={() => cancel(r)}
                      >
                        {busy === r.id ? "Cancelling…" : "Cancel registration"}
                      </button>
                    </div>
                  )}
                </article>
              );
            })}
            {!!(offset || load.data.myRegistrations.length > 25) && (
              <div className="pagination">
                <button disabled={!offset} onClick={() => change(false, offset - 25)}>
                  Previous
                </button>
                <button disabled={load.data.myRegistrations.length <= 25} onClick={() => change(false, offset + 25)}>
                  Next
                </button>
              </div>
            )}
          </>
        )
      )}
    </>
  );
}
