import { useSignupQuestions } from "./Questions";
import { MySupplies, Supplies } from "./Supplies";
import { SeriesLinks } from "./EventActions";
import { CalendarDownload, ShiftCalendar } from "./Calendar";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { Link, useLocation, useNavigate, useParams } from "react-router-dom";
import {
  ArrowDown,
  CalendarDays,
  Clock3,
  MapPin,
  RefreshCw,
} from "lucide-react";
import { EmailRequest, EmailCode } from "./RecoveryEmail";
import { client, message } from "../api";
import { VolunteerSchedule, type SignupFeedback } from "./VolunteerSchedule";
import * as G from "../generated";
import {
  Alert,
  CopyButton,
  dateLabel,
  Loader,
  shiftRange,
  shiftOpen,
  useNow,
  useLoad,
} from "../ui";

const storedKey = "rallyboro.guestReturnKey";
function remember(key: string) {
  try {
    if (key) sessionStorage.setItem(storedKey, key);
    else sessionStorage.removeItem(storedKey);
  } catch {
    /* Private return links still work when storage is unavailable. */
  }
}
function remembered() {
  try {
    return sessionStorage.getItem(storedKey) ?? "";
  } catch {
    return "";
  }
}
function randomKey() {
  return btoa(
    String.fromCharCode(...crypto.getRandomValues(new Uint8Array(32))),
  )
    .replaceAll("+", "-")
    .replaceAll("/", "_")
    .replace(/=+$/, "");
}
function returnLink(key: string) {
  return new URL(`/guest#key=${key}`, window.location.origin).href;
}

export function GuestInvitation({
  viewer,
  emailEnabled,
}: {
  emailEnabled: boolean;
  viewer?: G.ViewerQuery["viewer"];
}) {
  const { token = "" } = useParams();
  return (
    <Invitation
      emailEnabled={emailEnabled}
      key={token}
      token={token}
      viewer={viewer}
    />
  );
}

