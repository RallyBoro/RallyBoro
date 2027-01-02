import { Rsvps } from "./Rsvps";
import { PersonalTransfer } from "./PersonalTransfer";
import { InviteMembers } from "./MemberInvitations";
import { PushSettings } from "./PushSettings";
import { Reconfirmations } from "./Reconfirmations";
import { CancelSchedule } from "./Cancellations";
import { Templates } from "./Templates";
import { useSignupQuestions } from "./Questions";
import { Supplies } from "./Supplies";
import { useContext, useState } from "react";
import { Link, type Location, useLocation, useParams } from "react-router-dom";
import { ArrowDown, ArrowLeft, CalendarDays, Clock3, MapPin, RefreshCw, Pencil } from "lucide-react";
import { client, message } from "../api";
import {
  Alert,
  BackLink,
  useLoad,
  useBookingRequests,
  Loader,
  LoadError,
  shiftRange,
  Badge,
  Session,
  useNow,
  availability,
} from "../ui";
import * as G from "../generated";
import { OpenSignups, SeriesLinks } from "./EventActions";
import { AddDates } from "./AddDates";
import { EventAccess } from "./EventAccess";
import { Coverage } from "./Coverage";
import { VolunteerSchedule, type SignupFeedback } from "./VolunteerSchedule";

export function EventView() {
  const { id = "" } = useParams();
  return <Schedule key={id} id={id} />;
}

