import { ClaimLink } from "./ManagedGuests";
import { GroupLink, invitationUrl, signupSummary } from "./GroupLink";
import { Activity, useId, useState } from "react";
import { client, message } from "../api";
import * as G from "../generated";
import { useSession, CopyButton, Alert, useLoad, Loader, LoadError, dateLabel } from "../ui";
import { Link, useParams } from "react-router-dom";

export function EventInvite({ onAccepted }: { onAccepted: (id: string) => void }) {
  const { token = "" } = useParams();
  const load = useLoad(() => client.request(G.EventInvitationDocument, { token }), [token]);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  async function accept() {
    setBusy(true);
    setError("");
    try {
      const result = await client.request(G.AcceptEventInvitationDocument, {
        token,
      });
      onAccepted(result.acceptEventInvitation.id);
    } catch (error) {
      setError(message(error));
      load.refresh();
    } finally {
      setBusy(false);
    }
  }
  if (load.loading) {
    return <Loader />;
  }
  if (load.error || !load.data) {
    return (
      <>
        <Alert>This event invitation is unavailable. It may have expired, been withdrawn, or already been used.</Alert>
        <Link to="/">Back to workspace</Link>
      </>
    );
  }
  const invitation = load.data.eventInvitation;
  return (
    <>
      <div className="page-heading">
        <h1>Event invitation</h1>
      </div>
      <section className="panel">
        <h2>{invitation.title}</h2>
        <p>{invitation.organizationName}</p>
        <p>
          {dateLabel(invitation.eventDate)} · {invitation.timezone}
        </p>
        <p>{invitation.location || "Location to be confirmed"}</p>
        <p>{invitation.description}</p>
        {!invitation.signupOpen && <p>Signup is closed. You can still join the event.</p>}
        <p>Accept to view the schedule. This won’t join the organization or reserve a place.</p>
        <p className="small muted">
          {invitation.expiresAt
            ? "Invitation expires " + new Date(invitation.expiresAt).toLocaleString() + "."
            : "This link has no expiry."}
        </p>
        {error && <Alert>{error}</Alert>}
        <button className="primary" disabled={busy} onClick={accept}>
          {busy ? "Accepting…" : "Accept event invitation"}
        </button>
      </section>
    </>
  );
}

export function EventAccess({ event, onChanged }: { event: G.EventFieldsFragment; onChanged: () => void }) {
  const [open, setOpen] = useState(false);
  const [groupPending, setGroupPending] = useState(false);
  const [individualPending, setIndividualPending] = useState(false);
  return (
    <section className="panel">
      <button
        aria-expanded={open}
        onClick={() => {
          if (
            open &&
            (groupPending || individualPending) &&
            !confirm("Close invitations? Copy any unsaved links first. You can’t retrieve them after closing.")
          ) {
            return;
          }
          setGroupPending(false);
          setIndividualPending(false);
          setOpen(!open);
        }}
      >
        Invite volunteers
      </button>
      {open && (
        <EventAccessDetails
          event={event}
          onChanged={onChanged}
          onGroupChanged={setGroupPending}
          individualPending={individualPending}
          onIndividualChanged={setIndividualPending}
        />
      )}
    </section>
  );
}

const sections = ["Group link", "Individual invites", "Attendees"] as const;
type EventProps = { event: G.EventFieldsFragment; onChanged: () => void };
type LinkChange = (pending: boolean) => void;

function EventAccessDetails({
  event,
  onChanged,
  onGroupChanged,
  individualPending,
  onIndividualChanged,
}: EventProps & {
  onGroupChanged: LinkChange;
  individualPending: boolean;
  onIndividualChanged: LinkChange;
}) {
  const [active, setActive] = useState(0);
  const id = useId();
  return (
    <div className="event-access-details">
      <h2>Event invitations</h2>
      <div className="tabs invite-tabs" role="tablist" aria-label="Event invitations">
        {sections.map((name, i) => (
          <button
            key={name}
            role="tab"
            id={id + "-tab-" + i}
            aria-controls={id + "-panel-" + i}
            aria-selected={active === i}
            tabIndex={active === i ? 0 : -1}
            onClick={() => setActive(i)}
            onKeyDown={(e) => {
              const n = sections.length;
              const next = {
                ArrowLeft: (i + n - 1) % n,
                ArrowRight: (i + 1) % n,
                Home: 0,
                End: n - 1,
              }[e.key];
              if (typeof next !== "number") {
                return;
              }
              e.preventDefault();
              setActive(next);
              document.getElementById(id + "-tab-" + next)?.focus();
            }}
          >
            {name}
          </button>
        ))}
      </div>
      {sections.map((name, i) => (
        <div
          key={name}
          role="tabpanel"
          id={id + "-panel-" + i}
          aria-labelledby={id + "-tab-" + i}
          hidden={i !== active}
        >
          {/* Keep newly issued links in memory across tab changes. */}
          <Activity mode={active === i ? "visible" : "hidden"}>
            {name === "Group link" ? (
              <GroupLink event={event} onLinkChanged={onGroupChanged} />
            ) : name === "Individual invites" ? (
              <IndividualInvites event={event} pending={individualPending} onLinkChanged={onIndividualChanged} />
            ) : (
              <Attendees event={event} onChanged={onChanged} />
            )}
          </Activity>
        </div>
      ))}
    </div>
  );
}