function Invitation({
  token,
  viewer,
  emailEnabled,
}: {
  emailEnabled: boolean;
  token: string;
  viewer?: G.ViewerQuery["viewer"];
}) {
  const navigate = useNavigate();
  const load = useLoad(
    () => client.request(G.GuestInvitationDocument, { token }),
    [token],
  );
  const [email, setEmail] = useState("");
  const [name, setName] = useState("");
  const [key, setKey] = useState("");
  const [saved, setSaved] = useState(false);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  function prepare(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (emailEnabled) {
      void accept(
        String(new FormData(e.currentTarget).get("verificationCode")),
      );
      return;
    }
    setKey(randomKey());
    setSaved(false);
    setError("");
  }
  const guestKey = useRef("");
  async function accept(verificationCode: string | null = null) {
    if (!emailEnabled && (!saved || !key)) return;
    const returnKey = emailEnabled ? (guestKey.current ||= randomKey()) : key;
    setBusy(true);
    setError("");
    try {
      await client.request(G.BeginGuestParticipationDocument, {
        token,
        displayName: name,
        returnKey,
        email: emailEnabled ? email : null,
        verificationCode,
      });
      remember(returnKey);
      navigate(`/guest#key=${returnKey}`, { replace: true });
    } catch (error) {
      setError(message(error));
    } finally {
      setBusy(false);
    }
  }
  if (load.loading) return <Loader />;
  if (load.error || !load.data)
    return (
      <>
        <Alert>
          This guest invitation is unavailable. It may require an account, have
          expired, or already have been used.
        </Alert>
        <Link to="/guest">
          {emailEnabled
            ? "Return to guest access"
            : "Open guest access with your private return link"}
        </Link>
      </>
    );
  const invitation = load.data.guestInvitation;
  return (
    <>
      <div className="page-heading">
        <h1>
          {key ? "Save your private return link" : "Guest event invitation"}
        </h1>
      </div>
      <section className="panel">
        <h2>{invitation.title}</h2>
        <p>{invitation.organizationName}</p>
        <p>
          {dateLabel(invitation.eventDate)} · {invitation.timezone}
        </p>
        <p>{invitation.location || "Location to be confirmed"}</p>
        {invitation.description && !key && <p>{invitation.description}</p>}
        {!invitation.signupOpen && (
          <p>Signup is closed. You can still join the event.</p>
        )}
        {invitation.reusable && !key && (
          <p>
            Already joined as a guest?{" "}
            <Link to="/guest">
              {emailEnabled ? "Open guest access" : "Open your saved link"}
            </Link>{" "}
            to manage your shifts. Joining again creates a separate guest.
          </p>
        )}
        {viewer ? (
          <>
            <p>You are signed in. Accept this invitation with your account.</p>
            <Link className="button primary" to={`/event-invite/${token}`}>
              Continue with my account
            </Link>
          </>
        ) : key ? (
          <>
            <p>
              Keep this link private. Anyone holding it can manage your
              registrations for this event and any included series dates.
            </p>
            <label>
              Private return link
              <input
                readOnly
                value={returnLink(key)}
                onFocus={(e) => e.currentTarget.select()}
              />
            </label>
            <CopyButton value={returnLink(key)} label="Copy private link" />
            <p className="small muted">
              No email or text will be sent. If you lose the link, ask the
              organizer to cancel and invite you again. They cannot retrieve
              your key.
            </p>
            <label className="check">
              <input
                type="checkbox"
                checked={saved}
                onChange={(e) => setSaved(e.target.checked)}
              />
              I saved my private return link
            </label>
            {error && <Alert>{error}</Alert>}
            <button
              className="primary"
              disabled={!saved || busy}
              onClick={() => accept()}
            >
              {busy ? "Accepting…" : "Accept guest invitation"}
            </button>
            {error && (
              <p>
                <Link to={`/guest#key=${key}`}>
                  Check guest access with this return link
                </Link>
              </p>
            )}
          </>
        ) : (
          <>
            {emailEnabled && !email ? (
              <>
                <p>
                  Verify your email to join. We’ll send a private link to manage
                  your shifts for 24 hours.
                </p>
                <EmailRequest guestInvitation={token} onSent={setEmail} />
              </>
            ) : (
              <form onSubmit={prepare}>
                {emailEnabled && <EmailCode email={email} />}
                <label>
                  Name shown to event managers
                  <input
                    value={name}
                    onChange={(e) => setName(e.target.value)}
                    required
                    maxLength={80}
                    autoComplete="name"
                  />
                </label>
                <p>
                  {!emailEnabled &&
                    "Continue without an account. No email or phone number is collected. "}
                  Accepting access does not reserve a shift.
                </p>
                {error && <Alert>{error}</Alert>}
                <div className="action-row">
                  <button className="primary" disabled={busy || !name.trim()}>
                    {emailEnabled
                      ? "Verify and join as guest"
                      : "Continue as guest"}
                  </button>
                  {emailEnabled && (
                    <button
                      type="button"
                      disabled={busy}
                      onClick={() => {
                        setEmail("");
                        setError("");
                      }}
                    >
                      Change email or resend code
                    </button>
                  )}
                </div>
              </form>
            )}
            <p>
              <Link to={`/event-invite/${token}`}>
                Sign in or create an account instead
              </Link>
            </p>
          </>
        )}
      </section>
    </>
  );
}

