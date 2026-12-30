import { Apply, Counts, queued } from "./ShiftQueue";
import { useEffect, useRef } from "react";
import { Link } from "react-router-dom";
import { Empty, availability, shiftRange, shiftOpen } from "../ui";
import type * as G from "../generated";
import "./schedule.css";

type Schedule = G.GuestPortalQuery["guestPortal"]["event"];
type Guidance = G.EventQuery["signupGuidance"];
export type SignupFeedback = { shiftId: string; error?: string };

export function shiftStatus(event: Schedule, shift: G.SlotFragment, own: Guidance[number] | undefined, now: number) {
  if (shift.cancelled) {
    return "Cancelled";
  }
  if (own?.registrationId) {
    return own.awaiting ? "Awaiting reconfirmation" : "Registered";
  }
  if (!shiftOpen(shift, now)) {
    return "Ended";
  }
  if (!event.signupOpen) {
    return "Closed";
  }
  if (!event.canParticipate) {
    return "Invitation required";
  }
  if (own?.conflict) {
    return "Time conflict";
  }
  if (!shift.remaining) {
    return "Full";
  }
  return "";
}

export function VolunteerSchedule({
  event,
  guidance,
  now,
  busy,
  refreshing,
  feedback,
  onSignup,
  onCancel,
  changed,
  returnKey,
  guest = false,
}: {
  event: Schedule;
  guidance: Guidance;
  now: number;
  busy: string;
  refreshing?: boolean;
  feedback?: SignupFeedback;
  onSignup: (shiftId: string) => void;
  onCancel: (id: string, job: string, range: string) => void;
  changed: () => void;
  returnKey?: string;
  guest?: boolean;
}) {
  const result = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (feedback && result.current) {
      result.current.focus({ preventScroll: true });
      result.current.scrollIntoView({ block: "nearest" });
    }
  }, [feedback]);

  const { shifts, active } = availability(event, now);
  const byShift = new Map(guidance.map((item) => [item.shiftId, item]));
  if (!shifts.length) {
    return <Empty title="No shifts scheduled">This event has no volunteer shifts.</Empty>;
  }
  return (
    <div className="volunteer-schedule">
      {!event.canParticipate && (
        <p className="info">
          {guest
            ? "You cannot make a new signup for this event."
            : "An active event invitation or organization membership is required to sign up."}{" "}
          You can still manage your existing registrations.
        </p>
      )}
      {event.cancelled ? (
        <p className="info">Event cancelled</p>
      ) : !active.length ? (
        <p className="info">All shifts have ended.</p>
      ) : (
        !event.signupOpen && (
          <p className="info">Signup is currently closed. Your existing commitments remain in My registrations.</p>
        )
      )}
      {event.jobs.map((job) => (
        <section className="job-panel" key={job.id} id={"job-" + job.id} tabIndex={-1}>
          <h3>{job.name}</h3>
          {job.description && <p>{job.description}</p>}
          {job.eligibility && (
            <p className="job-eligibility">
              <strong>Please note</strong> · {job.eligibility}
            </p>
          )}
          {job.shifts.map((shift) => {
            const info = byShift.get(shift.id)?.queue;
            const registrationId = byShift.get(shift.id)?.registrationId;
            const status = shiftStatus(event, shift, byShift.get(shift.id), now);
            const range = shiftRange(shift, event.timezone);
            const personal = !!registrationId || status === "Time conflict";
            const response = feedback?.shiftId === shift.id ? feedback : undefined;
            // A lost response may still be followed by a confirmed booking.
            const problem = status !== "Registered" && response?.error;
            return (
              <div className="shift-row" key={shift.id}>
                <div className="slot-details">
                  <strong>{range}</strong>
                  {event.signupOpen && event.canParticipate && active.includes(shift) && (
                    <span className="muted">
                      {shift.remaining} of {shift.capacity} {shift.capacity === 1 ? "place" : "places"} available
                    </span>
                  )}
                  <Counts info={info} />
                  {personal && (
                    <span className="signup-guidance" id={"guidance-" + shift.id}>
                      {status === "Time conflict" && "You already have a shift at this time. "}
                      {guest ? (
                        <a href="#guest-registrations">View My registrations</a>
                      ) : (
                        <Link to="/my-registrations">View My registrations</Link>
                      )}
                    </span>
                  )}
                </div>
                {!registrationId &&
                event.canParticipate &&
                event.signupOpen &&
                shiftOpen(shift, now) &&
                queued(info, shift.remaining) ? (
                  <Apply
                    info={info}
                    shift={shift}
                    job={job}
                    started={Date.parse(event.startsAt) <= now}
                    changed={changed}
                    returnKey={returnKey}
                    disabled={!!busy || !!refreshing}
                  />
                ) : (
                  <button
                    className={status ? "shift-status" : "primary"}
                    aria-label={status || `Sign up for ${job.name}, ${range}`}
                    aria-describedby={personal ? "guidance-" + shift.id : undefined}
                    disabled={!!status || !!busy || refreshing}
                    onClick={() => onSignup(shift.id)}
                  >
                    {busy === shift.id ? "Confirming…" : status || "Sign up"}
                  </button>
                )}
                {registrationId && shiftOpen(shift, now) && (
                  <button
                    disabled={!!busy || refreshing}
                    aria-label={"Cancel my shift · " + job.name + ", " + range}
                    onClick={() => onCancel(registrationId, job.name, range)}
                  >
                    Cancel my shift
                  </button>
                )}
                {response && (
                  <div
                    className={problem ? "alert" : "success"}
                    role={problem ? "alert" : "status"}
                    tabIndex={-1}
                    ref={result}
                  >
                    {problem || (
                      <>
                        You’re confirmed! {job.name} · {range}
                        {guest && " Keep your private return link to manage this registration."}
                      </>
                    )}
                  </div>
                )}
              </div>
            );
          })}
          {!job.shifts.length && <p className="muted">No shifts yet.</p>}
        </section>
      ))}
    </div>
  );
}
