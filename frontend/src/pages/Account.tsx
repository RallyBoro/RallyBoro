import { ContactSettings } from "./Contacts";
import { useState, type FormEvent } from "react";
import { client, csrf, message } from "../api";
import { CopyButton, Alert, passwordError } from "../ui";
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
  const [password, setPassword] = useState(false);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [recoveryKey, setRecoveryKey] = useState("");
  async function change(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    const problem = passwordError(String(f.get("new")), minimum);
    if (problem) return setError(problem);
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
      </div>
      <SignInMethods onPassword={setPassword} />
      <ContactSettings />
      <details className="panel">
        <summary>Account ID</summary>
        <p>{accountId}</p>
        <CopyButton value={accountId} label="Copy account ID" />
      </details>
      {password && (
        <>
          {emailEnabled && (
            <RecoveryEmail required={externalMessagingRequired} />
          )}
          {error && <Alert>{error}</Alert>}
          <form className="panel" onSubmit={change}>
            <h2>Change password</h2>
            <label>
              Current password
              <input
                name="current"
                type="password"
                autoComplete="current-password"
                required
              />
            </label>
            <label>
              New password
              <input
                name="new"
                type="password"
                autoComplete="new-password"
                required
              />
            </label>
            <p className="small muted">
              Use at least {minimum} characters. Changing your password signs
              out existing local sessions and revokes your API keys and calendar
              link.{" "}
              {!externalMessagingRequired &&
                "Your saved recovery key stays valid."}
            </p>
            <button className="primary" disabled={busy}>
              {busy ? "Saving…" : "Change password and sign out"}
            </button>
          </form>
          {!externalMessagingRequired && (
            <form className="panel" onSubmit={rotate}>
              <h2>Replace recovery key</h2>
              <p>
                Use this if you lost your saved key or haven’t saved one yet.
                The previous key will stop working.
              </p>
              <label>
                Password to replace recovery key
                <input
                  name="current"
                  type="password"
                  autoComplete="current-password"
                  required
                />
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
              <button onClick={() => setRecoveryKey("")}>
                Dismiss recovery key
              </button>
            </section>
          )}
        </>
      )}
    </div>
  );
}
