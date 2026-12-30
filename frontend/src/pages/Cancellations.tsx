import { useState } from "react";
import { client, message } from "../api";
import * as G from "../generated";
import { Alert, dateLabel, Loader, useLoad } from "../ui";
import { PlanningDialog } from "./PlanningDialog";

function count(value: number, noun: string) {
  return value + " " + noun + (value === 1 ? "" : "s");
}

type Target = { event: G.EventFieldsFragment; shift?: { id: string; label: string }; changed: () => void };
export function CancelSchedule(props: Target) {
  const [show, setShow] = useState(false);
  const [notice, setNotice] = useState("");
  const label = props.shift ? "Cancel shift" : "Cancel event";
  return (
    <>
      <button type="button" onClick={() => setShow(true)}>
        {label}
      </button>
      {show && (
        <PlanningDialog title={label} close={() => setShow(false)}>
          <CancellationForm
            {...props}
            done={(count) => {
              setShow(false);
              setNotice(count ? "Cancelled. Credits returned: " + count : "Cancellation recorded.");
              props.changed();
            }}
          />
        </PlanningDialog>
      )}
      {notice && <p role="status">{notice}</p>}
    </>
  );
}

function CancellationForm({ event, shift, done }: Target & { done: (credits: number) => void }) {
  const dates = useLoad(
    async () =>
      shift ? [] : (await client.request(G.CancellationDatesDocument, { eventId: event.id })).cancellationDates,
    [event.id, shift?.id],
  );
  const [selected, setSelected] = useState([event.id]);
  const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [checked, setChecked] = useState(false);
  const choices = dates.data ?? [];
  const selection = { eventIds: selected, shiftId: shift?.id ?? null };
  const preview = useLoad(
    async () =>
      selected.length ? (await client.request(G.CancellationPreviewDocument, { selection })).cancellationPreview : null,
    [selected, shift?.id],
  );
  const impact = preview.data;
  function choose(ids: string[]) {
    setChecked(false);
    setSelected(ids);
    setError("");
  }
  async function submit() {
    if (!impact || busy) {
      return;
    }
    setBusy(true);
    try {
      const result = await client.request(G.CancelScheduleDocument, {
        selection,
        reason: reason.trim() || null,
        version: impact.version,
      });
      done(result.cancelSchedule.credits);
    } catch (e) {
      setError(message(e));
      setChecked(false);
      preview.refresh();
      dates.refresh();
    } finally {
      setBusy(false);
    }
  }
  return (
    <fieldset disabled={busy} className="cancel-form">
      <legend>
        {event.title} · {dateLabel(event.eventDate)}
      </legend>
      {shift && <p>{shift.label}</p>}
      {dates.error && <Alert>{dates.error}</Alert>}
      {choices.length > 1 && (
        <>
          <div className="action-row">
            <button onClick={() => choose([event.id])}>This event only</button>
            <button onClick={() => choose(choices.filter((d) => d.date >= event.eventDate).map((d) => d.id))}>
              This and following
            </button>
            <button onClick={() => choose(choices.map((d) => d.id))}>All remaining</button>
            <button onClick={() => choose([])}>Clear selection</button>
          </div>
          <div className="cancel-dates">
            {choices.map((d) => (
              <label key={d.id} className="check">
                <input
                  type="checkbox"
                  checked={selected.includes(d.id)}
                  onChange={(e) =>
                    choose(e.target.checked ? [...selected, d.id] : selected.filter((id) => id !== d.id))
                  }
                />
                <span>
                  {dateLabel(d.date)} · {d.title}
                  <br />
                  <small>
                    {d.registrations} confirmed · {d.supplies} supply commitments
                  </small>
                </span>
              </label>
            ))}
          </div>
        </>
      )}
      <label>
        Reason (optional)
        <textarea maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} />
        <small>
          Shared with affected participants, including in cancellation emails. Plain text, up to 500 characters.
        </small>
      </label>
      {preview.loading ? (
        <Loader />
      ) : preview.error ? (
        <Alert>{preview.error}</Alert>
      ) : impact ? (
        <section aria-live="polite">
          <h3>Cancellation impact</h3>
          <p>
            {count(selected.length, "date")} · {count(impact.shifts, "shift")} · {impact.registrations} confirmed ·{" "}
            {count(impact.supplies, "supply commitment")}
          </p>
          <p>
            {impact.pending} pending · {impact.waiting} waitlisted
          </p>
          <p>
            {count(impact.participants, "committed participant")} · {impact.emails} eligible for email ·{" "}
            {impact.participants - impact.emails} unreachable by email
          </p>
          {impact.credits > 0 && <p>Credits returned on cancellation · {impact.credits}</p>}
          <strong>This action cannot be undone.</strong>
          {selected.length > 1 && (
            <label className="check">
              <input type="checkbox" checked={checked} onChange={(e) => setChecked(e.target.checked)} />
              Cancel all selected dates ·{" "}
              {choices
                .filter((d) => selected.includes(d.id))
                .map((d) => dateLabel(d.date))
                .join(", ")}
            </label>
          )}
        </section>
      ) : (
        <p>Select a date.</p>
      )}
      {error && <Alert>{error}</Alert>}
      <button
        disabled={preview.loading || !impact || !!dates.error || dates.loading || (selected.length > 1 && !checked)}
        onClick={() => void submit()}
      >
        {busy ? "Cancelling…" : "Confirm cancellation"}
      </button>
    </fieldset>
  );
}

export function CancellationInbox({
  returnKey,
  preferences = false,
  version,
}: {
  returnKey?: string;
  preferences?: boolean;
  version?: unknown;
}) {
  const [page, setPage] = useState(0);
  const [email, setEmail] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const load = useLoad(
    async () => (await client.request(G.CancellationInboxDocument, { returnKey, page })).cancellationInbox,
    [returnKey, page, version],
  );
  const data = load.data;
  async function save(subscribed: boolean) {
    setBusy(true);
    setError("");
    try {
      await client.request(G.SetCancellationEmailDocument, {
        subscribed,
        guestEmail: subscribed && returnKey ? email : null,
        returnKey,
      });
      setEmail("");
      load.refresh();
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  if (load.error) {
    return <Alert>{load.error}</Alert>;
  }
  if (!data) {
    return null;
  }
  return (
    <>
      {preferences && data.available && (
        <section className="panel">
          <h2>Cancellation and schedule change notifications</h2>
          {returnKey && !data.subscribed && (
            <label>
              Reenter your verified guest email
              <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} />
            </label>
          )}
          <label className="check">
            <input
              disabled={busy || !!(returnKey && !data.subscribed && !email.trim())}
              type="checkbox"
              checked={data.subscribed}
              onChange={(e) => void save(e.target.checked)}
            />
            Email me if an event or shift I’ve committed to is cancelled, rescheduled or moved to another location.
          </label>
          {error && <Alert>{error}</Alert>}
        </section>
      )}
      {(!preferences || returnKey) && (page > 0 || data.notices.length > 0) && (
        <section className="panel">
          <h2>Cancellations and schedule changes</h2>
          {data.notices.map((n) => (
            <article key={n.id} className="cancellation-notice">
              <small>{new Date(n.createdAt).toLocaleString()}</small>
              <p>{n.details}</p>
              {n.reason && (
                <p>
                  <strong>Organizer’s message</strong> {n.reason}
                </p>
              )}
            </article>
          ))}
          <div className="action-row">
            {page > 0 && <button onClick={() => setPage(page - 1)}>Newer notices</button>}
            {data.notices.length === 20 && <button onClick={() => setPage(page + 1)}>Older notices</button>}
          </div>
        </section>
      )}
    </>
  );
}
