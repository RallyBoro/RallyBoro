import { QueueFields, readRules } from "./ShiftQueue";
import { useEffect, useRef, useState, type FormEvent, type ReactNode } from "react";
import {
  Link,
  useBeforeUnload,
  useBlocker,
  type Location,
  useLocation,
  useNavigate,
  useParams,
} from "react-router-dom";
import { ArrowLeft, CalendarDays, Check, Clock3, LockKeyhole, Pencil, Plus, Trash2 } from "lucide-react";
import { EvaluationNotice, FundingHelp, OpenSignups, saveWithFunding } from "./EventActions";
import { client, errorCode, message } from "../api";
import {
  PERSONAL,
  BackLink,
  useSession,
  supportedZone,
  today,
  dateLabel,
  Alert,
  useLoad,
  Loader,
  LoadError,
} from "../ui";
import * as G from "../generated";
import { QuestionEditor, readQuestions } from "./Questions";
import "./editor.css";

type Event = G.EventFieldsFragment;
type Job = G.JobFieldsFragment;
type Shift = G.SlotFragment;

const discard = "Discard your unsaved changes?";

function localInput(iso: string, zone: string) {
  return new Intl.DateTimeFormat("sv-SE", {
    timeZone: zone,
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    hourCycle: "h23",
  })
    .format(new Date(iso))
    .replace(" ", "T");
}

function shiftDefaults(event: Event, job: Job, shift?: Shift) {
  const local = (iso: string) => localInput(iso, event.timezone);
  if (shift) {
    return [local(shift.startsAt), local(shift.endsAt)];
  }
  const latest = Math.max(...job.shifts.map((s) => Date.parse(s.endsAt)));
  const first = Date.parse(event.startsAt);
  const last = Date.parse(event.endsAt);
  const start = latest < last && Number.isFinite(latest) ? latest : first;
  if (!Number.isFinite(latest) && local(event.startsAt).endsWith("T00:00") && local(event.endsAt).endsWith("T00:00")) {
    return [event.eventDate + "T09:00", event.eventDate + "T11:00"];
  }
  return [local(new Date(start).toISOString()), local(new Date(Math.min(start + 7200000, last)).toISOString())];
}

