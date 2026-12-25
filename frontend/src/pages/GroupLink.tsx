import { useRef, useState } from "react";
import { QRCodeCanvas } from "qrcode.react";
import { client, message } from "../api";
import * as G from "../generated";
import {
  availability,
  CopyButton,
  Alert,
  dateLabel,
  Loader,
  LoadError,
  useLoad,
} from "../ui";

export function invitationUrl(
  grant: G.CreateEventInvitationMutation["createEventInvitation"],
) {
  const path = grant.invitation.allowGuests
    ? "/guest-invite/"
    : "/event-invite/";
  return new URL(path + grant.token, window.location.origin).href;
}

function ShareCode({ url, onSaved }: { url: string; onSaved: () => void }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  function download() {
    if (!canvas.current) return;
    const anchor = document.createElement("a");
    anchor.href = canvas.current.toDataURL("image/png");
    anchor.download = "rallyboro-event.png";
    anchor.click();
    onSaved();
  }
  return (
    <div className="info">
      <label>
        Group signup link
        <input readOnly value={url} onFocus={(e) => e.currentTarget.select()} />
      </label>
      <p className="small">
        Save the link or QR code now. Once you close invitations, you’ll need to
        replace the link to get a new copy.
      </p>
      <QRCodeCanvas
        ref={canvas}
        value={url}
        marginSize={4}
        size={768}
        level="M"
        title="Group signup QR code"
        className="group-qr"
      />
      <div className="action-row">
        <CopyButton value={url} onCopied={onSaved} />
        <button onClick={download}>Download QR code</button>
      </div>
    </div>
  );
}

export function signupSummary(event: G.EventFieldsFragment) {
  if (!event.signupOpen)
    return "Signup is closed. Volunteers can still join the event.";
  const { shifts, active } = availability(event, Date.now());
  if (!shifts.length) return "No shifts have been added yet.";
  if (!active.length) return "All shifts have ended.";
  const count = active.filter((shift) => shift.remaining > 0).length;
  if (!count) return "All remaining shifts are full.";
  return count === 1
    ? "1 shift has openings."
    : count + " shifts have openings.";
}

export function GroupLink({
  event,
  onLinkChanged,
}: {
  event: G.EventFieldsFragment;
  onLinkChanged: (pending: boolean) => void;
}) {
  const eventId = event.id;
  const load = useLoad(
    () => client.request(G.EventShareLinkDocument, { eventId }),
    [eventId],
  );
  const current = load.data?.eventShareLink;
  const [grant, setGrant] =
    useState<G.CreateEventShareLinkMutation["createEventShareLink"]>();
  const [allowGuests, setAllowGuests] = useState(false);
  const [replacing, setReplacing] = useState(false);
  const [days, setDays] = useState("7");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const hidden = event.visibility === "HIDDEN";
  async function change(revoke: boolean) {
    if (
      current &&
      !confirm(
        (revoke ? "Revoke" : "Replace") +
          " this group link? The old link and QR code will stop working. Existing attendees keep access and bookings.",
      )
    )
      return;
    setBusy(true);
    setError("");
    try {
      if (revoke && current) {
        await client.request(G.RevokeEventInvitationDocument, {
          eventId,
          id: current.id,
        });
        setGrant(undefined);
        onLinkChanged(false);
      } else {
        const result = await client.request(G.CreateEventShareLinkDocument, {
          eventId,
          allowGuests,
          expiresInDays: days ? Number(days) : null,
          replaceId: current?.id,
        });
        setGrant(result.createEventShareLink);
        onLinkChanged(true);
      }
      setReplacing(false);
    } catch (e) {
      setError(message(e));
    } finally {
      load.refresh();
      setBusy(false);
    }
  }
  return (
    <>
      <p>
        Share one reusable link or QR code with your whole group. Anyone who
        receives it can join, even if it’s forwarded. This doesn’t change event
        visibility or grant organization membership.
      </p>
      {error && <Alert>{error}</Alert>}
      {grant &&
        !hidden &&
        current?.id === grant.invitation.id &&
        current.status === "AVAILABLE" && (
          <ShareCode
            onSaved={() => onLinkChanged(false)}
            key={grant.invitation.id}
            url={invitationUrl(grant)}
          />
        )}
      {load.loading ? (
        <Loader />
      ) : load.error ? (
        <LoadError error={load.error} retry={load.refresh} />
      ) : (
        <>
          {current && (
            <div className="member-row">
              <strong>
                {current.status === "EXPIRED"
                  ? "Expired group link"
                  : current.status === "ISSUER_REMOVED"
                    ? "Inactive group link"
                    : hidden
                      ? "Paused group link"
                      : "Current group link"}
              </strong>
              <p>
                {current.allowGuests
                  ? "Guests or accounts"
                  : "Account required"}{" "}
                ·{" "}
                {current.expiresAt
                  ? "Expires " + new Date(current.expiresAt).toLocaleString()
                  : "No expiry"}
              </p>
              {!hidden &&
                current.status === "AVAILABLE" &&
                current.id !== grant?.invitation.id && (
                  <p className="small">
                    Use your saved link or QR code. If you lost it, replace the
                    link and share the new one.
                  </p>
                )}
              {!hidden && current.status !== "AVAILABLE" && (
                <p>Replace this link to invite more people.</p>
              )}
              <p className="small muted">
                Replacing or revoking stops new joins through the old link and
                QR code. Existing attendees keep access.
              </p>
              <div className="action-row">
                {!hidden && (
                  <button
                    disabled={busy}
                    aria-expanded={replacing}
                    onClick={() => setReplacing(!replacing)}
                  >
                    {replacing ? "Cancel replacement" : "Replace group link"}
                  </button>
                )}
                <button disabled={busy} onClick={() => change(true)}>
                  Revoke group link
                </button>
              </div>
            </div>
          )}
          {hidden ? (
            <p>Make the event private or public to share it.</p>
          ) : (
            (!current || replacing) && (
              <div className="member-row">
                {current && <h3>Replacement settings</h3>}
                <label>
                  Link expires
                  <select
                    value={days}
                    onChange={(e) => setDays(e.target.value)}
                    disabled={busy}
                  >
                    <option value="1">After 24 hours</option>
                    <option value="7">After 7 days</option>
                    <option value="30">After 30 days</option>
                    <option value="">Never</option>
                  </select>
                </label>
                <label className="check">
                  <input
                    type="checkbox"
                    checked={allowGuests}
                    disabled={busy}
                    onChange={(e) => setAllowGuests(e.target.checked)}
                  />
                  Allow signup without an account
                </label>
                <section className="info" aria-label="Group link preview">
                  <strong>
                    {current ? "Replacement link preview" : "Volunteer preview"}
                  </strong>
                  <p>
                    {event.title} · {dateLabel(event.eventDate)} ·{" "}
                    {event.timezone}
                  </p>
                  <p>
                    {allowGuests
                      ? "Anyone with the link or QR code can preview the event and join as a guest or with an account. One person can create multiple guest entries. Share only with a trusted group."
                      : "Sign-in is required to preview this invitation and join the event."}
                  </p>
                  <p className="small">
                    {signupSummary(event)} Availability updates automatically.
                  </p>
                  {allowGuests && event.canAddDates && (
                    <p>
                      Guests can join all visible dates in this series,
                      including dates added later.
                    </p>
                  )}
                </section>
                <button
                  className="primary"
                  disabled={busy}
                  onClick={() => change(false)}
                >
                  {current ? "Confirm replacement" : "Create group link"}
                </button>
              </div>
            )
          )}
        </>
      )}
    </>
  );
}
