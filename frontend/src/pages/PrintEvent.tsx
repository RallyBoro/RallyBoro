import { useState } from "react";
import { createPortal } from "react-dom";
import { client } from "../api";
import { EventPrintDocument, type EventPrintQuery, type PrintedPersonFragment } from "../generated";
import { Alert, dateLabel, Loader, shiftRange, supportedZone, useLoad } from "../ui";
import { PlanningDialog } from "./PlanningDialog";
import "./event-print.css";

type Snapshot = EventPrintQuery["eventPrint"];
type Shift = Snapshot["shifts"][number];
type Scope = "all" | "startsAt" | "jobId" | "id";

export function PrintEvent({ eventId }: { eventId: string }) {
  const [show, setShow] = useState(false);
  return (
    <>
      <button type="button" onClick={() => setShow(true)}>
        Print event
      </button>
      {show && (
        <PlanningDialog title="Print event" close={() => setShow(false)}>
          <LoadPrint eventId={eventId} />
        </PlanningDialog>
      )}
    </>
  );
}

function LoadPrint({ eventId }: { eventId: string }) {
  const load = useLoad(async () => (await client.request(EventPrintDocument, { eventId })).eventPrint, [eventId]);
  if (load.error) {
    return <Alert>{load.error}</Alert>;
  }
  if (!load.data) {
    return <Loader />;
  }
  if (!load.data.shifts.length && !load.data.supplies.length && !load.data.rsvps.length) {
    return <p>No shifts, supplies or RSVPs to print.</p>;
  }
  return <PrintOptions event={load.data} />;
}

function compareShifts(a: Shift, b: Shift) {
  return (
    Date.parse(a.startsAt) - Date.parse(b.startsAt) ||
    a.job.localeCompare(b.job) ||
    Date.parse(a.endsAt) - Date.parse(b.endsAt) ||
    a.id.localeCompare(b.id)
  );
}

function PrintOptions({ event }: { event: Snapshot }) {
  const [attendance, setAttendance] = useState(
    event.rsvps.length > 0 && !event.shifts.length && !event.supplies.length,
  );
  const [roster, setRoster] = useState(event.shifts.length > 0);
  const [supplies, setSupplies] = useState(event.supplies.length > 0);
  const [scope, setScope] = useState<Scope>("all");
  const [selected, setSelected] = useState<string[]>([]);
  const shifts = [...event.shifts].sort(compareShifts);
  const zone = supportedZone(event.timezone) ? event.timezone : "UTC";
  const time = new Intl.DateTimeFormat(undefined, { dateStyle: "medium", timeStyle: "short", timeZone: zone });
  const options = new Map<string, string>();
  if (scope !== "all") {
    for (const shift of shifts) {
      options.set(
        shift[scope],
        scope === "startsAt"
          ? time.format(new Date(shift.startsAt))
          : scope === "jobId"
            ? shift.job
            : shift.job + " · " + shiftRange(shift, zone),
      );
    }
  }
  const visible = shifts.filter((s) => scope === "all" || selected.includes(s[scope]));
  const ready = (roster || supplies || attendance) && (!roster || visible.length > 0);
  const stamp = time.format(new Date(event.generatedAt)) + " · " + zone;
  return (
    <div className="question-stack print-options">
      {!!shifts.length && (
        <label>
          <input type="checkbox" checked={roster} onChange={(e) => setRoster(e.target.checked)} /> Volunteer roster and
          check-in sheet
        </label>
      )}
      {!!event.rsvps.length && (
        <label>
          <input type="checkbox" checked={attendance} onChange={(e) => setAttendance(e.target.checked)} /> Attendance
          list
        </label>
      )}
      {!!event.supplies.length && (
        <label>
          <input type="checkbox" checked={supplies} onChange={(e) => setSupplies(e.target.checked)} /> Supply checklist
        </label>
      )}
      {roster && (
        <>
          <label>
            Roster scope
            <select
              value={scope}
              onChange={(e) => {
                setScope(e.target.value as Scope);
                setSelected([]);
              }}
            >
              <option value="all">Entire event</option>
              <option value="startsAt">Shift start time</option>
              <option value="jobId">Job</option>
              <option value="id">Individual shift</option>
            </select>
          </label>
          {scope !== "all" && (
            <fieldset className="question-stack">
              <legend>Choose one or more</legend>
              {[...options].map(([id, label]) => (
                <label key={id}>
                  <input
                    type="checkbox"
                    checked={selected.includes(id)}
                    onChange={(e) =>
                      setSelected(e.target.checked ? [...selected, id] : selected.filter((value) => value !== id))
                    }
                  />{" "}
                  {label}
                </label>
              ))}
            </fieldset>
          )}
          {supplies && scope !== "all" && <p>All supply requests will be included.</p>}
        </>
      )}
      <p className="small muted">Snapshot taken {stamp}. Reopen for updated signups.</p>
      <button type="button" className="primary" disabled={!ready} onClick={() => window.print()}>
        Preview and print
      </button>
      {ready &&
        createPortal(
          <div className="event-print">
            {roster && (
              <section>
                <SheetHeader event={event} title="Volunteer roster and check-in sheet" stamp={stamp} />
                {scope !== "all" && <p>Selected shifts only</p>}
                {visible.map((shift, i) => (
                  <div key={shift.id}>
                    {visible[i - 1]?.startsAt !== shift.startsAt && (
                      <h3>Starting {time.format(new Date(shift.startsAt))}</h3>
                    )}
                    <ShiftTable shift={shift} zone={zone} />
                  </div>
                ))}
                <table>
                  <thead>
                    <tr>
                      <th colSpan={5}>Walk-ins</th>
                    </tr>
                    <tr>
                      <th>Name</th>
                      <th>Job / shift</th>
                      <th>In</th>
                      <th>Out</th>
                      <th>Notes</th>
                    </tr>
                  </thead>
                  <tbody>
                    {[1, 2, 3].map((i) => (
                      <tr key={i}>
                        <td aria-label="Walk-in name" />
                        <td aria-label="Job or shift" />
                        <td aria-label="Time in" />
                        <td aria-label="Time out" />
                        <td aria-label="Notes" />
                      </tr>
                    ))}
                  </tbody>
                </table>
              </section>
            )}
            {attendance && (
              <section>
                <SheetHeader event={event} title="Attendance list" stamp={stamp} />
                <table>
                  <thead>
                    <tr>
                      <th>Name</th>
                      <th>RSVP</th>
                      <th>Party size</th>
                      <th>Arrived</th>
                    </tr>
                  </thead>
                  <tbody>
                    {event.rsvps.map(({ userId, name, reference, response }) => (
                      <tr key={userId}>
                        <td>
                          {name} · {reference}
                        </td>
                        <td>
                          {response.answer === "ATTENDING" ? "Yes" : "Maybe"}
                          {response.awaiting ? " · Reconfirm" : ""}
                        </td>
                        <td>{1 + response.guests}</td>
                        <td aria-label="Arrived" />
                      </tr>
                    ))}
                  </tbody>
                </table>
              </section>
            )}
            {supplies && (
              <section>
                <SheetHeader event={event} title="Supply checklist" stamp={stamp} />
                {event.supplies.map((item) => (
                  <SupplyTable key={item.id} item={item} />
                ))}
              </section>
            )}
          </div>,
          document.body,
        )}
    </div>
  );
}