function DetailsFields({ event }: { event?: Event }) {
  const { publicDiscoveryEnabled, organization, viewer, rsvpsEnabled } = useSession();
  const personal = event
    ? event.organizationId === viewer.personalWorkspaceId
    : organization.organizationId === PERSONAL;
  const [zone, setZone] = useState(event?.timezone ?? Intl.DateTimeFormat().resolvedOptions().timeZone);
  const [visibility, setVisibility] = useState<string>(event?.visibility ?? "HIDDEN");
  const [discoverable, setDiscoverable] = useState(event?.discoverable ?? false);
  const [rsvps, setRsvps] = useState(event?.rsvpRules?.enabled ?? false);
  const [allowGuests, setAllowGuests] = useState(event?.rsvpRules?.allowGuests ?? false);
  const [open, setOpen] = useState(event?.signupOpen ?? false);
  const scheduled = !!event && !!event.firstPublishedAt && Date.parse(event.startsAt) <= Date.now();
  const [start, setStart] = useState(event ? localInput(event.startsAt, event.timezone).slice(11) : "00:00");
  const [end, setEnd] = useState(event ? localInput(event.endsAt, event.timezone).slice(11) : "00:00");
  return (
    <>
      <label>
        Event title
        <input
          name="title"
          maxLength={120}
          defaultValue={event?.title}
          required
          placeholder="e.g. Friday night concessions"
        />
      </label>
      <div className="form-grid">
        <label>
          Date
          <input
            name="date"
            type="date"
            min={
              scheduled || !supportedZone(zone) || (event && event.eventDate < today(zone)) ? undefined : today(zone)
            }
            defaultValue={event?.eventDate}
            required
            readOnly={scheduled}
          />
        </label>
        <label>
          Timezone
          <input
            name="timezone"
            onChange={(e) => setZone(e.target.value)}
            defaultValue={event?.timezone ?? Intl.DateTimeFormat().resolvedOptions().timeZone}
            required
            readOnly={scheduled}
            placeholder="America/Chicago"
          />
        </label>
      </div>
      <div className="form-grid">
        <label>
          Event start
          <input
            name="eventStart"
            type="time"
            required
            readOnly={scheduled}
            value={start}
            onChange={(e) => setStart(e.target.value)}
          />
        </label>
        <label>
          Event end
          <input
            name="eventEnd"
            type="time"
            required
            readOnly={scheduled}
            value={end}
            onChange={(e) => setEnd(e.target.value)}
          />
        </label>
      </div>
      <p className="small muted">
        {scheduled
          ? "Event times are locked after publication once the event starts."
          : start === end
            ? "Full day, ending at the same time tomorrow (24 hours maximum)."
            : end < start
              ? "Overnight event. The end time is on the following date."
              : "Times use the event timezone. All shifts must fit within this interval."}
      </p>
      <label>
        Location
        <input name="location" maxLength={200} defaultValue={event?.location} placeholder="Venue or meeting point" />
      </label>
      <label>
        Description
        <textarea
          name="description"
          maxLength={2000}
          defaultValue={event?.description}
          rows={3}
          placeholder="What should volunteers know before they arrive?"
        />
      </label>
      {rsvpsEnabled && (
        <fieldset>
          <legend>Attendance</legend>
          <label className="check">
            <input type="checkbox" name="rsvps" checked={rsvps} onChange={(e) => setRsvps(e.target.checked)} /> Collect
            RSVPs
          </label>
          {rsvps && (
            <>
              <p>Confirmed volunteers count as attending. Only Yes responses and their guests use places.</p>
              <label>
                Attendance limit (optional)
                <input
                  name="attendanceLimit"
                  type="number"
                  min={1}
                  max={2147483647}
                  defaultValue={event?.rsvpRules?.capacity ?? ""}
                />
              </label>
              <label className="check">
                <input
                  type="checkbox"
                  name="allowGuests"
                  checked={allowGuests}
                  onChange={(e) => setAllowGuests(e.target.checked)}
                />{" "}
                Allow additional guests
              </label>
              {allowGuests && (
                <label>
                  Extra guests per response (optional limit)
                  <input
                    name="guestLimit"
                    type="number"
                    min={1}
                    max={2147483646}
                    defaultValue={event?.rsvpRules?.guestLimit ?? ""}
                  />
                </label>
              )}
            </>
          )}
        </fieldset>
      )}
      {(!personal || event) && (
        <label>
          Visibility
          <select
            name="visibility"
            value={visibility}
            onChange={(e) => {
              setVisibility(e.target.value);
              if (e.target.value !== "PUBLIC") {
                setDiscoverable(false);
              }
              if (e.target.value === "HIDDEN") {
                setOpen(false);
              }
            }}
          >
            {!event?.published && <option value="HIDDEN">Draft — organizers only</option>}
            <option value="PRIVATE">
              Publish privately — {personal ? "invited attendees" : "members and invited attendees"}
            </option>
            <option value="PUBLIC">Publish publicly — anyone with the link</option>
          </select>
        </label>
      )}
      {(!event || event.visibility === "HIDDEN") && (
        <EvaluationNotice organizationId={event?.organizationId ?? organization.organizationId} />
      )}
      {event && (
        <label className="check">
          <input
            type="checkbox"
            name="open"
            checked={open}
            disabled={visibility === "HIDDEN"}
            onChange={(e) => setOpen(e.target.checked)}
          />
          Open volunteer signup
        </label>
      )}
      {!event ? (
        <p className="small muted">
          {rsvps
            ? "Save the event, then open signup to collect RSVPs. Shifts and supplies are optional."
            : personal
              ? "Save a private draft, then add supplies or shifts before opening signup."
              : "New events start with signup closed. Save the event, add jobs and shifts, then open signup."}
        </p>
      ) : (
        visibility === "HIDDEN" && (
          <p className="small muted">Drafts have signup closed. Choose Private or Public to open signup.</p>
        )
      )}
      {publicDiscoveryEnabled && (
        <>
          <label className="check">
            <input
              type="checkbox"
              name="discoverable"
              checked={discoverable}
              disabled={visibility !== "PUBLIC"}
              onChange={(e) => setDiscoverable(e.target.checked)}
            />
            List this public event in discovery
          </label>
          <details className="editor-coordinates">
            <summary>Venue coordinates for nearby search</summary>
            <p className="small muted">
              Optional. Enter both coordinates for a venue you intend to publish. Only listed public events appear in
              discovery.
            </p>
            <div className="form-grid">
              <label>
                Venue latitude
                <input
                  name="latitude"
                  type="number"
                  step="any"
                  min={-90}
                  max={90}
                  defaultValue={event?.latitude ?? ""}
                />
              </label>
              <label>
                Venue longitude
                <input
                  name="longitude"
                  type="number"
                  step="any"
                  min={-180}
                  max={180}
                  defaultValue={event?.longitude ?? ""}
                />
              </label>
            </div>
          </details>
        </>
      )}
    </>
  );
}

