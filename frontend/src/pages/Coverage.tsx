import { useEffect, useRef, useState, type FormEvent } from "react";
import { Link } from "react-router-dom";
import { UserPlus } from "lucide-react";
import { client, message } from "../api";
import {
  Alert,
  availability,
  count,
  useLoad,
  shiftRange,
  shiftOpen,
  useBookingRequests,
} from "../ui";
import * as G from "../generated";

type Assignment = G.CoverageQuery["coverage"][number];
// Both queries ask for one extra item so a full last page doesn't offer Next.
const pageSize = 50;
function Pager({
  label,
  offset,
  size,
  change,
}: {
  label: string;
  offset: number;
  size: number;
  change: (target: number) => void;
}) {
  if (offset === 0 && size <= pageSize) return null;
  return (
    <div className="pagination">
      <button
        type="button"
        disabled={offset === 0}
        onClick={() => change(offset - pageSize)}
      >
        Previous {label}
      </button>
      <span>Page {offset / pageSize + 1}</span>
      <button
        type="button"
        disabled={size <= pageSize || offset >= 10000}
        onClick={() => change(offset + pageSize)}
      >
        Next {label}
      </button>
    </div>
  );
}

export function Coverage({
  event,
  now,
  refreshing,
  onChanged,
  submit,
}: {
  event: G.EventFieldsFragment;
  now: number;
  refreshing?: boolean;
  onChanged: () => void;
  submit: ReturnType<typeof useBookingRequests>;
}) {
  const [offset, setOffset] = useState(0);
  const [personOffset, setPersonOffset] = useState(0);
  const roster = useLoad(
    () => client.request(G.CoverageDocument, { eventId: event.id, offset }),
    [event.id, offset],
    true,
  );
  const people = useLoad(
    () =>
      client.request(G.AssignmentCandidatesDocument, {
        eventId: event.id,
        offset: personOffset,
      }),
    [event.id, personOffset],
    true,
  );
  // Keep both pages and the form mounted while the event snapshot is replaced.
  const previous = useRef(event);
  useEffect(() => {
    if (previous.current !== event) {
      previous.current = event;
      roster.refresh();
      people.refresh();
    }
  }, [event]);

  const personSelect = useRef<HTMLSelectElement>(null);
  const [personId, setPersonId] = useState("");
  const [shiftId, setShiftId] = useState("");
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(false);
  const { shifts, active, openings, open } = availability(event, now);
  const filled = shifts.reduce((total, s) => total + s.filled, 0);
  const capacity = shifts.reduce((total, s) => total + s.capacity, 0);
  const participants = people.data?.assignmentCandidates ?? [];
  const candidates = participants.slice(0, pageSize);
  const person = candidates.find((p) => p.id === personId);
  const assignments = roster.data?.coverage ?? [];
  const grouped = new Map<string, Assignment[]>();
  for (const row of assignments.slice(0, pageSize)) {
    const id = row.shift.id;
    const group = grouped.get(id);
    if (group) group.push(row);
    else grouped.set(id, [row]);
  }
  const slots = event.jobs.flatMap((job) =>
    job.shifts.map((shift) => ({
      shift,
      job: job.name,
      eligibility: job.eligibility,
      range: shiftRange(shift, event.timezone),
      ended: !shiftOpen(shift, now),
    })),
  );
  const available = slots.filter((s) => !s.ended && s.shift.remaining > 0);
  const ordered = [
    ...available,
    ...slots.filter((s) => !s.ended && !s.shift.remaining),
    ...slots.filter((s) => s.ended),
  ];
  const selected = available.find((s) => s.shift.id === shiftId);
  const updating = busy || refreshing || roster.refreshing || people.refreshing;

  function clearFeedback() {
    setNotice("");
    setError("");
  }

  async function assign(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!selected || !open || !person) return;
    setBusy(true);
    clearFeedback();
    try {
      const result = await submit(shiftId + ":" + personId, (requestId) =>
        client.request(G.AssignDocument, {
          shiftId,
          userId: personId,
          requestId,
        }),
      );
      if (result.assignVolunteer.status === "CANCELLED")
        setError(
          "The earlier assignment was cancelled. Assign again to make a new booking.",
        );
      else {
        setNotice(
          `${person.displayName} assigned to ${selected.job} · ${selected.range}.`,
        );
        setPersonId("");
        setShiftId("");
      }
      onChanged();
    } catch (error) {
      setError(message(error));
    } finally {
      setBusy(false);
    }
  }

  async function remove(row: Assignment, shift: string) {
    if (
      !confirm(
        `Remove ${row.participantName} (${row.reference}) from ${shift}?`,
      )
    )
      return;
    setBusy(true);
    clearFeedback();
    try {
      await client.request(G.RemoveDocument, { id: row.id });
      setNotice(`Removed ${row.participantName} from ${shift}.`);
      if (offset && assignments.length === 1) setOffset(offset - pageSize);
      onChanged();
    } catch (error) {
      setError(message(error));
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="coverage" aria-label="Organizer coverage">
      <div className="coverage-summary">
        <h2>Organizer coverage</h2>
        <div className="stats">
          <strong>
            {filled}/{capacity} filled
          </strong>
          {active.length > 0 && (
            <span>{count(openings, "place")} unfilled on remaining shifts</span>
          )}
        </div>
      </div>
      {!shifts.length ? (
        <Link className="button" to={`/events/${event.id}/edit`}>
          Add a shift
        </Link>
      ) : (
        <>
          {active.length > 0 && !event.signupOpen && (
            <p className="info">
              Signup is closed.{" "}
              <Link to={`/events/${event.id}/edit`}>Edit the event</Link> to
              open signup and assign volunteers.
            </p>
          )}
          {open && (
            <form
              className="assign-form"
              onSubmit={assign}
              onChange={clearFeedback}
            >
              <label>
                Shift
                <select
                  name="shift"
                  value={selected?.shift.id ?? ""}
                  onChange={(e) => setShiftId(e.target.value)}
                  required
                  disabled={updating}
                >
                  <option value="">Choose a shift</option>
                  {available.map(({ job, range, shift }) => (
                    <option key={shift.id} value={shift.id}>
                      {job} · {range} · {shift.remaining} open
                    </option>
                  ))}
                </select>
              </label>
              <label>
                Volunteer
                <select
                  ref={personSelect}
                  name="person"
                  value={person?.id ?? ""}
                  onChange={(e) => setPersonId(e.target.value)}
                  required
                  disabled={updating || people.loading || !!people.error}
                >
                  <option value="">
                    {people.loading
                      ? "Loading volunteers…"
                      : "Choose a volunteer"}
                  </option>
                  {candidates.map((p) => (
                    <option key={p.id} value={p.id}>
                      {p.displayName}
                      {p.guest ? " (Guest)" : ""} · {p.reference}
                    </option>
                  ))}
                </select>
              </label>
              <button
                className="primary"
                disabled={updating || !person || !selected}
              >
                Assign volunteer
              </button>
              {selected && (
                <div className="assignment-summary" aria-live="polite">
                  <strong>{selected.job}</strong> · {selected.range}
                  {person && (
                    <>
                      {" "}
                      · {person.displayName} ({person.reference})
                    </>
                  )}
                  {selected.eligibility && (
                    <div>Please note · {selected.eligibility}</div>
                  )}
                </div>
              )}
              <Pager
                label="people"
                offset={personOffset}
                size={participants.length}
                change={(target) => {
                  clearFeedback();
                  setPersonId("");
                  setPersonOffset(target);
                }}
              />
            </form>
          )}
          {error && <Alert>{error}</Alert>}
          {notice && (
            <p className="success" role="status">
              {notice}
            </p>
          )}
          {people.error && (
            <Alert>
              Could not load volunteers. Refresh availability to try again.{" "}
              {people.error}
            </Alert>
          )}
          {roster.error && (
            <Alert>
              Could not load assignments. Refresh availability to try again.{" "}
              {roster.error}
            </Alert>
          )}
          {roster.loading ? (
            <p role="status">Loading assignments…</p>
          ) : (
            roster.data && (
              <>
                {!filled && !assignments.length && (
                  <p className="muted">No confirmed assignments yet.</p>
                )}
                {(offset > 0 || assignments.length > pageSize) && (
                  <p className="muted">
                    Showing names on this page only. Counts include all
                    assignments.
                  </p>
                )}
                <Pager
                  label="assignments"
                  offset={offset}
                  size={assignments.length}
                  change={setOffset}
                />
                <div className="coverage-slots">
                  {ordered.map(({ job, shift, range, ended }) => (
                    <section key={shift.id} className="coverage-slot">
                      <header>
                        <div>
                          <h3>{job}</h3>
                          <span className="muted">{range}</span>
                        </div>
                        <span>
                          {ended && "Ended · "}
                          {shift.filled}/{shift.capacity} filled
                        </span>
                        {!ended && !!shift.remaining && open && (
                          <button
                            type="button"
                            aria-label={`Assign to ${job}, ${range}`}
                            disabled={
                              updating || people.loading || !!people.error
                            }
                            onClick={() => {
                              setShiftId(shift.id);
                              clearFeedback();
                              personSelect.current?.focus();
                            }}
                          >
                            <UserPlus size={16} aria-hidden /> Assign
                          </button>
                        )}
                      </header>
                      {grouped.get(shift.id)?.map((row) => (
                        <div className="shift-row" key={row.id}>
                          <div>
                            {row.participantName}{" "}
                            <small className="muted">· {row.reference}</small>
                          </div>
                          <button
                            disabled={updating}
                            onClick={() => remove(row, job + " · " + range)}
                            aria-label={`Remove assignment for ${row.participantName} · ${job}, ${range}`}
                          >
                            Remove
                          </button>
                        </div>
                      ))}
                    </section>
                  ))}
                </div>
              </>
            )
          )}
        </>
      )}
    </section>
  );
}