function Schedule({ id }: { id: string }) {
  const location = useLocation() as Location<{ from?: string } | null>;
  const session = useContext(Session);
  const from: string = location.state?.from ?? (session ? "/" : "/invited-events");
  const backLabel = from.startsWith("/invited-events")
    ? "Invited events"
    : from.startsWith("/my-registrations")
      ? "My registrations"
      : from.startsWith("/public/events/")
        ? "Public event"
        : "Events";
  const [busy, setBusy] = useState("");
  const load = useLoad(() => client.request(G.EventDocument, { id }), [id], true, !busy);
  const now = useNow();
  const [notice, setNotice] = useState("");
  const [error, setError] = useState("");
  const [feedback, setFeedback] = useState<SignupFeedback>();
  const submit = useBookingRequests();

  const { signup, dialog } = useSignupQuestions(load.data?.event.jobs, book);
  async function book(shiftId: string, answers: G.AnswerInput[]) {
    setBusy(shiftId);
    setNotice("");
    setError("");
    setFeedback(undefined);
    try {
      const { signup } = await submit(JSON.stringify([shiftId, answers]), (requestId) =>
        client.request(G.SignupDocument, { shiftId, requestId, answers }),
      );
      setFeedback(
        signup.status === "CONFIRMED"
          ? { shiftId }
          : {
              shiftId,
              error: "The earlier booking was cancelled. Choose Sign up again to make a new booking.",
            },
      );
    } catch (error) {
      setFeedback({ shiftId, error: message(error) });
    } finally {
      setBusy("");
      load.refresh();
    }
  }

  async function cancel(id: string, job: string, range: string) {
    if (!confirm("Cancel " + job + " on " + range + " and free your place?")) {
      return;
    }
    setBusy(id);
    setNotice("");
    setError("");
    setFeedback(undefined);
    try {
      await client.request(G.CancelDocument, { id });
      setNotice("Cancelled · " + job + " · " + range);
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy("");
      load.refresh();
    }
  }

  function refresh() {
    setFeedback(undefined);
    load.refresh();
  }

  const back = (
    <BackLink to={from}>
      <ArrowLeft size={16} aria-hidden /> Back to {backLabel}
    </BackLink>
  );
  if (load.loading) {
    return <Loader />;
  }
  if (load.error || !load.data) {
    return (
      <>
        {load.code === "FORBIDDEN" || load.code === "NOT_FOUND" ? (
          <Alert>This event is unavailable to your account.</Alert>
        ) : (
          <LoadError error={load.error ?? "Event unavailable"} retry={refresh} />
        )}
        {back}
      </>
    );
  }

  const event = load.data.event;
  const guidance = new Map(load.data.signupGuidance.map((item) => [item.shiftId, item]));
  const { active, open } = availability(event, now);
  const canSignUp = event.canParticipate && event.signupOpen;
  const opening =
    canSignUp &&
    active.find((s) => {
      const own = guidance.get(s.id);
      return s.remaining > 0 && !own?.registrationId && !own?.conflict;
    });
  const showCoverage = event.canManage;
  const edit = "/events/" + id + "/edit";
  return (
    <article className="event-schedule">
      {dialog}
      <div className="schedule-path">
        {back}
        {open && !event.canManage && !event.canParticipate ? (
          <span className="badge closed">Invitation required</span>
        ) : (
          <Badge event={event} now={now} />
        )}
      </div>
      <header className="schedule-heading">
        <div className="schedule-owner">{event.organizationName}</div>
        <h1>{event.title}</h1>
        <div className="schedule-meta">
          <span>
            <CalendarDays aria-hidden />
            {shiftRange(event, event.timezone)}
          </span>
          <span>
            <Clock3 aria-hidden />
            {event.timezone}
          </span>
          <span>
            <MapPin aria-hidden />
            {event.location || "Location to be confirmed"}
          </span>
        </div>
      </header>
      <SeriesLinks dates={load.data.seriesDates} id={id} from={from} />
      {event.canManage && (
        <div className="schedule-actions">
          <PersonalTransfer kind="EVENT" workspaceId={event.organizationId} eventId={event.id} changed={refresh} />
          {!event.cancelled && (
            <>
              {" "}
              <OpenSignups event={event} onChanged={refresh} />
              <Link className="button" to={edit} state={{ from, previous: location.pathname }}>
                <Pencil size={16} aria-hidden /> Edit event
              </Link>
              {event.canAddDates && <AddDates event={event} onChanged={refresh} />}
              <EventAccess event={event} onChanged={refresh} />
              {session?.memberInvitationsEnabled &&
                session.viewer.memberships.some(
                  (m) => m.organizationId === event.organizationId && (m.canManage || m.canOrganize),
                ) &&
                event.published &&
                Date.parse(event.startsAt) > now && (
                  <InviteMembers eventId={event.id} series={load.data.seriesDates.length > 1} />
                )}
              {event.published && Date.parse(event.endsAt) > now && <CancelSchedule event={event} changed={refresh} />}
            </>
          )}
          {session?.templatesEnabled && event.canAddDates && (
            <Templates organizationId={event.organizationId} source={{ event, count: load.data.seriesDates.length }} />
          )}
        </div>
      )}
      <div className="schedule-links">
        {opening && !showCoverage && (
          <a href={"#job-" + opening.jobId}>
            <ArrowDown aria-hidden size={15} /> Jump to openings
          </a>
        )}
        {event.visibility === "PUBLIC" && <Link to={`/public/events/${event.id}`}>Public event link</Link>}
        <details>
          <summary>Event reference</summary>
          <span>{event.reference}</span>
        </details>
      </div>
      {showCoverage && !event.cancelled && (
        <Reconfirmations managedEvent={event.id} version={event} changed={refresh} />
      )}
      {event.description && <p className="event-intro">{event.description}</p>}
      {!event.cancelled && (event.canParticipate || event.canManage) && event.rsvpRules?.enabled && (
        <Rsvps event={event} manager={event.canManage} />
      )}
      {!event.cancelled && (event.canParticipate || event.canManage) && (
        <Supplies
          key={event.id + String(event.signupOpen)}
          eventId={event.id}
          ended={Date.parse(event.endsAt) <= now}
          version={event}
          changed={refresh}
          manager={event.canManage}
        />
      )}
      {(event.canManage || event.jobs.some((job) => job.shifts.length)) && (
        <>
          {" "}
          <div className="schedule-toolbar">
            <h2>Shifts</h2>
            <button
              className="refresh-event"
              onClick={refresh}
              disabled={load.refreshing || !!busy}
              aria-label="Refresh availability"
              title="Refresh availability"
            >
              <RefreshCw aria-hidden size={16} /> <span>{load.refreshing ? "Updating…" : "Refresh"}</span>
            </button>
          </div>
          {error && <Alert>{error}</Alert>}
          {notice && (
            <p className="success" role="status">
              {notice}
            </p>
          )}
          {feedback && !feedback.error && <PushSettings offer />}
          {showCoverage && (
            <Coverage
              event={event}
              now={now}
              submit={submit}
              guidance={guidance}
              feedback={feedback}
              onSignup={signup}
              onCancel={cancel}
              onChanged={refresh}
              refreshing={load.refreshing || !!busy}
            />
          )}
          {!showCoverage && (
            <VolunteerSchedule
              changed={refresh}
              event={event}
              guidance={load.data.signupGuidance}
              now={now}
              busy={busy}
              refreshing={load.refreshing}
              feedback={feedback}
              onSignup={signup}
              onCancel={cancel}
            />
          )}
        </>
      )}
    </article>
  );
}