function QuestionSummary({ questions }: { questions: G.QuestionFieldsFragment[] }) {
  if (!questions?.length) {
    return null;
  }
  return (
    <details className="small">
      <summary>
        {questions.length} optional {questions.length === 1 ? "question" : "questions"}
      </summary>
      <ol>
        {questions.map((q) => (
          <li key={q.id}>{q.prompt}</li>
        ))}
      </ol>
    </details>
  );
}

function JobFields({ job }: { job?: Job }) {
  return (
    <>
      <label>
        Job name
        <input name="name" maxLength={120} required defaultValue={job?.name} placeholder="e.g. Welcome table" />
      </label>
      <label>
        Job description
        <textarea name="description" maxLength={1000} defaultValue={job?.description} />
      </label>
      <label>
        Eligibility notes
        <textarea name="eligibility" maxLength={1000} defaultValue={job?.eligibility} />
      </label>
      <QueueFields rules={job?.rules} />
      <QuestionEditor questions={job?.questions} />
    </>
  );
}

function ShiftFields({ event, job, shift }: { event: Event; job: Job; shift?: Shift }) {
  const [start, end] = shiftDefaults(event, job, shift);
  return (
    <>
      <div className="editor-times">
        <label>
          Start ({event.timezone})
          <input
            name="start"
            readOnly={!!shift && Date.parse(shift.startsAt) <= Date.now()}
            type="datetime-local"
            min={localInput(event.startsAt, event.timezone)}
            max={localInput(event.endsAt, event.timezone)}
            required
            defaultValue={start}
          />
        </label>
        <label>
          End ({event.timezone})
          <input
            name="end"
            min={localInput(event.startsAt, event.timezone)}
            max={localInput(event.endsAt, event.timezone)}
            type="datetime-local"
            readOnly={!!shift && Date.parse(shift.startsAt) <= Date.now()}
            required
            defaultValue={end}
          />
        </label>
        <label>
          Capacity
          <input
            name="capacity"
            type="number"
            min={shift?.filled || 1}
            max={1000}
            required
            defaultValue={shift?.capacity ?? 2}
          />
        </label>
      </div>
      <QueueFields shift rules={shift?.rules} />
      <QuestionEditor questions={shift?.questions} inherited={job.questions?.length} />
      {!!shift?.filled && (
        <p className="small muted">
          Moving this shift holds all {shift.filled} places for reconfirmation and closes pending requests and
          waitlists. To reduce capacity below the held count, review places in event coverage.
        </p>
      )}
      {!event.jobs.some((j) => j.shifts.length) && (
        <p className="small muted">Changing the event date moves shifts with it.</p>
      )}
    </>
  );
}

