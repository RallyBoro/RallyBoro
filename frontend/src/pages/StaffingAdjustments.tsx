import { useState } from "react";
import * as G from "../generated";
import { client, message } from "../api";
import { Alert, Loader, useLoad } from "../ui";
import { PlanningDialog } from "./PlanningDialog";

type Props = { eventId: string; shiftId?: string; supplyId?: string; registration?: string; changed: () => void };
type Roster = G.AdjustmentRosterQuery["adjustmentRoster"];

export function AdjustStaffing(props: Props) {
  const [show, setShow] = useState(false);
  const title = props.registration ? "Reassign" : props.supplyId ? "Reduce quantity" : "Reduce capacity";
  return (
    <>
      <button type="button" onClick={() => setShow(true)}>
        {title}
      </button>
      {show && (
        <PlanningDialog title={title} close={() => setShow(false)}>
          <LoadRoster
            {...props}
            changed={() => {
              setShow(false);
              props.changed();
            }}
          />
        </PlanningDialog>
      )}
    </>
  );
}

function LoadRoster({ eventId, shiftId, supplyId, registration, changed }: Props) {
  const target = { eventId, shiftId, supplyId };
  const load = useLoad(() => client.request(G.AdjustmentRosterDocument, { target }), [eventId, shiftId, supplyId]);
  if (load.error) {
    return <Alert>{load.error}</Alert>;
  }
  const roster = load.data?.adjustmentRoster;
  if (!roster) {
    return <Loader />;
  }
  if (registration && !roster.places.some((p) => p.id === registration)) {
    return <Alert>This place has changed. Refresh the roster.</Alert>;
  }
  return <AdjustmentForm roster={roster} target={target} registration={registration} changed={changed} />;
}