function SheetHeader({ event, title, stamp }: { event: Snapshot; title: string; stamp: string }) {
  return (
    <header>
      <h2>
        {event.title} · {title}
      </h2>
      <p>
        {dateLabel(event.eventDate)}
        {event.location && " · " + event.location}
      </p>
      <small>Generated {stamp}</small>
    </header>
  );
}

function comparePeople(a: PrintedPersonFragment, b: PrintedPersonFragment) {
  return a.name.localeCompare(b.name) || a.reference.localeCompare(b.reference);
}

function Name({ person }: { person: PrintedPersonFragment }) {
  return (
    <>
      {person.name}
      {person.guest && " · Guest"}
      {person.awaiting && <strong> · Awaiting reconfirmation</strong>}
    </>
  );
}

function ShiftTable({ shift, zone }: { shift: Shift; zone: string }) {
  const vacancies = shift.capacity - shift.volunteers.length;
  return (
    <table>
      <colgroup>
        <col className="name-column" />
        <col />
        <col className="time-column" />
        <col className="time-column" />
        <col />
      </colgroup>
      <thead>
        <tr>
          <th colSpan={5}>
            {shift.job} · {shiftRange(shift, zone)} · {shift.volunteers.length} of {shift.capacity} filled
          </th>
        </tr>
        <tr>
          <th>Volunteer</th>
          <th>Reference</th>
          <th>In</th>
          <th>Out</th>
          <th>Notes</th>
        </tr>
      </thead>
      <tbody>
        {[...shift.volunteers].sort(comparePeople).map((person) => (
          <tr key={person.reference}>
            <td>
              <Name person={person} />
            </td>
            <td>{person.reference}</td>
            <td aria-label="Time in" />
            <td aria-label="Time out" />
            <td aria-label="Notes" />
          </tr>
        ))}
        {vacancies > 0 && (
          <tr>
            <td colSpan={5}>
              {vacancies} vacant {vacancies === 1 ? "place" : "places"}
            </td>
          </tr>
        )}
      </tbody>
    </table>
  );
}

function SupplyTable({ item }: { item: Snapshot["supplies"][number] }) {
  const committed = item.contributions.reduce((sum, c) => sum + c.quantity, 0);
  return (
    <table>
      <thead>
        <tr>
          <th colSpan={5}>
            {item.name} · {item.durable ? "Durable" : "Consumable"} · {item.quantity} requested · {committed} committed
            · {item.quantity - committed} outstanding
          </th>
        </tr>
        <tr>
          <th>Contributor</th>
          <th>Reference</th>
          <th>Expected</th>
          <th>Received</th>
          <th>{item.durable ? "Returned" : "Notes"}</th>
        </tr>
      </thead>
      <tbody>
        {[...item.contributions]
          .sort((a, b) => comparePeople(a.contributor, b.contributor))
          .map(({ contributor, quantity }) => (
            <tr key={contributor.reference}>
              <td>
                <Name person={contributor} />
              </td>
              <td>{contributor.reference}</td>
              <td>{quantity}</td>
              <td aria-label="Quantity received" />
              <td aria-label={item.durable ? "Quantity returned" : "Notes"} />
            </tr>
          ))}
        {!committed && (
          <tr>
            <td colSpan={5}>No commitments</td>
          </tr>
        )}
      </tbody>
    </table>
  );
}
