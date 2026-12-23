import { useContext, useState } from "react";
import { Link, useLocation, useParams } from "react-router-dom";
import {
  ArrowDown,
  ArrowLeft,
  CalendarDays,
  Clock3,
  MapPin,
  RefreshCw,
  Pencil,
} from "lucide-react";
import { client, message } from "../api";
import {
  Alert,
  useLoad,
  useBookingRequests,
  Loader,
  LoadError,
  dateLabel,
  Badge,
  Session,
  useNow,
  availability,
} from "../ui";
import * as G from "../generated";
import { AddDates } from "./AddDates";
import { EventAccess } from "./EventAccess";
import { Coverage } from "./Coverage";
import { VolunteerSchedule, type SignupFeedback } from "./VolunteerSchedule";

export function EventView() {
  const { id = "" } = useParams();
  return <Schedule key={id} id={id} />;
}

function Schedule({ id }: { id: string }) {
  const location = useLocation();
  const session = useContext(Session);
  const from: string =
    location.state?.from ?? (session ? "/" : "/invited-events");
  const backLabel = from.startsWith("/invited-events")
    ? "Invited events"
    : from.startsWith("/my-registrations")
      ? "My registrations"
      : from.startsWith("/public/events/")
        ? "Public event"
        : "Events";
  const load = useLoad(
    () => client.request(G.EventDocument, { id }),
    [id],
    true,
  );
  const now = useNow();
  const [volunteering, setVolunteering] = useState(false);
  const [feedback, setFeedback] = useState<SignupFeedback>();
  const [busy, setBusy] = useState("");
  const submit = useBookingRequests();

  async function signup(shiftId: string) {
    setBusy(shiftId);
    setFeedback(undefined);
    try {
      const { signup } = await submit(shiftId, (requestId) =>
        client.request(G.SignupDocument, { shiftId, requestId }),
      );
      setFeedback(
        signup.status === "CONFIRMED"
          ? { shiftId }
          : {
              shiftId,
              error:
                "The earlier booking was cancelled. Choose Sign up again to make a new booking.",
            },
      );
    } catch (error) {
      setFeedback({ shiftId, error: message(error) });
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
    <Link className="back" to={from}>
      <ArrowLeft size={16} aria-hidden /> Back to {backLabel}
    </Link>
  );
  if (load.loading) return <Loader />;
  if (load.error || !load.data)
    return (
      <>
        {load.code === "FORBIDDEN" || load.code === "NOT_FOUND" ? (
          <Alert>This event is unavailable to your account.</Alert>
        ) : (
          <LoadError
            error={load.error ?? "Event unavailable"}
            retry={refresh}
          />
        )}
        {back}
      </>
    );

  const event = load.data.event;
  const guidance = new Map(
    load.data.signupGuidance.map((item) => [item.shiftId, item]),
  );
  const { active, open } = availability(event, now);
  const canSignUp = event.canParticipate && event.signupOpen;
  const opening =
    canSignUp &&
    active.find((s) => {
      const own = guidance.get(s.id);
      return s.remaining > 0 && !own?.registrationId && !own?.conflict;
    });
  const showCoverage = event.canManage && !volunteering;
  const edit = "/events/" + id + "/edit";
  return (
    <article className="event-schedule">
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
            {dateLabel(event.eventDate)}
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
      {event.canManage && (
        <div className="schedule-actions">
          <Link className="button" to={edit} state={{ from }}>
            <Pencil size={16} aria-hidden /> Edit event
          </Link>
          {event.canAddDates && <AddDates event={event} />}
          <EventAccess event={event} onChanged={refresh} />
        </div>
      )}
      <div className="schedule-links">
        {opening && !showCoverage && (
          <a href={"#job-" + opening.jobId}>
            <ArrowDown aria-hidden size={15} /> Jump to openings
          </a>
        )}
        {event.visibility === "PUBLIC" && (
          <Link to={`/public/events/${event.id}`}>Public event link</Link>
        )}
        <details>
          <summary>Event reference</summary>
          <span>{event.reference}</span>
        </details>
      </div>
      {event.description && <p className="event-intro">{event.description}</p>}
      <div className="schedule-toolbar">
        {event.canManage ? (
          <div className="tabs" role="group" aria-label="Event view">
            <button
              aria-pressed={showCoverage}
              onClick={() => setVolunteering(false)}
            >
              Coverage
            </button>
            <button
              aria-pressed={!showCoverage}
              onClick={() => setVolunteering(true)}
            >
              Volunteer signup
            </button>
          </div>
        ) : (
          <h2>Shifts</h2>
        )}
        <button
          className="refresh-event"
          onClick={refresh}
          disabled={load.refreshing || !!busy}
          aria-label="Refresh availability"
          title="Refresh availability"
        >
          <RefreshCw aria-hidden size={16} />{" "}
          <span>{load.refreshing ? "Updating…" : "Refresh"}</span>
        </button>
      </div>
      {event.canManage && (
        <div hidden={!showCoverage}>
          <Coverage
            event={event}
            now={now}
            submit={submit}
            onChanged={refresh}
            refreshing={load.refreshing}
          />
        </div>
      )}
      {!showCoverage && (
        <VolunteerSchedule
          event={event}
          guidance={load.data.signupGuidance}
          now={now}
          busy={busy}
          refreshing={load.refreshing}
          feedback={feedback}
          onSignup={signup}
        />
      )}
    </article>
  );
}
