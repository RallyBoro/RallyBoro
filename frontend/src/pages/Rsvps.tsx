import { useContext, useRef, useState, type FormEvent } from "react";
import { client, message } from "../api";
import * as G from "../generated";
import { Alert, dateLabel, Loader, Session, useLoad, useNow } from "../ui";
import "./rsvps.css";

type Summary = G.EventRsvpsQuery["eventRsvps"];
type Day = Summary["dates"][number];
type Answer = G.RsvpAnswer;
type Save = (action: () => Promise<unknown>) => Promise<void>;
const answers: Record<Answer, string> = { ATTENDING: "Yes", MAYBE: "Maybe", DECLINED: "No" };
export function describeRsvp(response: Day["mine"]) {
  if (!response) {
    return "No response";
  }
  return (
    answers[response.answer] +
    (response.guests ? " + " + response.guests : "") +
    (response.awaiting ? " · Awaiting reconfirmation" : "")
  );
}

export function Rsvps({
  event,
  manager = false,
  returnKey,
}: {
  event: { id: string; endsAt: string; canParticipate: boolean; jobs: unknown[] };
  manager?: boolean;
  returnKey?: string;
}) {
  const managed = useContext(Session)?.managedGuestsEnabled && manager;
  const now = useNow();
  const load = useLoad(
    async () => (await client.request(G.EventRsvpsDocument, { eventId: event.id, returnKey })).eventRsvps,
    [event, returnKey],
    true,
  );
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(false);
  const [editing, setEditing] = useState("");
  const [filter, setFilter] = useState("");
  const data = load.data;
  const day = data?.dates.find((d) => d.eventId === event.id);
  if (load.error) {
    return (
      <Alert>
        {load.error}{" "}
        <button type="button" onClick={load.refresh}>
          Retry
        </button>
      </Alert>
    );
  }
  if (!data || !day) {
    return <Loader />;
  }
  async function save(action: () => Promise<unknown>) {
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await action();
      setEditing("");
      setNotice("Attendance updated.");
      load.refresh();
    } catch (e) {
      setError(message(e));
      load.refresh();
    } finally {
      setBusy(false);
    }
  }
  const current = day.open && Date.parse(event.endsAt) > now;
  const editable = manager && Date.parse(event.endsAt) > now;
  const props = { day, save, busy: busy || !!load.refreshing };
  return (
    <section className="rsvp-panel">
      <h2>Attendance</h2>
      <p>
        <strong>{data.attending} attending</strong> · {data.maybe} maybe{manager && " · " + data.declined + " declined"}
        {data.remaining != null && " · " + data.remaining + " places left"}
      </p>
      {event.canParticipate && (
        <>
          <p>
            Your RSVP · <strong>{describeRsvp(data.mine)}</strong>
          </p>
          {data.holdsShift ? (
            <p>Drop your confirmed shifts before changing your answer. You can still update your guest count.</p>
          ) : (
            event.jobs.length > 0 && <p>Confirming a shift automatically sets your RSVP to Yes.</p>
          )}
          {current ? (
            <ResponseForm
              key={day.eventId + day.revision + (data.mine?.version ?? "")}
              {...props}
              returnKey={returnKey}
              locked={data.holdsShift}
              response={data.mine}
              dates={data.dates.filter((d) => d.open && d.eventId !== day.eventId)}
            />
          ) : (
            <p>RSVPs are closed.</p>
          )}
        </>
      )}
      <div role="status">{notice}</div>
      {error && <Alert>{error}</Alert>}
      {manager && (
        <details>
          <summary>Manage responses ({data.people.length})</summary>
          {managed && editable && <Managed {...props} people={data.people} />}
          <label>
            Show responses
            <select
              value={filter}
              onChange={(e) => {
                setFilter(e.target.value);
                setEditing("");
              }}
            >
              <option value="">All responses</option>
              <option value="ATTENDING">Yes</option>
              <option value="MAYBE">Maybe</option>
              <option value="DECLINED">No</option>
              <option value="pending">Awaiting reconfirmation</option>
            </select>
          </label>
          {data.people
            .filter((p) => !filter || p.response.answer === filter || (filter === "pending" && p.response.awaiting))
            .map((p) => (
              <div className="rsvp-person" key={p.userId}>
                <div>
                  <strong>{p.name}</strong> · {p.reference} · {describeRsvp(p.response)}
                </div>
                {editable && (
                  <button
                    type="button"
                    aria-expanded={editing === p.userId}
                    onClick={() => setEditing(editing === p.userId ? "" : p.userId)}
                  >
                    {editing === p.userId ? "Close" : "Edit"} RSVP for {p.name}
                  </button>
                )}
                {editing === p.userId && editable && (
                  <ResponseForm {...props} key={p.response.version} userId={p.userId} response={p.response} />
                )}
              </div>
            ))}
        </details>
      )}
    </section>
  );
}
type Props = { day: Day; save: Save; busy: boolean };
function Managed({ people, ...props }: Props & { people: Summary["people"] }) {
  const [show, setShow] = useState(false);
  const [user, setUser] = useState("");
  const load = useLoad(
    async () =>
      show
        ? (
            await client.request(G.ManagedGuestCandidatesDocument, {
              eventId: props.day.eventId,
              name: null,
              managedOnly: true,
            })
          ).managedGuestCandidates
        : [],
    [show, props.day.eventId, people],
  );
  const options = load.data?.filter((c) => !people.some((p) => p.userId === c.id));
  return (
    <div>
      <button type="button" aria-expanded={show} onClick={() => setShow(!show)}>
        {show ? "Close guest form" : "Add guest RSVP"}
      </button>
      {show && (
        <>
          {load.error && <Alert>{load.error}</Alert>}
          <label>
            Organizer-managed guest
            <select value={user} onChange={(e) => setUser(e.target.value)}>
              <option value="">New guest</option>
              {options?.map((c) => (
                <option value={c.id} key={c.id}>
                  {c.displayName} · {c.reference}
                </option>
              ))}
            </select>
          </label>
          <ResponseForm
            {...props}
            key={user}
            userId={user}
            create={!user}
            save={(action) =>
              props.save(async () => {
                await action();
                setShow(false);
                setUser("");
              })
            }
          />
        </>
      )}
    </div>
  );
}
function ResponseForm({
  day,
  save,
  busy,
  response,
  userId,
  create = false,
  returnKey,
  locked = false,
  dates = [],
}: Props & {
  response?: Day["mine"];
  userId?: string;
  create?: boolean;
  returnKey?: string;
  locked?: boolean;
  dates?: Day[];
}) {
  const [answer, setAnswer] = useState<Answer | "">(response?.answer ?? "");
  const [extra, setExtra] = useState(response?.guests ?? 0);
  const request = useRef<{ key: string; id: string } | null>(null);
  const guests = answer === "DECLINED" ? 0 : extra;
  function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const fields = new FormData(e.currentTarget);
    if (!answer) {
      return;
    }
    if (create) {
      const name = String(fields.get("name"));
      const input = { eventId: day.eventId, revision: day.revision, name, answer, guests };
      const key = JSON.stringify(input);
      if (request.current?.key !== key) {
        request.current = { key, id: crypto.randomUUID() };
      }
      const requestId = request.current.id;
      void save(() => client.request(G.AddManagedRsvpDocument, { ...input, requestId }));
      return;
    }
    const selected = fields.getAll("date");
    const choices = [{ ...day, mine: response }, ...dates.filter((d) => selected.includes(d.eventId))];
    const input = {
      answer,
      guests,
      userId,
      dates: choices.map((d) => ({ eventId: d.eventId, revision: d.revision, version: d.mine?.version })),
    };
    void save(() => client.request(G.RespondRsvpDocument, { input, returnKey }));
  }
  return (
    <form onSubmit={submit}>
      <fieldset disabled={busy}>
        {create && (
          <label>
            Guest name
            <input required name="name" maxLength={80} />
          </label>
        )}
        <div className="rsvp-options">
          <label>
            {userId !== undefined ? "Guest response" : "Will you attend?"}
            <select required value={answer} disabled={locked} onChange={(e) => setAnswer(e.target.value as Answer)}>
              <option value="" disabled>
                Choose an answer
              </option>
              <option value="ATTENDING">Yes</option>
              <option value="MAYBE">Maybe</option>
              <option value="DECLINED">No</option>
            </select>
          </label>
          {day.rules.allowGuests && answer !== "DECLINED" && (
            <label>
              Additional guests
              <input
                type="number"
                min={0}
                max={day.rules.guestLimit ?? 2147483646}
                required
                value={Number.isNaN(extra) ? "" : extra}
                onChange={(e) => setExtra(e.target.valueAsNumber)}
              />
            </label>
          )}
        </div>
        {!!dates.length && (
          <details>
            <summary>Also respond for later dates</summary>
            <p>Selected dates will use the same answer and guest count, replacing any previous response.</p>
            {dates.map((d) => (
              <label className="check" key={d.eventId}>
                <input type="checkbox" name="date" value={d.eventId} />
                {dateLabel(d.date)} · {describeRsvp(d.mine)}
                {d.remaining != null && " · " + d.remaining + " left"}
                {!d.rules.allowGuests
                  ? " · No extra guests"
                  : d.rules.guestLimit != null
                    ? " · Up to " + d.rules.guestLimit + " extra guests"
                    : ""}
              </label>
            ))}
          </details>
        )}
        <button className="primary" type="submit" disabled={!answer}>
          {response?.awaiting ? "Reconfirm RSVP" : "Save RSVP"}
        </button>
        {response && !locked && (
          <button
            type="button"
            onClick={() =>
              void save(() =>
                client.request(G.RespondRsvpDocument, {
                  input: {
                    dates: [{ eventId: day.eventId, revision: day.revision, version: response.version }],
                    userId,
                    guests: 0,
                    answer: null,
                  },
                  returnKey,
                }),
              )
            }
          >
            Remove RSVP for this date
          </button>
        )}
      </fieldset>
    </form>
  );
}