function GuestReturn({ onOpen }: { onOpen: (key: string) => void }) {
  const [email, setEmail] = useState("");
  const [choices, setChoices] =
    useState<G.GuestChoicesMutation["guestChoices"]>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  async function find(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const verificationCode = String(
      new FormData(e.currentTarget).get("verificationCode"),
    );
    setBusy(true);
    setError("");
    try {
      setChoices(
        (
          await client.request(G.GuestChoicesDocument, {
            email,
            verificationCode,
          })
        ).guestChoices,
      );
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  async function open(ticket: string) {
    setBusy(true);
    setError("");
    const returnKey = randomKey();
    try {
      await client.request(G.ResumeGuestDocument, { ticket, returnKey });
      onOpen(returnKey);
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  return (
    <section className="panel">
      <h2>Find my guest shifts</h2>
      {!email ? (
        <EmailRequest guestInvitation={null} onSent={setEmail} />
      ) : (
        <>
          {choices ? (
            choices.length ? (
              <>
                <p>
                  Choose an event to open it here and end its previous guest
                  session.
                </p>
                {choices.map((c) => (
                  <button
                    key={c.ticket}
                    disabled={busy}
                    onClick={() => open(c.ticket)}
                  >
                    {c.title} · {dateLabel(c.eventDate)} · {c.displayName} ·{" "}
                    {c.reference}
                  </button>
                ))}
              </>
            ) : (
              <p>
                No guest events found. Use your original invitation or private
                return link.
              </p>
            )
          ) : (
            <form onSubmit={find}>
              <EmailCode email={email} />
              <button className="primary" disabled={busy}>
                Find events
              </button>
            </form>
          )}
          {error && <Alert>{error}</Alert>}
          <button
            disabled={busy}
            onClick={() => {
              setEmail("");
              setChoices(undefined);
              setError("");
            }}
          >
            Change email or resend code
          </button>
        </>
      )}
    </section>
  );
}

export function GuestAccess({ emailEnabled }: { emailEnabled: boolean }) {
  const location = useLocation();
  const navigate = useNavigate();
  const [stored, setStored] = useState(remembered);
  const fragment = new URLSearchParams(location.hash.slice(1)).get("key");
  function changeKey(next: string) {
    remember(next);
    setStored(next);
    navigate("/guest", { replace: true });
  }
  useEffect(() => {
    if (fragment !== null) changeKey(fragment);
  }, [fragment]);

  // A different private link must never reuse the previous guest’s data or pending requests.
  const key = fragment ?? stored;
  const eventId = new URLSearchParams(location.search).get("date");
  return (
    <GuestPortal
      emailEnabled={emailEnabled}
      key={key + ":" + eventId}
      eventId={eventId}
      returnKey={key}
      changeKey={changeKey}
    />
  );
}

function GuestPortal({
  eventId,
  emailEnabled,
  returnKey,
  changeKey,
}: {
  emailEnabled: boolean;
  eventId: string | null;
  returnKey: string;
  changeKey: (key: string) => void;
}) {
  const now = useNow();
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState("");
  const [feedback, setFeedback] = useState<SignupFeedback>();
  const cancellation = useRef<HTMLParagraphElement>(null);
  const intents = useRef(
    new Map<string, { requestId: string; payload: string }>(),
  );
  const load = useLoad(
    () =>
      returnKey
        ? client.request(G.GuestPortalDocument, { returnKey, eventId })
        : Promise.resolve(null),
    [returnKey, eventId],
    true,
    !!returnKey && !busy,
  );
  const portal = load.data?.guestPortal;
  useEffect(() => {
    // A refresh can establish that a signup succeeded even when the response was lost.
    for (const item of portal?.signupGuidance ?? []) {
      if (item.registrationId && intents.current.delete(item.shiftId))
        setFeedback({ shiftId: item.shiftId });
    }
  }, [portal]);
  useEffect(() => {
    cancellation.current?.focus({ preventScroll: true });
    cancellation.current?.scrollIntoView({ block: "nearest" });
  }, [error, notice]);

  function refresh() {
    setError("");
    setNotice("");
    setFeedback(undefined);
    load.refresh();
  }

  function open(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const value = String(new FormData(e.currentTarget).get("key")).trim();
    const valid = /^[A-Za-z0-9_-]{43}$/;
    let next = value;
    if (!valid.test(next)) {
      try {
        const url = new URL(value);
        if (url.origin !== window.location.origin || url.pathname !== "/guest")
          throw new Error();
        next = new URLSearchParams(url.hash.slice(1)).get("key") ?? "";
      } catch {
        setError(
          "Enter a private return link for this site, or its return key.",
        );
        return;
      }
    }
    if (!valid.test(next)) {
      setError("Enter a valid private return key.");
      return;
    }
    if (next === returnKey) refresh();
    else changeKey(next);
  }

  const { signup, dialog } = useSignupQuestions(
    portal?.event.jobs,
    book,
    returnKey,
  );
  async function book(shiftId: string, answers: G.AnswerInput[]) {
    setBusy(shiftId);
    setError("");
    setNotice("");
    setFeedback(undefined);
    const payload = JSON.stringify(answers);
    const prior = intents.current.get(shiftId);
    const requestId =
      prior?.payload === payload ? prior.requestId : crypto.randomUUID();
    intents.current.set(shiftId, { requestId, payload });
    try {
      const result = await client.request(G.GuestSignupDocument, {
        answers,
        returnKey,
        shiftId,
        requestId,
      });
      intents.current.delete(shiftId);
      setFeedback(
        result.guestSignup.status === "CONFIRMED"
          ? { shiftId }
          : {
              shiftId,
              error:
                "This earlier signup was cancelled. Choose Sign up again to make a new registration.",
            },
      );
    } catch (error) {
      setFeedback({ shiftId, error: message(error) });
    } finally {
      load.refresh();
      setBusy("");
    }
  }
  async function cancel(id: string, job: string, range: string) {
    if (!confirm("Cancel " + job + " on " + range + " and free your place?"))
      return;
    setBusy(id);
    setError("");
    setNotice("");
    setFeedback(undefined);
    try {
      await client.request(G.GuestCancelDocument, { returnKey, id });
      setNotice("Cancelled · " + job + " · " + range);
    } catch (error) {
      setError(message(error));
    } finally {
      load.refresh();
      setBusy("");
    }
  }

  const clearLink = returnKey && (
    <button onClick={() => changeKey("")}>
      Clear guest link from this tab
    </button>
  );
  if (!returnKey || load.error)
    return (
      <>
        <div className="page-heading">
          <h1>Guest access</h1>
          {clearLink}
        </div>
        {emailEnabled && <GuestReturn onOpen={changeKey} />}
        <section className="panel">
          {emailEnabled && <h2>Have a private return link?</h2>}
          {(error || load.error) && (
            <Alert>
              {error ||
                (load.code === "NOT_FOUND" || load.code === "FORBIDDEN"
                  ? "This guest access is unavailable. Check your saved link or ask the organizer for help."
                  : load.error)}
            </Alert>
          )}
          {returnKey && <MySupplies returnKey={returnKey} />}
          {eventId && <Link to="/guest">Return to my guest event</Link>}
          {returnKey && load.error && (
            <button onClick={refresh}>Try again</button>
          )}
          <form onSubmit={open}>
            <label>
              Private return link or key
              <input
                name="key"
                type="password"
                autoComplete="off"
                maxLength={2000}
                required
              />
            </label>
            <button className="primary">Open guest access</button>
          </form>
          <p className="small muted">
            New to the event? Open the organizer’s invitation. If you lost a
            saved link, ask the organizer to cancel your old booking and invite
            you again.
          </p>
        </section>
      </>
    );
  if (load.loading || !portal) return <Loader />;
  const event = portal.event;
  // Guidance covers every shift without paging through registration history.
  const guidance = new Map(
    portal.signupGuidance.map((item) => [item.shiftId, item]),
  );
  const active = event.jobs
    .flatMap((job) =>
      job.shifts.flatMap((shift) => {
        const id = guidance.get(shift.id)?.registrationId;
        return id && shiftOpen(shift, now)
          ? [{ id, job: job.name, shift }]
          : [];
      }),
    )
    .sort(
      (a, b) => Date.parse(a.shift.startsAt) - Date.parse(b.shift.startsAt),
    );
  return (
    <article className="event-schedule">
      {dialog}
      <header className="schedule-heading">
        <div className="schedule-owner">
          {event.organizationName} · Guest access
        </div>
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
      {event.description && <p className="event-intro">{event.description}</p>}
      <SeriesLinks dates={portal.dates} id={event.id} guest />
      <div className="schedule-path">
        <span className="small muted">Guest · {portal.displayName}</span>
        {clearLink}
      </div>
      <div className="schedule-links">
        <a href="#guest-shifts">
          <ArrowDown size={15} aria-hidden /> View shifts
        </a>
        <details>
          <summary>Event reference</summary>
          <span>{portal.reference}</span>
        </details>
      </div>
      <p className="small muted">
        {portal.emailVerified
          ? "Your private link lasts up to 24 hours. Verify your email again to return after it expires."
          : "Save your private link for another device."}{" "}
        Clearing this tab leaves your bookings and saved link intact.
      </p>
      <details className="guest-calendar">
        <summary>Import a calendar</summary>
        <p>
          Download a one-time copy for Apple Calendar, Google Calendar or
          Outlook.
        </p>
        <div className="action-row">
          {event.canParticipate && (
            <CalendarDownload guestKey={returnKey} eventId={event.id} />
          )}
          <CalendarDownload guestKey={returnKey} />
        </div>
        <p className="small muted">
          The event schedule includes every shift on this date, marked as free
          time. The personal file includes confirmed bookings across dates on
          this link.
        </p>
      </details>
      {event.canParticipate && (
        <Supplies
          key={event.id + String(event.signupOpen)}
          eventId={event.id}
          ended={Date.parse(event.endsAt) <= now}
          returnKey={returnKey}
        />
      )}
      <MySupplies
        returnKey={returnKey}
        excludeEvent={event.canParticipate ? event.id : undefined}
      />
      <h2 id="guest-registrations" tabIndex={-1}>
        My registrations
      </h2>
      {(error || notice) && (
        <p
          ref={cancellation}
          tabIndex={-1}
          className={error ? "alert" : "success"}
          role={error ? "alert" : "status"}
        >
          {error || notice}
        </p>
      )}
      {!active.length && <p className="muted">No upcoming shifts booked.</p>}
      {active.map(({ id, job, shift }) => {
        const range = shiftRange(shift, event.timezone);
        return (
          <article className="registration-card" key={id}>
            <div>
              <span className="badge open">Confirmed</span>
              <div id={"booking-" + id}>
                <h3>{job}</h3>
                <p>{range}</p>
              </div>
            </div>
            <div className="action-row">
              <ShiftCalendar
                id={id}
                guestKey={returnKey}
                title={job + " — " + event.title}
                location={event.location}
                shift={shift}
              />
              <button
                disabled={!!busy || load.refreshing}
                aria-describedby={"booking-" + id}
                onClick={() => cancel(id, job, range)}
              >
                {busy === id ? "Cancelling…" : "Cancel registration"}
              </button>
            </div>
          </article>
        );
      })}
      <div className="schedule-toolbar">
        <h2 id="guest-shifts" tabIndex={-1}>
          Shifts
        </h2>
        <button
          className="refresh-event"
          onClick={refresh}
          disabled={load.refreshing || !!busy}
          aria-label="Refresh availability"
          title="Refresh availability"
        >
          <RefreshCw size={16} aria-hidden />
          <span>{load.refreshing ? "Updating…" : "Refresh"}</span>
        </button>
      </div>
      <VolunteerSchedule
        event={event}
        guidance={portal.signupGuidance}
        now={now}
        busy={busy}
        refreshing={load.refreshing}
        feedback={feedback}
        onSignup={signup}
        onCancel={cancel}
        guest
      />
    </article>
  );
}
