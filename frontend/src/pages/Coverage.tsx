import { useState, type FormEvent } from "react";
import { client, message } from "../api";
import {
  Alert,
  useLoad,
  Loader,
  LoadError,
  shiftRange,
  useBookingRequests,
} from "../ui";
import * as G from "../generated";
export function Coverage({
  event,
  onChanged,
  submit,
  onCancelled,
}: {
  event: G.EventFieldsFragment;
  onChanged: () => void;
  submit: ReturnType<typeof useBookingRequests>;
  onCancelled: () => void;
}) {
  const [offset, setOffset] = useState(0);
  const load = useLoad(
    () => client.request(G.CoverageDocument, { eventId: event.id, offset }),
    [event.id, offset, event.revision],
  );
  const people = useLoad(
    () =>
      client.request(G.AssignmentCandidatesDocument, {
        eventId: event.id,
      }),
    [event.id],
  );
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  async function assign(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const data = new FormData(e.currentTarget);
    setBusy(true);
    setError("");
    try {
      const shiftId = String(data.get("shift")),
        userId = String(data.get("person"));
      const result = await submit(shiftId + ":" + userId, (requestId) =>
        client.request(G.AssignDocument, { shiftId, userId, requestId }),
      );
      if (result.assignVolunteer.status === "CANCELLED") onCancelled();
      else onChanged();
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  async function remove(id: string, reference: string) {
    if (!confirm(`Remove the assignment for ${reference}?`)) return;
    setBusy(true);
    try {
      await client.request(G.RemoveDocument, { id });
      onChanged();
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  return (
    <section className="coverage">
      <div className="section-heading">
        <h2>Organizer coverage</h2>
        <button onClick={load.refresh}>Refresh coverage</button>
      </div>
      {error && <Alert>{error}</Alert>}
      {load.loading ? (
        <Loader />
      ) : load.error ? (
        <LoadError error={load.error} retry={load.refresh} />
      ) : (
        <>
          {load.data?.coverage.length === 0 ? (
            <p className="muted">No confirmed assignments yet.</p>
          ) : (
            load.data?.coverage.map((r) => (
              <div className="shift-row" key={r.id}>
                <div>
                  <strong>{r.participantName}</strong> · {r.reference}
                  <span>
                    {r.booked.jobName} ·{" "}
                    {shiftRange(r.booked, r.booked.timezone)}
                  </span>
                </div>
                <button
                  disabled={busy}
                  onClick={() => remove(r.id, r.reference)}
                >
                  Remove assignment
                </button>
              </div>
            ))
          )}
          <div className="pagination">
            <button
              disabled={!offset}
              onClick={() => setOffset(Math.max(0, offset - 50))}
            >
              Previous assignments
            </button>
            <button
              disabled={(load.data?.coverage.length ?? 0) < 50}
              onClick={() => setOffset(offset + 50)}
            >
              Next assignments
            </button>
          </div>
        </>
      )}
      {people.error && <Alert>{people.error}</Alert>}
      <form className="assign-form" onSubmit={assign}>
        <h3>Assign a volunteer</h3>
        <label>
          Volunteer
          <select name="person" required>
            <option value="">Choose a participant</option>
            {people.data?.assignmentCandidates.map((p) => (
              <option key={p.id} value={p.id}>
                {p.displayName}
                {p.guest ? " (Guest)" : ""} · {p.reference}
              </option>
            ))}
          </select>
        </label>
        <label>
          Shift
          <select name="shift" required>
            <option value="">Choose a shift</option>
            {event.jobs.flatMap((j) =>
              j.shifts.map((s) => (
                <option key={s.id} value={s.id}>
                  {j.name} · {shiftRange(s, event.timezone)}
                </option>
              )),
            )}
          </select>
        </label>
        <button disabled={busy || !event.signupOpen || people.loading}>
          Assign volunteer
        </button>
        <p className="small muted">
          Assignments follow the same capacity and overlap rules as signup.
        </p>
      </form>
    </section>
  );
}