function AdjustmentForm({
  roster,
  target,
  registration,
  changed,
}: {
  roster: Roster;
  target: G.AdjustmentTarget;
  registration: string | undefined;
  changed: () => void;
}) {
  const [offset, setOffset] = useState(0);
  const people = useLoad(
    async () =>
      registration
        ? (await client.request(G.AssignmentCandidatesDocument, { eventId: target.eventId, offset }))
            .assignmentCandidates
        : [],
    [registration, target.eventId, offset],
  );
  const held = roster.places.reduce((sum, p) => sum + p.quantity, 0);
  const [capacity, setCapacity] = useState(registration ? roster.capacity : held - 1);
  const [choices, setChoices] = useState<Record<string, string>>({});
  const [review, setReview] = useState(false);
  const [agreed, setAgreed] = useState(false);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const changes: G.StaffingChange[] = [];
  const lines: string[] = [];
  const candidates = people.data ?? [];
  const places = roster.places.filter((p) => !registration || p.id === registration);
  let remaining = held;
  for (const place of places) {
    const value = choices[place.id];
    if (!value) {
      continue;
    }
    const person = candidates.find((p) => p.id === value);
    const shift = roster.destinations.find((s) => s.id === value);
    const retain = target.supplyId ? Number(value) : 0;
    if (retain === place.quantity) {
      continue;
    }
    remaining -= place.quantity - retain;
    changes.push({ id: place.id, retain, destination: shift?.id, replacement: person?.id });
    const action = person
      ? "Replace with " + person.displayName + " · " + person.reference
      : shift
        ? "Move to " + shift.label
        : target.supplyId
          ? place.quantity + " → " + retain
          : "Release place";
    lines.push(place.name + " · " + place.reference + " — " + action);
  }
  const assignment = changes.some((c) => c.destination || c.replacement);
  const quantitiesValid = places.every((place) => {
    const value = choices[place.id] ?? place.quantity;
    return value !== "" && Number.isInteger(Number(value)) && Number(value) >= 0 && Number(value) <= place.quantity;
  });
  const spaceAvailable = roster.destinations.every(
    (s) => changes.filter((c) => c.destination === s.id).length <= s.remaining,
  );
  const valid = registration
    ? assignment
    : capacity > 0 &&
      capacity < held &&
      remaining === capacity &&
      spaceAvailable &&
      (!target.supplyId || quantitiesValid);
  async function save() {
    setBusy(true);
    try {
      await client.request(G.AdjustStaffingDocument, {
        plan: { target, version: roster.version, capacity, changes, agreed },
      });
      changed();
    } catch (e) {
      setError(message(e));
      setBusy(false);
    }
  }
  return (
    <div className="question-stack">
      <strong>{roster.label}</strong>
      {review ? (
        <>
          {!registration && (
            <p>
              Capacity changes from {roster.capacity} to {capacity}.
            </p>
          )}
          <ul>
            {lines.map((line) => (
              <li key={line}>{line}</li>
            ))}
          </ul>
          <p>
            Each affected volunteer receives a private notice and, when available, an opt-in email. Released volunteers
            won’t join the waitlist.
          </p>
          {registration && changes[0]?.destination && (
            <p>The open place may go to an eligible waitlisted volunteer automatically.</p>
          )}
          {assignment && (
            <label>
              <input type="checkbox" checked={agreed} onChange={(e) => setAgreed(e.target.checked)} /> I confirmed
              agreement with everyone receiving a new assignment.
            </label>
          )}
          {error && <Alert>{error}</Alert>}
          <div className="action-row">
            <button
              disabled={busy}
              onClick={() => {
                setReview(false);
                setAgreed(false);
                setError("");
              }}
            >
              Back
            </button>
            <button className="primary" disabled={busy || (assignment && !agreed)} onClick={() => void save()}>
              Confirm changes
            </button>
          </div>
        </>
      ) : (
        <>
          {!registration && (
            <label>
              New {target.supplyId ? "quantity" : "capacity"}
              <input
                type="number"
                min={1}
                max={held - 1}
                value={capacity || ""}
                onChange={(e) => setCapacity(Number(e.target.value))}
              />
            </label>
          )}
          {places.map((place) => (
            <label key={place.id}>
              {place.name} · {place.reference}
              {place.awaiting && " · Awaiting reconfirmation"}
              {target.supplyId ? (
                <input
                  type="number"
                  min={0}
                  max={place.quantity}
                  value={choices[place.id] ?? place.quantity}
                  onChange={(e) => setChoices({ ...choices, [place.id]: e.target.value })}
                />
              ) : (
                <select
                  value={choices[place.id] ?? ""}
                  onChange={(e) => setChoices({ ...choices, [place.id]: e.target.value })}
                >
                  <option value="">{registration ? "Choose a volunteer or shift" : "Keep place"}</option>
                  {!registration && <option value="release">Release place</option>}
                  {registration && (
                    <optgroup label="Replace with">
                      {candidates
                        .slice(0, 50)
                        .filter((p) => !roster.places.some((r) => r.reference === p.reference))
                        .map((p) => (
                          <option key={p.id} value={p.id}>
                            {p.displayName} · {p.reference}
                            {p.guest ? " · Guest" : ""}
                          </option>
                        ))}
                    </optgroup>
                  )}
                  {!!roster.destinations.length && (
                    <optgroup label="Move to">
                      {roster.destinations.map((s) => (
                        <option key={s.id} value={s.id}>
                          {s.label} · {s.remaining} open
                        </option>
                      ))}
                    </optgroup>
                  )}
                </select>
              )}
            </label>
          ))}
          {people.error && <Alert>{people.error}</Alert>}
          {registration && (offset > 0 || candidates.length > 50) && (
            <div className="action-row">
              <button
                disabled={!offset}
                onClick={() => {
                  setChoices({});
                  setOffset(offset - 50);
                }}
              >
                Previous volunteers
              </button>
              <button
                disabled={candidates.length <= 50 || offset >= 10000}
                onClick={() => {
                  setChoices({});
                  setOffset(offset + 50);
                }}
              >
                Next volunteers
              </button>
            </div>
          )}
          {!registration && (
            <p>
              Keeping {remaining} of {held}. The total must match the new {target.supplyId ? "quantity" : "capacity"}.
            </p>
          )}
          {!spaceAvailable && <Alert>Choose fewer volunteers for the same destination shift.</Alert>}
          <button disabled={!valid} onClick={() => setReview(true)}>
            Review changes
          </button>
        </>
      )}
    </div>
  );
}
