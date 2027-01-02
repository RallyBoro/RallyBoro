import { InvitationPreferences } from "./MemberInvitations";
import { Link } from "react-router-dom";
import { detachBrowser, PushSettings } from "./PushSettings";
import { CancellationInbox } from "./Cancellations";
import { ContactSettings } from "./Contacts";
import { useContext, useState, type FormEvent } from "react";
import { client, csrf, message } from "../api";
import { Session, CopyButton, Alert, passwordError } from "../ui";
import * as G from "../generated";
import { RecoveryEmail } from "./RecoveryEmail";
import { SignInMethods } from "./SocialLogin";
export function Account({
  accountId,
  externalMessagingRequired,
  emailEnabled,
  minimum,
  onChanged,
}: {
  accountId: string;
  externalMessagingRequired: boolean;
  emailEnabled: boolean;
  minimum: number;
  onChanged: () => void;
}) {
  const session = useContext(Session);
  const [emailVersion, setEmailVersion] = useState(0);
  const [password, setPassword] = useState(false);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [recoveryKey, setRecoveryKey] = useState("");
  async function change(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    const problem = passwordError(String(f.get("new")), minimum);
    if (problem) {
      return setError(problem);
    }
    setBusy(true);
    setError("");
    try {
      await client.request(G.ChangePasswordDocument, {
        currentPassword: String(f.get("current")),
        newPassword: String(f.get("new")),
      });
      const token = await csrf();
      await fetch("/auth/logout", {
        method: "POST",
        headers: { [token.headerName]: token.token },
      });
      void detachBrowser();
      onChanged();
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  async function rotate(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    setBusy(true);
    setError("");
    try {
      const result = await client.request(G.RotateRecoveryKeyDocument, {
        currentPassword: String(f.get("current")),
      });
      setRecoveryKey(result.rotateRecoveryKey);
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  return (
    <div className="settings-page">
      <div className="page-heading">
        <h1>Account</h1>
        <Link to="/account/import">Import guest commitments</Link>
      </div>
      <SignInMethods onPassword={setPassword} />
      <ContactSettings />
      {session?.memberInvitationsEnabled && <InvitationPreferences key={emailVersion} />}
      <CancellationInbox preferences />
      <PushSettings />
      <details className="panel">
        <summary>Account ID</summary>
        <p>{accountId}</p>
        <CopyButton value={accountId} label="Copy account ID" />
      </details>
      {password && (
        <>
          {emailEnabled && (
            <RecoveryEmail changed={() => setEmailVersion((v) => v + 1)} required={externalMessagingRequired} />
          )}
          {error && <Alert>{error}</Alert>}
          <form className="panel" onSubmit={change}>
            <h2>Change password</h2>
            <label>
              Current password
              <input name="current" type="password" autoComplete="current-password" required />
            </label>
            <label>
              New password
              <input name="new" type="password" autoComplete="new-password" required />
            </label>
            <p className="small muted">
              Use at least {minimum} characters. Changing your password signs out existing local sessions and revokes
              your API keys and calendar link. {!externalMessagingRequired && "Your saved recovery key stays valid."}
            </p>
            <button className="primary" disabled={busy}>
              {busy ? "Saving…" : "Change password and sign out"}
            </button>
          </form>
          {!externalMessagingRequired && (
            <form className="panel" onSubmit={rotate}>
              <h2>Replace recovery key</h2>
              <p>Use this if you lost your saved key or haven’t saved one yet. The previous key will stop working.</p>
              <label>
                Password to replace recovery key
                <input name="current" type="password" autoComplete="current-password" required />
              </label>
              <button disabled={busy}>Replace recovery key</button>
            </form>
          )}
          {recoveryKey && (
            <section className="panel">
              <h2>Save your recovery key</h2>
              <p>Shown once. Store it privately before leaving this page.</p>
              <textarea
                aria-label="New recovery key"
                readOnly
                value={recoveryKey}
                onFocus={(e) => e.currentTarget.select()}
              />
              <CopyButton value={recoveryKey} label="Copy recovery key" />
              <button onClick={() => setRecoveryKey("")}>Dismiss recovery key</button>
            </section>
          )}
        </>
      )}
      <DeleteAccount />
    </div>
  );
}

function DeleteAccount() {
  const [preview, setPreview] = useState<G.AccountDeletionPreviewQuery["accountDeletionPreview"]>();
  const [acknowledgeBilling, setAcknowledgeBilling] = useState(false);
  const billing = preview?.personalBilling;
  const [confirmation, setConfirmation] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  async function review() {
    setBusy(true);
    setError("");
    setAcknowledgeBilling(false);
    setConfirmation("");
    try {
      setPreview((await client.request(G.AccountDeletionPreviewDocument)).accountDeletionPreview);
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  async function remove(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!preview || busy || confirmation !== "DELETE") {
      return;
    }
    setBusy(true);
    try {
      await client.request(G.DeleteAccountDocument, { version: preview.version, confirmation, acknowledgeBilling });
      void detachBrowser();
      window.location.replace("/login");
    } catch (failure) {
      setPreview(undefined);
      setError(message(failure));
      setBusy(false);
    }
  }
  const blocked = preview?.administrator || preview?.organizations.some((group) => group.soleOwner);
  return (
    <section className="panel">
      <h2>Delete account</h2>
      <p>
        Deletion is permanent. You’ll be signed out on every device. Your API keys, calendar link and sign-in methods
        will stop working.
      </p>
      {error && <Alert>{error}</Alert>}
      {!preview ? (
        <button disabled={busy} onClick={review}>
          Review account deletion
        </button>
      ) : (
        <form onSubmit={remove}>
          <p>
            We’ll remove your personal details and answers. Completed participation and audit history will remain under
            “Former volunteer”. Creating another account won’t restore access.
          </p>
          <h3>Commitments to release</h3>
          <p>This includes work already in progress and commitments awaiting reconfirmation.</p>
          <ul>
            {preview.personalEvents > 0 && <li>Personal events that will be cancelled: {preview.personalEvents}</li>}
            <li>Shifts: {preview.shifts}</li>
            <li>Applications and waitlist entries: {preview.requests}</li>
            <li>Supply commitments: {preview.supplies}</li>
            {preview.rsvps > 0 && <li>RSVPs: {preview.rsvps}</li>}
          </ul>
          {preview.organizations.length > 0 && (
            <>
              <h3>Organizations you’ll leave</h3>
              <ul>
                {preview.organizations.map((group) => (
                  <li key={group.id}>
                    {group.name}
                    {group.soleOwner && (
                      <>
                        {" "}
                        — You’re the only owner.{" "}
                        <Link to="/organizations" state={{ organization: group.id }}>
                          Transfer ownership or add another owner
                        </Link>{" "}
                        before deleting your account.
                      </>
                    )}
                  </li>
                ))}
              </ul>
              <p>Organizations keep their events, credits and passes.</p>
            </>
          )}
          {billing && (
            <section>
              <h3>Personal purchases</h3>
              <p>Available event credits · {billing.credits}</p>
              {billing.creditsFromCancellation > 0 && (
                <p>Credits returned by these cancellations · {billing.creditsFromCancellation}</p>
              )}
              {billing.passExpiresAt && <p>Pass expires {new Date(billing.passExpiresAt).toLocaleString()}</p>}
              {billing.pendingPurchases > 0 && (
                <p>
                  Pending purchases · {billing.pendingPurchases}. Deleting your account won’t stop a payment. If you
                  paid, wait for confirmation before deleting.
                </p>
              )}
              {!blocked && (
                <label className="check">
                  <input
                    type="checkbox"
                    checked={acknowledgeBilling}
                    onChange={(e) => setAcknowledgeBilling(e.target.checked)}
                    required
                  />
                  I understand I’ll lose all personal credits and pass time without a refund, including purchases that
                  complete after deletion.
                </label>
              )}
            </section>
          )}
          {preview.administrator && (
            <Alert>
              Ask the deployment operator to remove your account from the system administrator configuration before
              deletion.
            </Alert>
          )}
          {!blocked && (
            <>
              <p>Confirm within ten minutes of signing in. If more time has passed, sign out and sign back in first.</p>
              <label>
                Type DELETE to confirm
                <input autoComplete="off" value={confirmation} onChange={(e) => setConfirmation(e.target.value)} />
              </label>
            </>
          )}
          <div className="action-row">
            <button type="button" disabled={busy} onClick={() => setPreview(undefined)}>
              Keep my account
            </button>
            {!blocked && (
              <button disabled={busy || confirmation !== "DELETE" || (!!billing && !acknowledgeBilling)}>
                {busy ? "Deleting…" : "Permanently delete account"}
              </button>
            )}
          </div>
        </form>
      )}
    </section>
  );
}
