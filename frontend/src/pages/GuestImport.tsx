import { useState } from "react";
import { Link } from "react-router-dom";
import { client, message } from "../api";
import * as G from "../generated";
import { Alert } from "../ui";
import { remember, remembered, parseGuestKey } from "./guestKey";

function entries(items: string[]) {
  return (
    <ul>
      {items.map((item, index) => (
        <li key={index}>{item.replaceAll("_", " ")}</li>
      ))}
    </ul>
  );
}

export function GuestImport() {
  const [saved, setSaved] = useState(remembered);
  const [key, setKey] = useState("");
  const [preview, setPreview] = useState<G.GuestImportPreviewQuery["guestImportPreview"]>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [done, setDone] = useState(false);
  const [confirmed, setConfirmed] = useState(false);

  async function review(returnKey: string) {
    if (!returnKey) {
      setError("Enter a private return link for this site, or its return key.");
      return;
    }
    setBusy(true);
    setError("");
    setConfirmed(false);
    try {
      const result = await client.request(G.GuestImportPreviewDocument, { returnKey });
      setKey(returnKey);
      setPreview(result.guestImportPreview);
    } catch (e) {
      setError(message(e));
      setPreview(undefined);
    } finally {
      setBusy(false);
    }
  }

  async function submit() {
    if (!preview || !confirmed) {
      return;
    }
    setBusy(true);
    setError("");
    try {
      await client.request(G.ImportGuestCommitmentsDocument, { returnKey: key, version: preview.version, confirmed });
      if (remembered() === key) {
        remember("");
        setSaved("");
      }
      setDone(true);
      setPreview(undefined);
      setKey("");
    } catch (e) {
      setError(message(e));
      setPreview(undefined);
      setSaved(key);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="settings-page">
      <div className="page-heading">
        <h1>Import guest commitments</h1>
      </div>
      {error && <Alert>{error}</Alert>}
      {done ? (
        <section className="panel">
          <h2>Guest commitments imported</h2>
          <p>Your old guest link is disabled. Use this account to manage your schedule.</p>
          <div className="action-row">
            <Link to="/my-registrations">My registrations</Link>
            <Link to="/invited-events">Invited events</Link>
            <button onClick={() => setDone(false)}>Import another link</button>
          </div>
        </section>
      ) : !preview ? (
        <section className="panel">
          <h2>Review one guest link at a time</h2>
          <p>Only import your own commitments. Nothing moves until you confirm.</p>
          {saved && (
            <button disabled={busy} onClick={() => void review(saved)}>
              Review guest link in this tab
            </button>
          )}
          <form
            onSubmit={(e) => {
              e.preventDefault();
              void review(parseGuestKey(String(new FormData(e.currentTarget).get("key")).trim()));
            }}
          >
            <label>
              Private return link or key
              <input required type="password" autoComplete="off" name="key" />
            </label>
            <button disabled={busy}>Review pasted link</button>
          </form>
          <Link to="/guest">Return to guest access</Link>
        </section>
      ) : (
        <section className="panel">
          <h2>
            Move everything from {preview.guestName} to {preview.accountName}?
          </h2>
          <p>
            Your account name, contact sharing and notification settings will apply. Guest contact details, device
            subscriptions and automatic promotion consent will be cleared.
          </p>
          <h3>Event access</h3>
          {preview.dates.length ? entries(preview.dates) : <p>No remaining event access.</p>}
          {preview.futureDates && <p>Includes new dates added to this series.</p>}
          <h3>Shifts, requests and supplies</h3>
          {preview.commitments.length ? entries(preview.commitments) : <p>No current commitments.</p>}
          <p>History and answers move too. Waitlist positions and outstanding reconfirmations stay in place.</p>
          {preview.conflicts.length ? (
            <>
              <h3>Resolve conflicts before importing</h3>
              {entries(preview.conflicts)}
              <div className="action-row">
                <Link to="/guest" onClick={() => remember(key)}>
                  Manage guest commitments
                </Link>
                <Link to="/my-registrations">Manage account commitments</Link>
                <button disabled={busy} onClick={() => void review(key)}>
                  Check again
                </button>
              </div>
            </>
          ) : (
            <>
              <label className="check">
                <input type="checkbox" checked={confirmed} onChange={(e) => setConfirmed(e.target.checked)} />I
                understand this import is permanent and my guest link will stop working.
              </label>
              <button disabled={busy || !confirmed} onClick={() => void submit()}>
                Confirm import
              </button>
            </>
          )}
          <button
            disabled={busy}
            onClick={() => {
              setPreview(undefined);
              setKey("");
            }}
          >
            Back
          </button>
        </section>
      )}
    </div>
  );
}
