import { useState } from "react";
import { Link } from "react-router-dom";
import { client, message } from "../api";
import * as G from "../generated";
import { Alert, LoadError, Loader, useLoad, useSession } from "../ui";
import { PlanningDialog } from "./PlanningDialog";

export function InvitationPreferences() {
  const { viewer } = useSession();
  const load = useLoad(() => client.request(G.MemberInvitationPreferencesDocument), [], true);
  const settings = load.data?.memberInvitationPreferences;
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  async function change(organizationId: string, subscribed: boolean) {
    setBusy(true);
    setError("");
    try {
      await client.request(G.SetMemberInvitationsDocument, { organizationId, subscribed });
      load.refresh();
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  return (
    <section className="panel">
      <h2>Event invitation emails</h2>
      <p>
        Choose which organizations can invite you to volunteer. This uses your verified recovery email and doesn’t share
        it with organizers.
      </p>
      {error && <Alert>{error}</Alert>}
      {load.error ? (
        <LoadError error={load.error} retry={load.refresh} />
      ) : !settings ? (
        <Loader />
      ) : !settings.verified ? (
        <p>Verify a recovery email to receive event invitations.</p>
      ) : (
        viewer.memberships.map((org) => (
          <label className="check" key={org.organizationId}>
            <input
              type="checkbox"
              checked={settings.subscribed.includes(org.organizationId)}
              disabled={busy || load.refreshing}
              onChange={(e) => change(org.organizationId, e.target.checked)}
            />
            {org.organizationName} · {org.reference}
          </label>
        ))
      )}
    </section>
  );
}

export function Unsubscribe({ value }: { value: string }) {
  const [done, setDone] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  async function unsubscribe() {
    setBusy(true);
    const [consent, token] = value.split(".");
    try {
      await client.request(G.UnsubscribeMemberInvitationsDocument, { consent, token });
      setDone(true);
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  return (
    <main className="settings-page">
      <section className="panel">
        <h1>Event invitation emails</h1>
        {error && <Alert>{error}</Alert>}
        {done ? (
          <p role="status">This subscription has ended.</p>
        ) : (
          <>
            <p>
              Stop event invitations from the organization that sent this email? Your other notifications and
              commitments won’t change.
            </p>
            <button className="primary" disabled={busy} onClick={unsubscribe}>
              Unsubscribe
            </button>
          </>
        )}
        <p>
          <Link to="/">Return to RallyBoro</Link>
        </p>
      </section>
    </main>
  );
}

export function InviteMembers({ eventId, series }: { eventId: string; series: boolean }) {
  const [open, setOpen] = useState(false);
  const [scope, setScope] = useState<G.InvitationScope>("THIS");
  const [sent, setSent] = useState(0);
  const [sending, setSending] = useState(false);
  return (
    <>
      <button
        onClick={() => {
          setSent(0);
          setScope("THIS");
          setOpen(true);
        }}
      >
        Email members
      </button>
      {sent > 0 && (
        <span role="status">
          Invitations queued for {sent} {sent === 1 ? "member" : "members"}.
        </span>
      )}
      {open && (
        <PlanningDialog
          title="Invite members by email"
          close={() => {
            if (!sending) {
              setOpen(false);
            }
          }}
        >
          {series && (
            <label>
              Dates to include
              <select value={scope} disabled={sending} onChange={(e) => setScope(e.target.value as G.InvitationScope)}>
                <option value="THIS">This event only</option>
                <option value="FOLLOWING">This and following events</option>
                <option value="ALL">All upcoming events in this series</option>
              </select>
            </label>
          )}
          <Audience
            key={scope}
            eventId={eventId}
            scope={scope}
            sending={sending}
            setSending={setSending}
            queued={(count) => {
              setSent(count);
              setOpen(false);
            }}
          />
        </PlanningDialog>
      )}
    </>
  );
}

function Audience({
  eventId,
  scope,
  sending,
  setSending,
  queued,
}: {
  eventId: string;
  scope: G.InvitationScope;
  sending: boolean;
  setSending: (value: boolean) => void;
  queued: (count: number) => void;
}) {
  const load = useLoad(() => client.request(G.MemberInvitationPreviewDocument, { eventId, scope }), [eventId, scope]);
  const preview = load.data?.memberInvitationPreview;
  const [all, setAll] = useState(true);
  const [search, setSearch] = useState("");
  const [selected, setSelected] = useState<string[]>([]);
  const [review, setReview] = useState(false);
  const [error, setError] = useState("");
  if (load.error) {
    return <LoadError error={load.error} retry={load.refresh} />;
  }
  if (!preview) {
    return <Loader />;
  }
  const recipients = preview.recipients;
  const matches = recipients.filter((r) =>
    (r.name + " " + r.reference).toLowerCase().includes(search.trim().toLowerCase()),
  );
  const members = recipients.filter((r) => all || selected.includes(r.id)).map((r) => r.id);
  async function send(revision: string) {
    setSending(true);
    setError("");
    try {
      const result = await client.request(G.SendMemberInvitationsDocument, {
        eventId,
        scope,
        allEligible: all,
        members: all ? [] : members,
        revision,
      });
      queued(result.sendMemberInvitations);
    } catch (e) {
      setError(message(e));
      setReview(false);
      setSelected([]);
      load.refresh();
    } finally {
      setSending(false);
    }
  }
  return (
    <>
      {error && <Alert>{error}</Alert>}
      <p>
        Only members who opted in and have a verified email are eligible. We skip dates they’ve already joined or been
        invited to, and members at their daily limit.
      </p>
      {recipients.length === 0 ? (
        <p role="status">No eligible members for these dates.</p>
      ) : review ? (
        <>
          <h3>Review invitation</h3>
          <p>
            Send one private email to each of {members.length} eligible {members.length === 1 ? "member" : "members"}?
            Each email includes only eligible dates and an unsubscribe link.
          </p>
          <div className="invitation-preview">
            <strong>{preview.subject}</strong>
            <p>{preview.body}</p>
          </div>
          <div className="action-row">
            <button disabled={sending} onClick={() => setReview(false)}>
              Back
            </button>
            <button disabled={sending} className="primary" onClick={() => send(preview.revision)}>
              {sending ? "Queuing…" : "Send invitations"}
            </button>
          </div>
        </>
      ) : (
        <>
          <label className="check">
            <input type="radio" name="audience" checked={all} onChange={() => setAll(true)} />
            All eligible members ({recipients.length})
          </label>
          <label className="check">
            <input type="radio" name="audience" checked={!all} onChange={() => setAll(false)} />
            Select members
          </label>
          {!all && (
            <>
              <label>
                Search members
                <input type="search" value={search} onChange={(e) => setSearch(e.target.value)} />
              </label>
              <div className="action-row">
                <button onClick={() => setSelected([...new Set([...selected, ...matches.map((r) => r.id)])])}>
                  Select all matching
                </button>
                <button onClick={() => setSelected([])}>Clear selection</button>
              </div>
              <div className="invitation-recipients">
                {matches.length === 0 && <p>No matching members.</p>}
                {matches.map((r) => (
                  <label className="check" key={r.id}>
                    <input
                      type="checkbox"
                      checked={selected.includes(r.id)}
                      onChange={(e) =>
                        setSelected(e.target.checked ? [...selected, r.id] : selected.filter((id) => id !== r.id))
                      }
                    />
                    {r.name} · {r.reference}
                  </label>
                ))}
              </div>
            </>
          )}
          <button className="primary" disabled={!members.length} onClick={() => setReview(true)}>
            Review invitation ({members.length})
          </button>
        </>
      )}
    </>
  );
}