async function saveShift(f: FormData, event: Event, job: Job, shift?: Shift) {
  const { Temporal } = await import("@js-temporal/polyfill");
  function instant(field: string) {
    try {
      return Temporal.PlainDateTime.from(String(f.get(field)))
        .toZonedDateTime(event.timezone, { disambiguation: "reject" })
        .toInstant();
    } catch {
      throw new Error(
        "Choose a different " + field + " time. This time is skipped or repeated when the clocks change.",
      );
    }
  }
  const start =
      shift && f.get("start") === localInput(shift.startsAt, event.timezone)
        ? Temporal.Instant.from(shift.startsAt)
        : instant("start"),
    end =
      shift && f.get("end") === localInput(shift.endsAt, event.timezone)
        ? Temporal.Instant.from(shift.endsAt)
        : instant("end");
  const moved =
    shift &&
    (start.epochMilliseconds !== Date.parse(shift.startsAt) || end.epochMilliseconds !== Date.parse(shift.endsAt));
  if (
    moved &&
    event.published &&
    !confirm(
      "Move this shift? Existing places will be held for reconfirmation. Pending requests and waitlists for this shift will close.",
    )
  ) {
    return;
  }
  if (end.epochMilliseconds <= start.epochMilliseconds || end.epochMilliseconds - start.epochMilliseconds > 86400000) {
    throw new Error("Choose an end time after the start and within 24 hours.");
  }
  const duplicate = job.shifts.some(
    (s) =>
      s.id !== shift?.id &&
      Date.parse(s.startsAt) === start.epochMilliseconds &&
      Date.parse(s.endsAt) === end.epochMilliseconds,
  );
  if (
    duplicate &&
    (!shift || moved) &&
    !confirm(
      "This job already has a shift at those times. You can edit its capacity instead. Save a separate shift anyway?",
    )
  ) {
    return;
  }
  const result = await client.request(G.SaveShiftDocument, {
    input: {
      id: shift?.id,
      revision: shift?.revision,
      jobId: job.id,
      startsAt: start.toString(),
      endsAt: end.toString(),
      capacity: Number(f.get("capacity")),
      rules: readRules(f),
      questions: readQuestions(f),
    },
  });
  return result.saveShift.id;
}

