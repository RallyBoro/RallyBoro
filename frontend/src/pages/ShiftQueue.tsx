import { useContext, useState } from "react";
import { client, message } from "../api";
import * as G from "../generated";
import { Alert, Session, useSession, useLoad } from "../ui";
import { useSignupQuestions } from "./Questions";

type Rules = G.SlotFragment["rules"];
export function QueueFields({ rules, shift = false }: { rules?: Rules; shift?: boolean }) {
  const { approvalsEnabled, waitlistsEnabled } = useSession();
  if (!approvalsEnabled && !waitlistsEnabled) {
    return null;
  }
  function option(key: keyof Rules, title: string) {
    const current = rules?.[key];
    return (
      <label>
        {title}
        <select name={key} defaultValue={current == null ? (shift ? "" : "false") : String(current)}>
          {shift && <option value="">Use job setting</option>}
          <option value="true">Yes</option>
          <option value="false">No</option>
        </select>
      </label>
    );
  }
  return (
    <fieldset>
      <legend>Shift signup</legend>
      {approvalsEnabled && option("approvalRequired", "Require approval")}
      {waitlistsEnabled && option("waitlistEnabled", "Allow waitlist")}
    </fieldset>
  );
}
export function readRules(form: FormData) {
  function value(key: string) {
    return form.get(key) ? form.get(key) === "true" : null;
  }
  return { approvalRequired: value("approvalRequired"), waitlistEnabled: value("waitlistEnabled") };
}

type Info = G.QueueDetailsFragment;
export function queued(info: Info | null | undefined, remaining: number) {
  return !!info && (!!info.mine || (remaining ? info.approvalRequired : info.waitlistEnabled));
}
export function Counts({ info }: { info?: Info | null }) {
  return info ? (
    <p className="muted">
      {info.pending} pending · {info.waiting} waitlisted
    </p>
  ) : null;
}
function consent(hours: number) {
  return (
    "Automatically confirm me if a place opens at least " +
    hours +
    " hours before the shift. I’ll receive a confirmation email."
  );
}
function GuestEmail({ change }: { change: (value: string) => void }) {
  return (
    <label>
      Verify your guest address for this shift
      <input type="email" autoComplete="email" onChange={(e) => change(e.target.value)} />
    </label>
  );
}
export function Apply({
  info,
  job,
  shift,
  returnKey,
  changed,
  disabled,
  started,
}: {
  info?: Info | null;
  job: G.JobFieldsFragment;
  shift: G.SlotFragment;
  returnKey?: string;
  changed: () => void;
  disabled: boolean;
  started: boolean;
}) {
  const [automatic, setAutomatic] = useState(false);
  const [email, setEmail] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [requestId, setRequestId] = useState(() => crypto.randomUUID());
  const label = info?.approvalRequired ? "Apply for shift" : "Join waitlist";
  const { signup, dialog } = useSignupQuestions(
    [job],
    async (shiftId, answers) => {
      setBusy(true);
      setError("");
      try {
        await client.request(G.JoinShiftQueueDocument, {
          shiftId,
          answers,
          requestId,
          automatic,
          guestEmail: automatic ? email : null,
          returnKey,
        });
        changed();
      } catch (e) {
        setError(message(e));
        setRequestId(crypto.randomUUID());
        changed();
      } finally {
        setBusy(false);
      }
    },
    returnKey,
    label,
  );
  if (!info) {
    return null;
  }
  if (info.mine) {
    return <strong>{info.status === "PENDING" ? "Pending approval" : "Waitlisted"} · See My registrations</strong>;
  }
  if ((started || !info.applicationsEnabled) && info.approvalRequired) {
    return <span>Applications closed</span>;
  }
  return (
    <div>
      <p>
        {info.approvalRequired
          ? "Approval is required. Applying does not guarantee a place."
          : "Joining the waitlist does not reserve a place."}
      </p>
      {info.autoAvailable && (
        <>
          <label>
            <input type="checkbox" checked={automatic} onChange={(e) => setAutomatic(e.target.checked)} />
            {consent(info.cutoffHours)}
          </label>
          {automatic && returnKey && <GuestEmail change={setEmail} />}
        </>
      )}
      <button className="primary" disabled={busy || disabled} onClick={() => signup(shift.id)}>
        {label}
      </button>
      {error && <Alert>{error}</Alert>}
      {dialog}
    </div>
  );
}

