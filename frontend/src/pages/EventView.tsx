import { useState } from "react";
import { Link, useParams } from "react-router-dom";
import { client, message, errorCode } from "../api";
import {
  Alert,
  Empty,
  useLoad,
  useBookingRequests,
  Loader,
  LoadError,
  shiftRange,
  dateLabel,
  Badge,
} from "../ui";
import * as G from "../generated";
import { EventAccess } from "./EventAccess";
import { Coverage } from "./Coverage";
export function EventView() {
  const { id = "" } = useParams();
  const load = useLoad(() => client.request(G.EventDocument, { id }), [id]);
  const [error, setError] = useState("");
  const [overlapError, setOverlapError] = useState(false);
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState("");
  const submit = useBookingRequests();
  async function signup(shiftId: string) {
    setBusy(shiftId);
    setError("");
    setOverlapError(false);
    setNotice("");
    try {
      const result = await submit(shiftId, (requestId) =>
        client.request(G.SignupDocument, { shiftId, requestId }),
      );
      if (result.signup.status === "CONFIRMED")
        setNotice("You’re confirmed! Find this shift in My registrations.");
      else
        setError(
          "The earlier booking was cancelled. Choose Sign up again to make a new booking.",
        );
      load.refresh();
    } catch (e) {
      setError(message(e));
      setOverlapError(errorCode(e) === "OVERLAP");
      load.refresh();
    } finally {
      setBusy("");
    }
  }
  if (load.loading) return <Loader />;
  if (load.error || !load.data)
    return (
      <>
        {load.code === "FORBIDDEN" || load.code === "NOT_FOUND" ? (
          <Alert>This event is unavailable to your account.</Alert>
        ) : (
          <LoadError
            error={load.error ?? "Event unavailable"}
            retry={load.refresh}
          />
        )}
        <Link className="back" to="/">
          ← Back to Events
        </Link>
      </>
    );
  const event = load.data.event;
  const guidance = new Map(
    load.data.signupGuidance.map((item) => [item.shiftId, item]),
  );
  const canParticipate = event.canParticipate;
  const shifts = event.jobs.flatMap((j) => j.shifts);
  const cap = shifts.reduce((a, s) => a + s.capacity, 0),
    filled = shifts.reduce((a, s) => a + s.filled, 0);
  return (
    <>
      <Link className="back" to="/">
        ← All events
      </Link>
      <div className="page-heading">
        <div>
          <Badge event={event} />
          <h1>{event.title}</h1>
          <p className="small muted">{event.organizationName}</p>
          <p className="muted">
            {dateLabel(event.eventDate)} ·{" "}
            {event.location || "Location to be confirmed"}
          </p>
          <p className="small">
            Times shown in {event.timezone} · Your event reference{" "}
            {event.reference}
          </p>
        </div>
        {event.canManage && (
          <Link className="button" to={"/events/" + id + "/edit"}>
            Edit event
          </Link>
        )}
      </div>
      {event.visibility === "PUBLIC" && (
        <p>
          <Link to={`/public/events/${event.id}`}>Public event link</Link>
        </p>
      )}
      {event.canManage && (
        <EventAccess event={event} onChanged={load.refresh} />
      )}
      <p className="event-intro">{event.description}</p>
      <div className="stats">
        <div>
          <strong>{event.jobs.length}</strong>
          <span>Jobs</span>
        </div>
        <div>
          <strong>
            {filled}/{cap}
          </strong>
          <span>Places filled</span>
        </div>
        <div>
          <strong>{cap - filled}</strong>
          <span>Places available</span>
        </div>
      </div>
      {error && (
        <Alert>
          {error}{" "}
          {overlapError && (
            <Link to="/my-registrations">View My registrations</Link>
          )}
        </Alert>
      )}
      {notice && (
        <p className="success" role="status">
          {notice}
        </p>
      )}
      <div className="section-heading">
        <h2>Shifts</h2>
        <button onClick={load.refresh}>Refresh availability</button>
      </div>
      {!canParticipate && (
        <p className="info">
          An active event invitation or organization membership is required to
          sign up. You can still manage your existing registrations.
        </p>
      )}
      {!event.signupOpen && (
        <p className="info">
          Signup is currently closed. Your existing commitments remain in My
          registrations.
        </p>
      )}
      {event.jobs.length === 0 ? (
        <Empty title="No shifts yet">
          {event.canManage ? (
            <Link to={"/events/" + id + "/edit"}>
              Add your first job and shift
            </Link>
          ) : (
            "No shifts have been added."
          )}
        </Empty>
      ) : (
        event.jobs.map((job) => (
          <section className="job-panel" key={job.id}>
            <h3>{job.name}</h3>
            <p>{job.description}</p>
            {job.eligibility && (
              <p className="small muted">Please note: {job.eligibility}</p>
            )}
            {job.shifts.map((shift) => {
              const personal = guidance.get(shift.id);
              const registered = !!personal?.registrationId;
              const conflict = !!personal?.conflict;
              return (
                <div className="shift-row" key={shift.id}>
                  <div>
                    <strong>{shiftRange(shift, event.timezone)}</strong>
                    <span className="small muted">
                      {shift.filled} of {shift.capacity} filled ·{" "}
                      {shift.remaining} available
                    </span>
                    {(registered || conflict) && (
                      <span
                        className="signup-guidance"
                        id={"guidance-" + shift.id}
                      >
                        {registered
                          ? "You’re registered for this shift. "
                          : "You already have a shift at this time. "}
                        <Link to="/my-registrations">
                          View My registrations
                        </Link>
                      </span>
                    )}
                  </div>
                  <button
                    className="primary"
                    aria-describedby={
                      registered || conflict
                        ? "guidance-" + shift.id
                        : undefined
                    }
                    disabled={
                      !canParticipate ||
                      !event.signupOpen ||
                      shift.remaining === 0 ||
                      !!busy ||
                      registered ||
                      conflict
                    }
                    onClick={() => signup(shift.id)}
                  >
                    {busy === shift.id
                      ? "Confirming…"
                      : registered
                        ? "Registered"
                        : conflict
                          ? "Time conflict"
                          : shift.remaining === 0
                            ? "Full"
                            : "Sign up"}
                  </button>
                </div>
              );
            })}
            {job.shifts.length === 0 && (
              <p className="muted">Shifts have not been added yet.</p>
            )}
          </section>
        ))
      )}
      {event.canManage && (
        <Coverage
          event={event}
          submit={submit}
          onChanged={load.refresh}
          onCancelled={() => {
            setNotice("");
            setError(
              "The earlier assignment was cancelled. Assign again to make a new booking.",
            );
            load.refresh();
          }}
        />
      )}
    </>
  );
}