function IndividualInvites({
  event,
  pending,
  onLinkChanged,
}: {
  event: G.EventFieldsFragment;
  pending: boolean;
  onLinkChanged: LinkChange;
}) {
  const [offset, setOffset] = useState(0);
  const invites = useLoad(
    () => client.request(G.EventInvitationsDocument, { eventId: event.id, offset }),
    [event.id, offset],
  );
  const [allowGuests, setAllowGuests] = useState(false);
  const [grant, setGrant] = useState<G.CreateEventInvitationMutation["createEventInvitation"]>();
  const link = grant ? invitationUrl(grant) : "";
  const [error, setError] = useState(""),
    [busy, setBusy] = useState(false);
  async function create() {
    if (
      pending &&
      !confirm("Create another invite? Copy the previous link first. It will still work, but you won’t see it again.")
    ) {
      return;
    }
    setBusy(true);
    setError("");
    try {
      const result = await client.request(G.CreateEventInvitationDocument, {
        eventId: event.id,
        allowGuests,
      });
      setGrant(result.createEventInvitation);
      onLinkChanged(true);
      setOffset(0);
      invites.refresh();
    } catch (error) {
      setError(message(error));
    } finally {
      setBusy(false);
    }
  }
  async function revoke(id: string) {
    if (!confirm(`Revoke invite ${id.slice(0, 8)}? The link will stop working.`)) {
      return;
    }
    setBusy(true);
    setError("");
    try {
      await client.request(G.RevokeEventInvitationDocument, {
        eventId: event.id,
        id,
      });
      if (grant?.invitation.id === id) {
        setGrant(undefined);
        onLinkChanged(false);
      }
      invites.refresh();
    } catch (error) {
      setError(message(error));
    } finally {
      setBusy(false);
    }
  }
  return (
    <>
      {error && <Alert>{error}</Alert>}
      <p>
        Create a separate link for each person. Only the first person to accept can use it. The link expires in seven
        days.
      </p>
      <label className="check">
        <input
          type="checkbox"
          checked={allowGuests}
          disabled={busy}
          onChange={(e) => setAllowGuests(e.target.checked)}
        />
        Allow signup without an account
      </label>
      {event.visibility !== "HIDDEN" && (
        <section className="info" aria-label="Invitation preview">
          <strong>
            {event.title} · {dateLabel(event.eventDate)} · {event.timezone}
          </strong>
          <p>
            {allowGuests ? "Guests or signed-in volunteers can join." : "Sign-in required."} Single use, expires in
            seven days.
          </p>
          <p>{signupSummary(event)} Availability updates automatically.</p>
        </section>
      )}
      {allowGuests && (
        <p className="small muted">
          Anyone holding a guest-enabled link can preview this event before accepting.{" "}
          {event.canAddDates
            ? "Guests can join all visible dates in this series, including dates added later."
            : "This invitation covers only this date."}
        </p>
      )}
      <button className="primary" disabled={busy || event.visibility === "HIDDEN"} onClick={create}>
        Create individual invite
      </button>
      {event.visibility === "HIDDEN" && <p>Make the event private or public before inviting volunteers.</p>}
      {grant && event.visibility !== "HIDDEN" && (
        <div className="info">
          <strong>Invite {grant.invitation.id.slice(0, 8)}</strong> ·{" "}
          {grant.invitation.allowGuests ? "Guest or account" : "Account required"}
          <label>
            Individual invitation link
            <input readOnly value={link} onFocus={(e) => e.currentTarget.select()} />
          </label>
          <CopyButton value={link} onCopied={() => onLinkChanged(false)} />
          <p className="small">Share privately. Copy this link before closing invitations.</p>
        </div>
      )}
      <h3>Individual invites</h3>
      {invites.loading ? (
        <Loader />
      ) : invites.error ? (
        <LoadError error={invites.error} retry={invites.refresh} />
      ) : (
        <>
          {invites.data?.eventInvitations.length === 0 && <p>No individual invites yet.</p>}
          {invites.data?.eventInvitations.map((invitation) => (
            <div className="member-row" key={invitation.id}>
              <span>
                <strong>Invite {invitation.id.slice(0, 8)}</strong> ·{" "}
                {invitation.status === "ISSUER_REMOVED" ? "issuer lost access" : invitation.status.toLowerCase()} ·{" "}
                {invitation.allowGuests ? "Guest or account" : "Account required"}{" "}
                {invitation.expiresAt && "· Expires " + new Date(invitation.expiresAt).toLocaleString()}
              </span>
              {invitation.status === "AVAILABLE" && (
                <button disabled={busy} onClick={() => revoke(invitation.id)}>
                  Revoke invitation
                </button>
              )}
            </div>
          ))}
          {(offset > 0 || invites.data?.eventInvitations.length === 25) && (
            <div className="pagination">
              <button disabled={!offset} onClick={() => setOffset(Math.max(0, offset - 25))}>
                Previous invitations
              </button>
              <button
                disabled={(invites.data?.eventInvitations.length ?? 0) < 25}
                onClick={() => setOffset(offset + 25)}
              >
                Next invitations
              </button>
            </div>
          )}
        </>
      )}
    </>
  );
}
function Attendees({ event, onChanged }: EventProps) {
  const owner = useSession().viewer.personalWorkspaceId === event.organizationId;
  const [attendeeOffset, setAttendeeOffset] = useState(0);
  const [busy, setBusy] = useState(false),
    [error, setError] = useState("");
  const people = useLoad(
    () =>
      client.request(G.EventAttendeesDocument, {
        eventId: event.id,
        offset: attendeeOffset,
      }),
    [event.id, attendeeOffset],
  );
  async function changeCohost(userId: string, name: string, enabled: boolean) {
    if (
      !confirm(
        enabled ? "Allow " + name + " to manage this event only?" : "Remove " + name + " as co-host of this event?",
      )
    ) {
      return;
    }
    setBusy(true);
    setError("");
    try {
      await client.request(G.SetPersonalCohostDocument, { eventId: event.id, userId, enabled });
      people.refresh();
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  async function remove(userId: string, reference: string) {
    if (
      !confirm(
        `Remove event access for ${reference}? Existing registrations remain until cancelled or removed separately.`,
      )
    ) {
      return;
    }
    setBusy(true);
    setError("");
    try {
      await client.request(G.RemoveEventAttendeeDocument, {
        eventId: event.id,
        userId,
      });
      people.refresh();
      onChanged();
    } catch (error) {
      setError(message(error));
    } finally {
      setBusy(false);
    }
  }
  return (
    <>
      {error && <Alert>{error}</Alert>}
      <h3>Invited attendees</h3>
      <p className="small muted">
        Manage access granted by group links and individual invites here. Removing event access blocks new signups. It
        preserves existing registrations and cancellation access. Organization membership is independent.
      </p>
      {people.loading ? (
        <Loader />
      ) : people.error ? (
        <LoadError error={people.error} retry={people.refresh} />
      ) : (
        <>
          {people.data?.eventAttendees.length === 0 && <p>No invited attendees yet.</p>}
          {people.data?.eventAttendees.map((person) => (
            <div className="member-row" key={person.id}>
              <strong>{person.displayName}</strong>
              <small>Event reference · {person.reference}</small>
              {person.guest && <span>{person.managed ? "Managed guest" : "Guest"}</span>}
              {person.canIssueClaim && <ClaimLink eventId={event.id} userId={person.id} />}
              {person.cohost && <span>Co-host</span>}
              {owner && !person.guest && (
                <button disabled={busy} onClick={() => changeCohost(person.id, person.displayName, !person.cohost)}>
                  {person.cohost ? "Remove co-host" : "Make co-host"}
                </button>
              )}
              {!person.cohost && (
                <button disabled={busy} onClick={() => remove(person.id, person.reference)}>
                  Remove event access
                </button>
              )}
            </div>
          ))}
          {(attendeeOffset > 0 || people.data?.eventAttendees.length === 25) && (
            <div className="pagination">
              <button disabled={!attendeeOffset} onClick={() => setAttendeeOffset(Math.max(0, attendeeOffset - 25))}>
                Previous attendees
              </button>
              <button
                disabled={(people.data?.eventAttendees.length ?? 0) < 25}
                onClick={() => setAttendeeOffset(attendeeOffset + 25)}
              >
                Next attendees
              </button>
            </div>
          )}
        </>
      )}
    </>
  );
}