export function Review({ shiftId, changed, version }: { shiftId: string; changed: () => void; version: unknown }) {
  const [expanded, setExpanded] = useState(false);
  const session = useContext(Session);
  if (!session?.approvalsEnabled && !session?.waitlistsEnabled) {
    return null;
  }
  return (
    <div className="queue-review">
      <button aria-expanded={expanded} onClick={() => setExpanded(!expanded)}>
        {expanded ? "Hide requests" : "Review requests"}
      </button>
      {expanded && <Requests shiftId={shiftId} changed={changed} version={version} />}
    </div>
  );
}
const statuses = {
  PENDING: "Pending approval",
  WAITLISTED: "Waitlisted",
  DECLINED: "Declined",
  CONFIRMED: "Confirmed",
  CANCELLED: "Cancelled",
  WITHDRAWN: "Withdrawn",
};
export function Requests({
  shiftId,
  returnKey,
  changed,
  version,
}: {
  shiftId?: string;
  returnKey?: string;
  changed: () => void;
  version?: unknown;
}) {
  const [page, setPage] = useState(0);
  const session = useContext(Session);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const load = useLoad(
    async () =>
      shiftId
        ? (await client.request(G.ShiftRequestsDocument, { shiftId, page })).shiftRequests
        : (await client.request(G.MyShiftRequestsDocument, { returnKey, page })).myShiftRequests,
    [shiftId, returnKey, page, version],
  );
  async function update(id: string, action: G.QueueAction, guestEmail?: string) {
    const contacted = action === "PROMOTE";
    if (contacted && !confirm("Have you contacted this volunteer and obtained their agreement to take this shift?")) {
      return;
    }
    setError("");
    setBusy(true);
    try {
      await client.request(G.UpdateShiftRequestDocument, { id, action, contacted, guestEmail, returnKey });
      load.refresh();
      changed();
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  if (load.error) {
    return <Alert>{load.error}</Alert>;
  }
  if (!shiftId && !page && !load.data?.length) {
    return null;
  }
  return (
    <section>
      <h3>Shift requests</h3>
      {error && <Alert>{error}</Alert>}
      {!load.data?.length && !load.loading && <p>No requests here.</p>}
      {load.data?.some((row) => row.position) && (
        <p>
          Waitlist positions may change as earlier applications are approved. Position does not guarantee the next
          place.
        </p>
      )}
      {load.data?.map((row) => (
        <article key={row.id}>
          <strong>{shiftId ? row.name : row.eventTitle + " · " + row.jobName}</strong>
          {!shiftId && (
            <p>
              {new Date(row.startsAt).toLocaleString(undefined, { timeZone: row.timezone })} ({row.timezone})
            </p>
          )}
          <p>
            {statuses[row.status]}
            {row.position ? " · #" + row.position : ""}
            {row.conflict ? " · Time conflict" : ""}
          </p>
          {row.emailFailed && <Alert>Confirmation email failed. Contact the volunteer directly.</Alert>}
          {row.answers.map((answer) => (
            <p key={answer.questionId}>
              {answer.prompt} · {answer.values.join(", ")}
            </p>
          ))}
          {shiftId ? (
            <div className="action-row">
              {row.status === "PENDING" && session?.approvalsEnabled && (
                <>
                  <button disabled={busy} onClick={() => void update(row.id, "APPROVE")}>
                    Approve
                  </button>
                  <button disabled={busy} onClick={() => void update(row.id, "DECLINE")}>
                    Decline
                  </button>
                </>
              )}
              {row.status === "WAITLISTED" && session?.waitlistsEnabled && (
                <button disabled={busy} onClick={() => void update(row.id, "PROMOTE")}>
                  Promote with agreement
                </button>
              )}
            </div>
          ) : (
            row.status !== "DECLINED" && (
              <>
                {row.automatic ? (
                  <button disabled={busy} onClick={() => void update(row.id, "OPT_OUT")}>
                    Turn off automatic promotion
                  </button>
                ) : (
                  row.autoAvailable && (
                    <OptIn
                      guest={!!returnKey}
                      disabled={busy}
                      hours={row.cutoffHours}
                      save={(email) => void update(row.id, "OPT_IN", email)}
                    />
                  )
                )}
                <button disabled={busy} onClick={() => void update(row.id, "WITHDRAW")}>
                  Withdraw request
                </button>
              </>
            )
          )}
        </article>
      ))}
      {page > 0 && <button onClick={() => setPage(page - 1)}>Previous requests</button>}
      {load.data?.length === 25 && <button onClick={() => setPage(page + 1)}>More requests</button>}
    </section>
  );
}
function OptIn({
  guest,
  disabled,
  hours,
  save,
}: {
  guest: boolean;
  disabled: boolean;
  hours: number;
  save: (email: string) => void;
}) {
  const [email, setEmail] = useState("");
  return (
    <details>
      <summary>Automatic promotion</summary>
      <p>{consent(hours)}</p>
      {guest && <GuestEmail change={setEmail} />}
      <button disabled={disabled} onClick={() => save(email)}>
        Enable automatic promotion
      </button>
    </details>
  );
}