export function EventEditor() {
  const { id } = useParams();
  const { organization, viewer, reload, publicDiscoveryEnabled, rsvpsEnabled, approvalsEnabled, waitlistsEnabled } =
    useSession();
  const navigate = useNavigate();
  const location = useLocation() as Location<{ from?: string } | null>;
  const load = useLoad(async () => (id ? client.request(G.EventDocument, { id }) : null), [id]);
  const event = load.data?.event;
  const [editing, setEditing] = useState(id ? "" : "event");
  const [error, setError] = useState("");
  const [uncovered, setUncovered] = useState(false);
  const [saved, setSaved] = useState<{ key: string; text: string }>();
  const [busy, setBusy] = useState(false);
  const editor = useRef<HTMLDivElement>(null);
  const feedback = useRef<HTMLParagraphElement>(null);
  const dirty = () => editor.current?.dataset.unsaved === "true";
  const blocker = useBlocker(dirty);
  useEffect(() => {
    if (blocker.state === "blocked") {
      if (confirm(discard)) {
        blocker.proceed();
      } else {
        blocker.reset();
      }
    }
  }, [blocker]);
  useBeforeUnload((e) => {
    if (dirty()) {
      e.preventDefault();
      e.returnValue = true;
    }
  });
  useEffect(() => {
    if (load.loading || (dirty() && !error)) {
      return;
    }
    const target = feedback.current ?? editor.current?.querySelector<HTMLElement>("form legend");
    target?.focus({ preventScroll: true });
    target?.scrollIntoView({ block: "nearest" });
  }, [editing, saved, error, load.loading]);

  if (load.loading) {
    return <Loader />;
  }
  if (load.error) {
    return <LoadError error={load.error} retry={load.refresh} />;
  }
  if (event ? !event.canManage : !organization.canOrganize) {
    return <Alert>Organizer access is required.</Alert>;
  }

  function change(key: string) {
    if (busy || (dirty() && !confirm(discard))) {
      return;
    }
    if (editor.current) {
      delete editor.current.dataset.unsaved;
    }
    setSaved(undefined);
    setError("");
    setEditing(key);
  }

  function savedHere(key: string) {
    return (
      saved?.key === key && (
        <p className="editor-saved" role="status" tabIndex={-1} ref={feedback}>
          <Check size={17} aria-hidden />
          {saved.text}
        </p>
      )
    );
  }

  async function saveEvent(f: FormData) {
    if (!String(f.get("title")).trim()) {
      throw new Error("Enter an event title.");
    }
    const zone = String(f.get("timezone")).trim();
    if (!supportedZone(zone) || (zone !== "UTC" && !zone.includes("/"))) {
      throw new Error("Choose a timezone such as America/Chicago or UTC.");
    }
    const visibility = String(f.get("visibility") ?? "HIDDEN") as G.Visibility;
    if (!!f.get("latitude") !== !!f.get("longitude")) {
      throw new Error("Enter both venue coordinates or leave both blank.");
    }
    const { Temporal } = await import("@js-temporal/polyfill");
    const day = Temporal.PlainDate.from(String(f.get("date")));
    const start = String(f.get("eventStart"));
    const end = String(f.get("eventEnd"));
    const unchanged =
      event &&
      event.eventDate === day.toString() &&
      zone === event.timezone &&
      localInput(event.startsAt, zone).endsWith(start) &&
      localInput(event.endsAt, zone).endsWith(end);
    let startsAt = event?.startsAt,
      endsAt = event?.endsAt;
    if (!unchanged) {
      try {
        const from = day.toPlainDateTime(start).toZonedDateTime(zone, { disambiguation: "reject" }).toInstant();
        const until = day
          .add({ days: end <= start ? 1 : 0 })
          .toPlainDateTime(end)
          .toZonedDateTime(zone, { disambiguation: "reject" })
          .toInstant();
        startsAt = from.toString();
        endsAt = until.toString();
      } catch {
        throw new Error("A clock change skips or repeats this time. Choose another time.");
      }
    }
    if (event?.published && !unchanged) {
      const movesShifts = event.eventDate !== day.toString() || event.timezone !== zone;
      if (
        !confirm(
          movesShifts
            ? "Move this event? Shifts and supplies will be held for reconfirmation. Pending requests and waitlists will close."
            : "Change event times? Supply providers will need to reconfirm. Unchanged shifts keep their bookings.",
        )
      ) {
        return;
      }
    }
    const result = await saveWithFunding({
      id: event?.id ?? null,
      organizationId:
        event?.organizationId ??
        (organization.organizationId === PERSONAL ? (viewer.personalWorkspaceId ?? null) : organization.organizationId),
      title: String(f.get("title")),
      description: String(f.get("description")),
      location: String(f.get("location")),
      latitude: !publicDiscoveryEnabled
        ? (event?.latitude ?? null)
        : f.get("latitude")
          ? Number(f.get("latitude"))
          : null,
      longitude: !publicDiscoveryEnabled
        ? (event?.longitude ?? null)
        : f.get("longitude")
          ? Number(f.get("longitude"))
          : null,
      discoverable:
        visibility === "PUBLIC" && (publicDiscoveryEnabled ? f.has("discoverable") : (event?.discoverable ?? false)),
      eventDate: day.toString(),
      startsAt,
      endsAt,
      timezone: zone,
      visibility,
      rsvpRules: rsvpsEnabled
        ? {
            enabled: f.has("rsvps"),
            allowGuests: f.has("allowGuests"),
            capacity: f.get("attendanceLimit") ? Number(f.get("attendanceLimit")) : null,
            guestLimit: f.get("guestLimit") ? Number(f.get("guestLimit")) : null,
          }
        : undefined,
      signupOpen: !!event && visibility !== "HIDDEN" && f.has("open"),
      revision: event?.revision ?? null,
    });
    return result?.saveEvent.id;
  }

  async function saveJob(f: FormData, job?: Job) {
    if (!String(f.get("name")).trim()) {
      throw new Error("Enter a job name.");
    }
    const result = await client.request(G.SaveJobDocument, {
      input: {
        id: job?.id,
        revision: job?.revision,
        eventId: id!,
        name: String(f.get("name")),
        description: String(f.get("description")),
        eligibility: String(f.get("eligibility")),
        rules: readRules(f),
        questions: readQuestions(f),
      },
    });
    return result.saveJob.id;
  }

  async function deleteDraft(draft: Event) {
    if (busy || !confirm("Delete this draft and its jobs, shifts and supply requests? This cannot be undone.")) {
      return;
    }
    setBusy(true);
    try {
      await client.request(G.DeleteDraftDocument, { id: draft.id, revision: draft.revision });
      if (editor.current) {
        delete editor.current.dataset.unsaved;
      }
      void navigate("/events", { replace: true });
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }

  async function remove(job: Job, shift?: Shift) {
    const target = shift
      ? "the " + time.formatRange(new Date(shift.startsAt), new Date(shift.endsAt)) + " shift for " + job.name
      : job.name + (job.shifts.length ? " and all its shifts (" + job.shifts.length + ")" : "");
    if (busy || !confirm("Delete " + target + " from this date? This cannot be undone.")) {
      return;
    }
    setBusy(true);
    setError("");
    try {
      if (shift) {
        await client.request(G.DeleteShiftDocument, {
          id: shift.id,
          revision: shift.revision,
        });
      } else {
        await client.request(G.DeleteJobDocument, {
          id: job.id,
          revision: job.revision,
          shifts: job.shifts.map(({ id, revision }) => ({ id, revision })),
        });
      }
      if (editor.current) {
        delete editor.current.dataset.unsaved;
      }
      setEditing("");
      setSaved({
        key: shift ? job.id : "schedule",
        text: shift ? "Shift deleted." : "Job deleted.",
      });
      load.refresh();
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }

  function form(
    title: string,
    action: string,
    fields: ReactNode,
    send: (f: FormData) => Promise<string | undefined>,
    notice: string,
    deletion?: { label: string; run: () => Promise<void> },
  ) {
    async function submit(e: FormEvent<HTMLFormElement>) {
      e.preventDefault();
      const f = new FormData(e.currentTarget);
      setUncovered(false);
      setError("");
      setBusy(true);
      try {
        const key = await send(f);
        if (!key) {
          return;
        }
        if (editor.current) {
          delete editor.current.dataset.unsaved;
        }
        setEditing("");
        setSaved({ key, text: notice });
        if (!id) {
          if (organization.organizationId === PERSONAL && !viewer.personalWorkspaceId) {
            reload();
          }
          void navigate("/events/" + key + "/edit", { replace: true, state: location.state });
        } else {
          load.refresh();
        }
      } catch (e) {
        setUncovered(errorCode(e) === "COVERAGE_REQUIRED");
        setError(message(e));
      } finally {
        setBusy(false);
      }
    }
    return (
      <form
        className="editor-form"
        key={editing}
        onSubmit={submit}
        onClickCapture={(e) => {
          if (editor.current && (e.target as HTMLElement).closest(".question-stack button")) {
            editor.current.dataset.unsaved = "true";
          }
        }}
        onChange={() => {
          if (editor.current) {
            editor.current.dataset.unsaved = "true";
          }
          setError("");
        }}
      >
        <fieldset disabled={busy}>
          <legend tabIndex={-1}>{title}</legend>
          {fields}
          {error && (
            <p className="alert" role="alert" tabIndex={-1} ref={feedback}>
              {error}{" "}
              {uncovered && <FundingHelp organizationId={event?.organizationId ?? organization.organizationId} />}
            </p>
          )}
          <div className="action-row">
            <button type="submit" className="primary">
              {busy ? "Saving…" : action}
            </button>
            {event && (
              <button type="button" onClick={() => change("")}>
                Cancel
              </button>
            )}
            {deletion && (
              <button type="button" className="editor-delete" onClick={deletion.run}>
                <Trash2 size={16} aria-hidden /> {deletion.label}
              </button>
            )}
          </div>
        </fieldset>
      </form>
    );
  }

  if (event?.cancelled) {
    return (
      <section className="panel">
        <h1>Event cancelled</h1>
        <Link to={"/events/" + event.id}>View event</Link>
      </section>
    );
  }
  const shifts = event?.jobs.flatMap((j) => j.shifts) ?? [];
  const hasBookings = shifts.some((s) => s.filled > 0);
  const zoneOk = !event || supportedZone(event.timezone);
  const time = new Intl.DateTimeFormat(undefined, {
    hour: "numeric",
    minute: "2-digit",
    timeZone: zoneOk ? event?.timezone : "UTC",
  });

  function schedule(event: Event, job: Job) {
    const booked = job.shifts.some((s) => s.filled > 0);
    const adding = editing === "new-" + job.id;
    return (
      <section key={job.id} className="panel editor-job" aria-labelledby={"job-" + job.id}>
        <div className="editor-line">
          <h3 id={"job-" + job.id}>{job.name}</h3>
          <div className="editor-tools">
            {booked && (approvalsEnabled || waitlistsEnabled) && editing !== job.id && (
              <button type="button" onClick={() => change(job.id)}>
                Signup settings
              </button>
            )}
            {!booked && editing !== job.id && (
              <button type="button" aria-label={"Edit job " + job.name} onClick={() => change(job.id)}>
                <Pencil size={15} aria-hidden /> Edit job
              </button>
            )}
            {zoneOk && !adding && (
              <button type="button" aria-label={"Add shift for " + job.name} onClick={() => change("new-" + job.id)}>
                <Plus size={16} aria-hidden /> Add shift
              </button>
            )}
          </div>
        </div>
        {savedHere(job.id)}
        {editing === job.id ? (
          booked ? (
            form(
              "Signup settings",
              "Save settings",
              <QueueFields rules={job.rules} />,
              async (f) => {
                const result = await client.request(G.SaveJobDocument, {
                  input: {
                    id: job.id,
                    eventId: job.eventId,
                    name: job.name,
                    description: job.description,
                    eligibility: job.eligibility,
                    revision: job.revision,
                    questions: null,
                    rules: readRules(f),
                  },
                });
                return result.saveJob.id;
              },
              "Signup settings saved.",
            )
          ) : (
            form("Edit job", "Save job", <JobFields job={job} />, (f) => saveJob(f, job), "Job saved.", {
              label: "Delete job",
              run: () => remove(job),
            })
          )
        ) : (
          <>
            {job.description && <p className="muted small">{job.description}</p>}
            {job.eligibility && <p className="small">Eligibility · {job.eligibility}</p>}
            <QuestionSummary questions={job.questions} />
          </>
        )}
        {!job.shifts.length && !adding && <p className="muted small">No shifts yet.</p>}
        {job.shifts.map((s) => {
          const range = time.formatRange(new Date(s.startsAt), new Date(s.endsAt));
          return (
            <div key={s.id} className="editor-slot">
              {editing === s.id ? (
                form(
                  "Edit shift · " + job.name,
                  "Save shift",
                  <ShiftFields event={event} job={job} shift={s} />,
                  (f) => saveShift(f, event, job, s),
                  "Shift saved.",
                  s.filled ? undefined : { label: "Delete shift", run: () => remove(job, s) },
                )
              ) : (
                <div className="editor-slot-summary">
                  <strong>{range}</strong>
                  <span>{s.cancelled ? "Cancelled" : s.filled + " of " + s.capacity + " filled"}</span>
                  {!s.cancelled && zoneOk && (
                    <button
                      type="button"
                      aria-label={"Edit shift for " + job.name + " " + range}
                      onClick={() => change(s.id)}
                    >
                      <Pencil size={15} aria-hidden /> Edit
                    </button>
                  )}
                </div>
              )}
              {editing !== s.id && <QuestionSummary questions={s.questions} />}
              {savedHere(s.id)}
            </div>
          );
        })}
        {adding &&
          form(
            "Add a shift · " + job.name,
            "Add shift",
            <ShiftFields event={event} job={job} />,
            (f) => saveShift(f, event, job),
            "Shift saved.",
          )}
      </section>
    );
  }

  return (
    <div className="event-editor" ref={editor}>
      <BackLink
        state={event ? location.state : undefined}
        to={event ? "/events/" + event.id : (location.state?.from ?? "/")}
      >
        <ArrowLeft size={16} aria-hidden /> {event ? "View event" : "All events"}
      </BackLink>
      <div className="page-heading">
        <h1>{event ? "Edit event" : "Create an event"}</h1>
        {viewer.personalHostingEnabled && (
          <p>
            Hosting as{" "}
            <strong>
              {event?.organizationName ??
                (organization.organizationId === PERSONAL ? viewer.displayName : organization.organizationName)}
            </strong>
          </p>
        )}
      </div>
      <section className="panel editor-details">
        {event && editing !== "event" ? (
          <>
            <div className="editor-line">
              <h2>{event.title}</h2>
              <button type="button" onClick={() => change("event")}>
                <Pencil size={16} aria-hidden /> Edit details
              </button>
            </div>
            <p className="editor-date">
              <CalendarDays size={16} aria-hidden />
              {dateLabel(event.eventDate)} · {event.timezone}
            </p>
            {event.location && <p className="small muted">{event.location}</p>}
            <p className="editor-visibility">
              {event.visibility === "HIDDEN"
                ? "Draft"
                : event.visibility === "PRIVATE"
                  ? "Published · Private"
                  : event.discoverable && publicDiscoveryEnabled
                    ? "Public · listed"
                    : "Public · unlisted"}
              {" · "}
              {event.signupOpen ? "Signup open" : "Signup closed"}
            </p>
            {!editing && <OpenSignups event={event} onChanged={load.refresh} />}
            {savedHere(event.id)}
          </>
        ) : (
          form(
            "Event details",
            "Save event",
            <DetailsFields event={event} />,
            saveEvent,
            "Event saved.",
            event && !event.firstPublishedAt ? { label: "Delete draft", run: () => deleteDraft(event) } : undefined,
          )
        )}
      </section>
      {event && (
        <>
          <div className="editor-line editor-schedule-heading">
            <div>
              <h2>Jobs &amp; shifts</h2>
              <p className="small muted">
                <Clock3 size={15} aria-hidden /> {shifts.length} {shifts.length === 1 ? "shift" : "shifts"} ·{" "}
                {zoneOk ? event.timezone : "UTC"}
              </p>
            </div>
            {editing !== "new-job" && (
              <button type="button" className="primary" onClick={() => change("new-job")}>
                <Plus size={18} aria-hidden /> New job
              </button>
            )}
          </div>
          {savedHere("schedule")}
          {hasBookings && (
            <p className="info editor-lock">
              <LockKeyhole size={18} aria-hidden />
              You can add jobs and shifts or change capacity. To edit a booked job or delete a booked shift, remove its
              registrations first.
            </p>
          )}
          {!zoneOk && <p className="info">Timezone unavailable. Times are shown in UTC. Shift editing is disabled.</p>}
          {editing === "new-job" && (
            <section className="panel">
              {form("Add a job", "Add job", <JobFields />, (f) => saveJob(f), "Job saved.")}
            </section>
          )}
          {!event.jobs.length && editing !== "new-job" && (
            <p className="small muted">Add a job for each kind of work, then set its shift times and capacity.</p>
          )}
          {event.jobs.map((job) => schedule(event, job))}
        </>
      )}
    </div>
  );
}
