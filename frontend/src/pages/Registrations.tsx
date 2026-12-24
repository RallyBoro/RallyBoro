import { CalendarTools, CalendarDownload } from "./Calendar";
import { useState } from "react";
import { Link, useLocation } from "react-router-dom";
import { client, message } from "../api";
import {
  Alert,
  Empty,
  useLoad,
  Loader,
  LoadError,
  BookingTime,
  shiftRange,
  useNow,
  shiftOpen,
} from "../ui";
import * as G from "../generated";
import { useListing } from "./EventList";

export function Registrations() {
  const { past, offset, change } = useListing(25);
  const location = useLocation();
  const now = useNow();
  const load = useLoad(
    () => client.request(G.RegistrationsDocument, { offset, past }),
    [offset, past],
  );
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
    )
      return;
    setBusy(r.id);
    setError("");
    setNotice("");
    try {
      await client.request(G.CancelDocument, { id: r.id });
      setNotice("Cancelled · " + r.booked.jobName + " at " + r.event.title);
      if (offset && load.data?.myRegistrations.length === 1)
        change(false, offset - 25);
      else load.refresh();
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
      <div className="list-tools">
        <div className="tabs" role="group" aria-label="Show registrations">
          <button aria-pressed={!past} onClick={() => change(false)}>
            Upcoming
          </button>
          <button aria-pressed={past} onClick={() => change(true)}>
            History
          </button>
        </div>
      </div>
      {error && <Alert>{error}</Alert>}
      {notice && !past && (
        <p role="status" className="success">
          {notice}.{" "}
          <button className="text-button" onClick={() => change(true)}>
            View history
          </button>
        </p>
      )}
      {load.loading ? (
        <Loader />
      ) : load.error ? (
        <LoadError error={load.error} retry={load.refresh} />
      ) : (
        load.data && (
          <>
            {!load.data.myRegistrations.length && (
              <Empty
                title={
                  past ? "No previous registrations" : "No upcoming shifts"
                }
              >
                <Link to="/">View events</Link>
              </Empty>
            )}
            {load.data.myRegistrations.slice(0, 25).map((r) => {
              const active =
                r.status === "CONFIRMED" && shiftOpen(r.booked, now);
              return (
                <article className="registration-card" key={r.id}>
                  <div>
                    <span className={"badge " + (active ? "open" : "closed")}>
                      {r.status === "CANCELLED"
                        ? "Cancelled"
                        : active
                          ? "Confirmed"
                          : "Ended"}
                    </span>
                    <h2>
                      <Link
                        to={"/events/" + r.event.id}
                        state={{ from: location.pathname + location.search }}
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
                      <CalendarDownload id={r.id} />
                      <button disabled={!!busy} onClick={() => cancel(r)}>
                        {busy === r.id ? "Cancelling…" : "Cancel registration"}
                      </button>
                    </div>
                  )}
                </article>
              );
            })}
            {!!(offset || load.data.myRegistrations.length > 25) && (
              <div className="pagination">
                <button
                  disabled={!offset}
                  onClick={() => change(past, offset - 25)}
                >
                  Previous
                </button>
                <button
                  disabled={load.data.myRegistrations.length <= 25}
                  onClick={() => change(past, offset + 25)}
                >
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
