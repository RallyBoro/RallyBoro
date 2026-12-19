import { GroupLink, invitationUrl, signupSummary } from "./GroupLink";
import { useState } from "react";
import { client, message } from "../api";
import * as G from "../generated";
import {
  CopyButton,
  Alert,
  useLoad,
  Loader,
  LoadError,
  dateLabel,
} from "../ui";
import { Link, useParams } from "react-router-dom";

export function EventInvite({
  onAccepted,
}: {
  onAccepted: (id: string) => void;
}) {
  const { token = "" } = useParams();
  const load = useLoad(
    () => client.request(G.EventInvitationDocument, { token }),
    [token],
  );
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
  if (load.loading) return <Loader />;
  if (load.error || !load.data)
    return (
      <>
        <Alert>
          This event invitation is unavailable. It may have expired, been
          withdrawn, or already been used.
        </Alert>
        <Link to="/">Back to workspace</Link>
      </>
    );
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
        {!invitation.signupOpen && (
          <p>Signup is closed. You can still join the event.</p>
        )}
        <p>
          Accept to view the schedule. This won’t join the organization or
          reserve a place.
        </p>
        <p className="small muted">
          {invitation.expiresAt
            ? "Invitation expires " +
              new Date(invitation.expiresAt).toLocaleString() +
              "."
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

export function EventAccess({
  event,
  onChanged,
}: {
  event: G.EventFieldsFragment;
  onChanged: () => void;
}) {
  const [open, setOpen] = useState(false);
  const [missingCopy, setMissingCopy] = useState(false);
  return (
    <section className="panel">
      <button
        aria-expanded={open}
        onClick={() => {
          if (
            open &&
            missingCopy &&
            !confirm(
              "Close invitations? Save the group link or QR code first. You’ll need to replace it to get another copy.",
            )
          )
            return;
          setMissingCopy(false);
          setOpen(!open);
        }}
      >
        Invite volunteers
      </button>
      {open && (
        <EventAccessDetails
          event={event}
          onChanged={onChanged}
          missingCopy={missingCopy}
          onLinkChanged={setMissingCopy}
        />
      )}
    </section>
  );
}

function EventAccessDetails({
  missingCopy,
  onLinkChanged,
  event,
  onChanged,
}: {
  missingCopy: boolean;
  onLinkChanged: (pending: boolean) => void;
  event: G.EventFieldsFragment;
  onChanged: () => void;
}) {
  const [offset, setOffset] = useState(0),
    [attendeeOffset, setAttendeeOffset] = useState(0);
  const invites = useLoad(
    () =>
      client.request(G.EventInvitationsDocument, { eventId: event.id, offset }),
    [event.id, offset],
  );
  const people = useLoad(
    () =>
      client.request(G.EventAttendeesDocument, {
        eventId: event.id,
        offset: attendeeOffset,
      }),
    [event.id, attendeeOffset],
  );
  const [group, setGroup] = useState(false);
  const [allowGuests, setAllowGuests] = useState(false);
  const [link, setLink] = useState(""),
    [error, setError] = useState(""),
    [busy, setBusy] = useState(false);
  async function create() {
    setBusy(true);
    setError("");
    setLink("");
    try {
      const result = await client.request(G.CreateEventInvitationDocument, {
        eventId: event.id,
        allowGuests,
      });
      setLink(invitationUrl(result.createEventInvitation));
      invites.refresh();
    } catch (error) {
      setError(message(error));
    } finally {
      setBusy(false);
    }
  }
  async function revoke(id: string) {
    setBusy(true);
    setError("");
    try {
      await client.request(G.RevokeEventInvitationDocument, {
        eventId: event.id,
        id,
      });
      setLink("");
      invites.refresh();
    } catch (error) {
      setError(message(error));
    } finally {
      setBusy(false);
    }
  }
  async function remove(userId: string, reference: string) {
    if (
      !confirm(
        `Remove event access for ${reference}? Existing registrations remain until cancelled or removed separately.`,
      )
    )
      return;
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
    <div className="event-access-details">
      <h2>Event invitations</h2>
      <label>
        Invitation type
        <select
          value={group ? "group" : "individual"}
          disabled={busy}
          onChange={(e) => {
            if (
              missingCopy &&
              !confirm(
                "Switch invitation type? Save your group link or QR code before leaving.",
              )
            )
              return;
            onLinkChanged(false);
            setGroup(e.target.value === "group");
          }}
        >
          <option value="individual">One person · single use</option>
          <option value="group">Group · reusable link and QR code</option>
        </select>
      </label>
      {error && <Alert>{error}</Alert>}
      {group ? (
        <GroupLink key={event.id} event={event} onLinkChanged={onLinkChanged} />
      ) : (
        <>
          <p>
            Share one invitation per person. An account is required unless you
            enable guest signup below. Neither path joins the organization.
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
                {allowGuests
                  ? "Guests or signed-in volunteers can join."
                  : "Sign-in required."}{" "}
                Single use, expires in seven days.
              </p>
              <p>
                {signupSummary(event)} Reload the event to refresh availability.
              </p>
            </section>
          )}
          {allowGuests && (
            <p className="small muted">
              Anyone holding a guest-enabled link can preview this event before
              accepting. Your event's visibility setting still applies.
            </p>
          )}
          <button
            className="primary"
            disabled={busy || event.visibility === "HIDDEN"}
            onClick={create}
          >
            Create event invitation
          </button>
          {event.visibility === "HIDDEN" && (
            <p>Make the event private or public before inviting volunteers.</p>
          )}
          {link && (
            <div className="info">
              <label>
                Event invitation link
                <input
                  readOnly
                  value={link}
                  onFocus={(e) => e.currentTarget.select()}
                />
              </label>
              <CopyButton value={link} />
              <p className="small">
                Share privately. Single-use, expires in seven days. The link is
                shown only here.
              </p>
            </div>
          )}
          {invites.loading ? (
            <Loader />
          ) : invites.error ? (
            <LoadError error={invites.error} retry={invites.refresh} />
          ) : (
            <>
              {invites.data?.eventInvitations.length === 0 && (
                <p>No invitations yet.</p>
              )}
              {invites.data?.eventInvitations.map((invitation) => (
                <div className="member-row" key={invitation.id}>
                  <span>
                    {invitation.status} ·{" "}
                    {invitation.allowGuests
                      ? "Guest or account"
                      : "Account required"}{" "}
                    {invitation.expiresAt &&
                      "· Expires " +
                        new Date(invitation.expiresAt).toLocaleString()}
                  </span>
                  {invitation.status === "AVAILABLE" && (
                    <button
                      disabled={busy}
                      onClick={() => revoke(invitation.id)}
                    >
                      Revoke invitation
                    </button>
                  )}
                </div>
              ))}
              <div className="pagination">
                <button
                  disabled={!offset}
                  onClick={() => setOffset(Math.max(0, offset - 25))}
                >
                  Previous invitations
                </button>
                <button
                  disabled={(invites.data?.eventInvitations.length ?? 0) < 25}
                  onClick={() => setOffset(offset + 25)}
                >
                  Next invitations
                </button>
              </div>
            </>
          )}
        </>
      )}
      <h2>Invited attendees</h2>
      <p className="small muted">
        Removing event access blocks new signups. It preserves existing
        registrations and cancellation access. Organization membership is
        independent.
      </p>
      {people.loading ? (
        <Loader />
      ) : people.error ? (
        <LoadError error={people.error} retry={people.refresh} />
      ) : (
        <>
          {people.data?.eventAttendees.length === 0 && (
            <p>No invited attendees yet.</p>
          )}
          {people.data?.eventAttendees.map((person) => (
            <div className="member-row" key={person.id}>
              <strong>{person.displayName}</strong>
              <small>Event reference · {person.reference}</small>
              {person.guest && <span>Guest</span>}
              <button
                disabled={busy}
                onClick={() => remove(person.id, person.reference)}
              >
                Remove event access
              </button>
            </div>
          ))}
          <div className="pagination">
            <button
              disabled={!attendeeOffset}
              onClick={() =>
                setAttendeeOffset(Math.max(0, attendeeOffset - 25))
              }
            >
              Previous attendees
            </button>
            <button
              disabled={(people.data?.eventAttendees.length ?? 0) < 25}
              onClick={() => setAttendeeOffset(attendeeOffset + 25)}
            >
              Next attendees
            </button>
          </div>
        </>
      )}
    </div>
  );
}
