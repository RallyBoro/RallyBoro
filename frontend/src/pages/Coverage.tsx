import { GuestPicker, type GuestChoice } from "./ManagedGuests";
import { AnswerField, readAnswers } from "./Questions";
import { PrintEvent } from "./PrintEvent";
import { AdjustStaffing } from "./StaffingAdjustments";
import { CancelSchedule } from "./Cancellations";
import { Apply, Counts, queued, Review } from "./ShiftQueue";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { Link } from "react-router-dom";
import { UserPlus } from "lucide-react";
import { client, message } from "../api";
import { useSession, type useBookingRequests, Alert, availability, count, useLoad, shiftRange, shiftOpen } from "../ui";
import { SharedContact } from "./Contacts";
import { shiftStatus, type SignupFeedback } from "./VolunteerSchedule";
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
  if (offset === 0 && size <= pageSize) {
    return null;
  }
  return (
    <div className="pagination">
      <button type="button" disabled={offset === 0} onClick={() => change(offset - pageSize)}>
        Previous {label}
      </button>
      <span>Page {offset / pageSize + 1}</span>
      <button type="button" disabled={size <= pageSize || offset >= 10000} onClick={() => change(offset + pageSize)}>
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
  guidance,
  feedback,
  onSignup,
  onCancel,
}: {
  event: G.EventFieldsFragment;
  now: number;
  refreshing?: boolean;
  onChanged: () => void;
  guidance: Map<string, G.EventQuery["signupGuidance"][number]>;
  feedback?: SignupFeedback;
  onSignup: (id: string) => void;
  onCancel: (id: string, job: string, range: string) => void;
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
  const refreshRoster = roster.refresh;
  const refreshPeople = people.refresh;
  useEffect(() => {
    if (previous.current !== event) {
      previous.current = event;
      refreshRoster();
      refreshPeople();
    }
  }, [event, refreshRoster, refreshPeople]);

  const personSelect = useRef<HTMLSelectElement>(null);
  const { managedGuestsEnabled } = useSession();
  const [choice, setChoice] = useState<GuestChoice>();
  const [personId, setPersonId] = useState("");
  const [shiftId, setShiftId] = useState("");
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(false);
  const { shifts, active, openings, open } = availability(event, now);
  const filled = shifts.reduce((total, s) => total + s.filled, 0);
  const capacity = shifts.reduce((total, s) => total + (s.cancelled ? 0 : s.capacity), 0);
  const participants = people.data?.assignmentCandidates ?? [];
  const candidates = participants.slice(0, pageSize).filter((p) => managedGuestsEnabled || !p.managed);
  const byName = managedGuestsEnabled && personId === "new";
  const person = byName ? choice?.person : candidates.find((p) => p.id === personId);
  const displayName = byName ? choice?.name : person?.displayName;
  const assignments = roster.data?.coverage ?? [];
  const grouped = new Map<string, Assignment[]>();
  for (const row of assignments.slice(0, pageSize)) {
    const id = row.shift.id;
    const group = grouped.get(id);
    if (group) {
      group.push(row);
    } else {
      grouped.set(id, [row]);
    }
  }
  const slots = event.jobs.flatMap((job) =>
    job.shifts.map((shift) => ({
      shift,
      job: job.name,
      questions: [...(job.questions ?? []), ...(shift.questions ?? [])],
      eligibility: job.eligibility,
      description: job.description,
      status: shiftStatus(event, shift, guidance.get(shift.id), now),
      own: guidance.get(shift.id)?.registrationId,
      range: shiftRange(shift, event.timezone),
      ended: !active.includes(shift),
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
    if (!selected || !open || !displayName) {
      return;
    }
    const answers = readAnswers(new FormData(e.currentTarget), selected.questions);
    setBusy(true);
    clearFeedback();
    try {
      const cancelled = await submit(JSON.stringify([shiftId, person?.id, displayName, answers]), async (requestId) => {
        if (person) {
          const result = await client.request(G.AssignDocument, { shiftId, userId: person.id, requestId, answers });
          return result.assignVolunteer.status === "CANCELLED";
        }
        await client.request(G.AssignManagedGuestDocument, {
          input: {
            eventId: event.id,
            shiftId,
            requestId,
            name: displayName,
            answers,
            guestId: null,
            supply: null,
            quantity: null,
          },
        });
        return false;
      });
      if (cancelled) {
        setError("The earlier assignment was cancelled. Assign again to make a new booking.");
      } else {
        setChoice(undefined);
        setNotice(`${displayName} assigned to ${selected.job} · ${selected.range}.`);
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
    if (!confirm(`Remove ${row.participantName} (${row.reference}) from ${shift}?`)) {
      return;
    }
    setBusy(true);
    clearFeedback();
    try {
      await client.request(G.RemoveDocument, { id: row.id });
      setNotice(`Removed ${row.participantName} from ${shift}.`);
      if (offset && assignments.length === 1) {
        setOffset(offset - pageSize);
      }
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
        {!event.cancelled && <PrintEvent eventId={event.id} />}
        <div className="stats">
          <strong>
            {filled}/{capacity} filled
          </strong>
          {active.length > 0 && <span>{count(openings, "place")} unfilled on remaining shifts</span>}
        </div>
      </div>
      {!shifts.length ? (
        <Link className="button" to={`/events/${event.id}/edit`}>
          Add a shift
        </Link>
      ) : (
        <>
          {active.length > 0 && !event.signupOpen && (
            <p className="info">Open signups to volunteer or assign people to shifts.</p>
          )}
          {open && (
            <form className="assign-form" onSubmit={assign} onChange={clearFeedback}>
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
                  value={byName ? "new" : (person?.id ?? "")}
                  onChange={(e) => {
                    setChoice(undefined);
                    setPersonId(e.target.value);
                  }}
                  required
                  disabled={updating || people.loading || !!people.error}
                >
                  <option value="">{people.loading ? "Loading volunteers…" : "Choose a volunteer"}</option>
                  {managedGuestsEnabled && <option value="new">Add by name</option>}
                  {candidates.map((p) => (
                    <option key={p.id} value={p.id}>
                      {p.displayName}
                      {p.managed ? " (Managed guest)" : p.guest ? " (Guest)" : ""} · {p.reference}
                    </option>
                  ))}
                </select>
              </label>
              {byName && <GuestPicker eventId={event.id} choose={setChoice} />}
              {selected && displayName && selected.questions.length > 0 && (
                <details key={JSON.stringify([shiftId, person?.id, displayName])} className="assignment-summary">
                  <summary>Optional signup answers</summary>
                  <p>Enter only answers this volunteer provided. Leave the others blank.</p>
                  {selected.questions.map((q) => (
                    <AnswerField key={q.id} q={q} values={[]} />
                  ))}
                </details>
              )}
              <button className="primary" disabled={updating || !displayName || !selected}>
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
                  {selected.eligibility && <div>Please note · {selected.eligibility}</div>}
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
          {people.error && <Alert>Could not load volunteers. Refresh availability to try again. {people.error}</Alert>}
          {roster.error && <Alert>Could not load assignments. Refresh availability to try again. {roster.error}</Alert>}
          {roster.loading ? (
            <p role="status">Loading assignments…</p>
          ) : (
            roster.data && (
              <>
                {!filled && !assignments.length && <p className="muted">No confirmed assignments yet.</p>}
                {(offset > 0 || assignments.length > pageSize) && (
                  <p className="muted">Showing names on this page only. Counts include all assignments.</p>
                )}
                <Pager label="assignments" offset={offset} size={assignments.length} change={setOffset} />
                <div className="coverage-slots">
                  {ordered.map(({ job, shift, range, ended, status, own, eligibility, description }) => (
                    <section key={shift.id} className="coverage-slot">
                      <header>
                        <div>
                          <h3>{job}</h3>
                          <span className="muted">{range}</span>
                          {description && <p>{description}</p>}
                          {eligibility && <p>Please note · {eligibility}</p>}
                        </div>
                        <span>
                          {shift.cancelled ? "Cancelled · " : ended && "Ended · "}
                          {shift.filled}/{shift.capacity} filled
                        </span>
                        {own && shiftOpen(shift, now) ? (
                          <button disabled={updating} onClick={() => onCancel(own, job, range)}>
                            Cancel my shift
                          </button>
                        ) : (
                          !ended &&
                          open &&
                          (queued(guidance.get(shift.id)?.queue, shift.remaining) ? (
                            <Apply
                              info={guidance.get(shift.id)?.queue}
                              shift={shift}
                              job={event.jobs.find((item) => item.id === shift.jobId)!}
                              started={Date.parse(event.startsAt) <= now}
                              changed={onChanged}
                              disabled={!!updating}
                            />
                          ) : (
                            !!shift.remaining && (
                              <button
                                className="primary"
                                disabled={updating || !!status}
                                aria-label={status || "Sign me up for " + job + ", " + range}
                                onClick={() => onSignup(shift.id)}
                              >
                                {status || "Sign me up"}
                              </button>
                            )
                          ))
                        )}
                        {!ended && !!shift.remaining && open && (
                          <button
                            type="button"
                            aria-label={`Assign to ${job}, ${range}`}
                            disabled={updating || people.loading || !!people.error}
                            onClick={() => {
                              setShiftId(shift.id);
                              clearFeedback();
                              personSelect.current?.focus();
                            }}
                          >
                            <UserPlus size={16} aria-hidden /> Assign
                          </button>
                        )}
                        {!ended && event.published && !event.cancelled && (
                          <CancelSchedule
                            event={event}
                            shift={{ id: shift.id, label: job + " · " + range }}
                            changed={onChanged}
                          />
                        )}
                      </header>
                      {!ended && event.published && !event.cancelled && shift.filled > 1 && (
                        <AdjustStaffing eventId={event.id} shiftId={shift.id} changed={onChanged} />
                      )}
                      <Counts info={guidance.get(shift.id)?.queue} />
                      {!shift.cancelled && <Review shiftId={shift.id} changed={onChanged} version={event} />}
                      {feedback?.shiftId === shift.id &&
                        (feedback.error ? (
                          <Alert>{feedback.error}</Alert>
                        ) : (
                          <p className="success" role="status">
                            You’re confirmed for {job} · {range}.
                          </p>
                        ))}
                      {grouped.get(shift.id)?.map((row) => (
                        <div className="shift-row" key={row.id}>
                          <div>
                            {row.status === "AWAITING_RECONFIRMATION" && <strong>Awaiting reconfirmation · </strong>}
                            {row.guest ? (
                              <strong>{row.participantName} · Guest</strong>
                            ) : (
                              <SharedContact name={row.participantName} target={{ registrationId: row.id }} />
                            )}{" "}
                            <small className="muted">· {row.reference}</small>
                            {(!!row.answers?.length ||
                              !!slots.find((s) => s.shift.id === shift.id)?.questions.length) && (
                              <details>
                                <summary>Signup answers</summary>
                                {slots
                                  .find((s) => s.shift.id === shift.id)
                                  ?.questions.filter((q) => !row.answers.some((a) => a.questionId === q.id))
                                  .map((q) => (
                                    <p key={q.id}>{q.prompt} · Unanswered</p>
                                  ))}
                                {row.answers.map((answer) => (
                                  <p key={answer.questionId}>
                                    <strong>{answer.prompt}</strong>
                                    <br />
                                    {answer.values.join(", ")}
                                  </p>
                                ))}
                              </details>
                            )}
                          </div>
                          {!ended && event.signupOpen && event.published && (
                            <AdjustStaffing
                              eventId={event.id}
                              shiftId={shift.id}
                              registration={row.id}
                              changed={onChanged}
                            />
                          )}
                          {row.id !== own && (
                            <button
                              disabled={updating}
                              onClick={() => remove(row, job + " · " + range)}
                              aria-label={`Remove assignment for ${row.participantName} · ${job}, ${range}`}
                            >
                              Remove
                            </button>
                          )}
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
