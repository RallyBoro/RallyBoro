import { useEffect, useRef, useState, type FormEvent } from "react";
import { Link, useLocation, useNavigate, useParams } from "react-router-dom";
import { client, message } from "../api";
import * as G from "../generated";
import { Alert, dateLabel, Loader, localDate, useLoad } from "../ui";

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
}: {
  viewer?: G.ViewerQuery["viewer"];
}) {
  const { token = "" } = useParams();
  const navigate = useNavigate();
  const load = useLoad(
    () => client.request(G.GuestInvitationDocument, { token }),
    [token],
  );
  const [name, setName] = useState("");
  const [key, setKey] = useState("");
  const [saved, setSaved] = useState(false);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  function prepare(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setKey(randomKey());
    setSaved(false);
    setError("");
  }
  async function accept() {
    if (!saved || !key) return;
    setBusy(true);
    setError("");
    remember(key);
    try {
      await client.request(G.BeginGuestParticipationDocument, {
        token,
        displayName: name,
        returnKey: key,
      });
      navigate(`/guest#key=${key}`, { replace: true });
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
        <Link to="/guest">Open guest access with your private return link</Link>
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
        <p>{invitation.description}</p>
        <p>
          {invitation.signupOpen
            ? "Signup is open."
            : "Signup is currently closed."}
        </p>
        {invitation.reusable && !key && (
          <p>
            Already joined as a guest?{" "}
            <Link to="/guest">Open your private return link</Link> to manage
            your shifts. Joining again creates a separate guest.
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
              registrations for this event. It is shown now so you can save it
              before accepting.
            </p>
            <label>
              Private return link
              <input
                readOnly
                value={returnLink(key)}
                onFocus={(e) => e.currentTarget.select()}
              />
            </label>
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
              onClick={accept}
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
            <form onSubmit={prepare}>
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
                Continue without an account. No email or phone number is
                collected. Accepting access does not reserve a shift.
              </p>
              <button className="primary" disabled={!name.trim()}>
                Continue as guest
              </button>
            </form>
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

export function GuestAccess() {
  const location = useLocation(),
    navigate = useNavigate();
  const [key, setKey] = useState(
    () =>
      new URLSearchParams(location.hash.slice(1)).get("key") ?? remembered(),
  );
  const [offset, setOffset] = useState(0),
    [error, setError] = useState(""),
    [notice, setNotice] = useState(""),
    [busy, setBusy] = useState("");
  const intents = useRef(new Map<string, string>());
  const load = useLoad(
    () =>
      key
        ? client.request(G.GuestPortalDocument, { returnKey: key, offset })
        : Promise.resolve(null),
    [key, offset],
  );
  useEffect(() => {
    if (!location.hash) return;
    const next = new URLSearchParams(location.hash.slice(1)).get("key") ?? "";
    load.refresh();
    setKey(next);
    remember(next);
    setOffset(0);
    navigate("/guest", { replace: true });
  }, [location.hash]);
  useEffect(() => {
    intents.current.clear();
  }, [key]);
  useEffect(() => {
    for (const guidance of load.data?.guestPortal.signupGuidance ?? []) {
      if (guidance.registrationId) intents.current.delete(guidance.shiftId);
    }
  }, [load.data]);
  function open(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    const value = String(f.get("key")).trim();
    let next = value;
    if (!/^[A-Za-z0-9_-]{43}$/.test(next)) {
      try {
        const url = new URL(value);
        if (url.origin !== window.location.origin || url.pathname !== "/guest")
          throw new Error();
        next = new URLSearchParams(url.hash.slice(1)).get("key") ?? "";
      } catch {
        setError(
          "Enter a private return link for this deployment, or its return key.",
        );
        return;
      }
    }
    if (!/^[A-Za-z0-9_-]{43}$/.test(next)) {
      setError("Enter a valid private return key.");
      return;
    }
    load.refresh();
    setKey(next);
    remember(next);
    setOffset(0);
    setError("");
    setNotice("");
  }
  function forget() {
    remember("");
    setKey("");
    setError("");
    setNotice("");
    intents.current.clear();
    navigate("/guest", { replace: true });
  }
  async function signup(shiftId: string) {
    setBusy(shiftId);
    setError("");
    setNotice("");
    const requestId = intents.current.get(shiftId) ?? crypto.randomUUID();
    intents.current.set(shiftId, requestId);
    try {
      const result = await client.request(G.GuestSignupDocument, {
        returnKey: key,
        shiftId,
        requestId,
      });
      intents.current.delete(shiftId);
      if (result.guestSignup.status === "CONFIRMED") {
        setNotice(
          "You’re confirmed. Keep your private return link to manage this registration.",
        );
      } else {
        setError(
          "This earlier signup was cancelled. Choose Sign up again to make a new registration.",
        );
      }
    } catch (error) {
      setError(message(error));
    } finally {
      load.refresh();
      setBusy("");
    }
  }
  async function cancel(id: string) {
    if (!confirm("Cancel this registration and free your place?")) return;
    setBusy(id);
    setError("");
    setNotice("");
    try {
      await client.request(G.GuestCancelDocument, { returnKey: key, id });
      setNotice("Registration cancelled.");
    } catch (error) {
      setError(message(error));
    } finally {
      load.refresh();
      setBusy("");
    }
  }
  const portal = load.data?.guestPortal;
  return (
    <>
      <div className="page-heading">
        <h1>Guest access</h1>
        {key && <button onClick={forget}>Forget guest access</button>}
      </div>
      {!key || load.error ? (
        <section className="panel">
          {(error || load.error) && (
            <Alert>
              {error ||
                (load.code === "NOT_FOUND" || load.code === "FORBIDDEN"
                  ? "This guest access is unavailable. Check your saved link or ask the organizer for help."
                  : load.error)}
            </Alert>
          )}
          {key && load.error && (
            <button onClick={load.refresh}>Try again</button>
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
            There is no recovery by name. If the key is lost, the organizer can
            cancel the old booking and send a new invitation.
          </p>
        </section>
      ) : load.loading ? (
        <Loader />
      ) : (
        portal && (
          <>
            <p className="small muted">
              Guest: {portal.displayName}. Keep your private return link for
              another tab or device. Choose Forget guest access on shared
              devices.
            </p>
            <section className="panel">
              <h2>{portal.event.title}</h2>
              <p>{portal.event.organizationName}</p>
              <p>
                {dateLabel(portal.event.eventDate)} · {portal.event.timezone}
              </p>
              <p>{portal.event.location || "Location to be confirmed"}</p>
              <p>{portal.event.description}</p>
            </section>
            {error && <Alert>{error}</Alert>}
            {notice && (
              <p className="success" role="status">
                {notice}
              </p>
            )}
            {!portal.event.canParticipate && (
              <p className="info">
                You cannot make a new signup for this event. You can still
                manage your existing registrations.
              </p>
            )}
            {!portal.event.signupOpen && (
              <p className="info">Volunteer signup is closed.</p>
            )}
            <div className="section-heading">
              <h2>Shifts</h2>
              <button onClick={load.refresh}>Refresh availability</button>
            </div>
            {portal.event.jobs.map((job) => (
              <section className="panel" key={job.id}>
                <h3>{job.name}</h3>
                <p>{job.description}</p>
                {job.eligibility && <p>Eligibility: {job.eligibility}</p>}
                {job.shifts.map((shift) => {
                  const guidance = portal.signupGuidance.find(
                    (g) => g.shiftId === shift.id,
                  );
                  const registered = !!guidance?.registrationId;
                  return (
                    <div className="shift-row" key={shift.id}>
                      <div>
                        <strong>
                          {localDate(shift.startsAt, portal.event.timezone)} –{" "}
                          {localDate(shift.endsAt, portal.event.timezone)}
                        </strong>
                        <span>
                          {shift.remaining} of {shift.capacity} places available
                        </span>
                      </div>
                      <button
                        disabled={
                          !!busy ||
                          !portal.event.canParticipate ||
                          !portal.event.signupOpen ||
                          registered ||
                          !!guidance?.conflict ||
                          !shift.remaining
                        }
                        onClick={() => signup(shift.id)}
                      >
                        {registered
                          ? "Registered"
                          : guidance?.conflict
                            ? "Time conflict"
                            : !shift.remaining
                              ? "Full"
                              : "Sign up"}
                      </button>
                    </div>
                  );
                })}
              </section>
            ))}
            <h2>My registrations</h2>
            {!portal.registrations.length && <p>No registrations yet.</p>}
            {portal.registrations.map((registration) => (
              <article className="registration-card" key={registration.id}>
                <div>
                  <span
                    className={`badge ${registration.status === "CONFIRMED" ? "open" : "closed"}`}
                  >
                    {registration.status === "CONFIRMED"
                      ? "Confirmed"
                      : "Cancelled"}
                  </span>
                  <h3>
                    {
                      portal.event.jobs.find(
                        (j) => j.id === registration.shift.jobId,
                      )?.name
                    }
                  </h3>
                  <p>
                    {localDate(
                      registration.shift.startsAt,
                      portal.event.timezone,
                    )}
                  </p>
                </div>
                {registration.status === "CONFIRMED" && (
                  <button
                    disabled={!!busy}
                    onClick={() => cancel(registration.id)}
                  >
                    Cancel registration
                  </button>
                )}
              </article>
            ))}
            <div className="pagination">
              <button
                disabled={!offset}
                onClick={() => setOffset(Math.max(0, offset - 25))}
              >
                Previous registrations
              </button>
              <button
                disabled={portal.registrations.length < 25}
                onClick={() => setOffset(offset + 25)}
              >
                Next registrations
              </button>
            </div>
          </>
        )
      )}
    </>
  );
}
