import { useState, type FormEvent } from "react";
import { client, message } from "../api";
import { Alert, useLoad, LoadError, Loader } from "../ui";
import * as G from "../generated";

export function EmailRequest({
  onSent,
  guestInvitation,
}: {
  guestInvitation?: string | null;
  onSent: (email: string) => void;
}) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  async function send(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const email = String(new FormData(e.currentTarget).get("email")).trim();
    setError("");
    setBusy(true);
    try {
      if (guestInvitation !== undefined)
        await client.request(G.RequestGuestCodeDocument, {
          email,
          invitation: guestInvitation,
        });
      else await client.request(G.RequestEmailVerificationDocument, { email });
      onSent(email);
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  return (
    <form onSubmit={send}>
      <p>
        {guestInvitation === undefined
          ? "We’ll use your email for account recovery and security alerts."
          : "Verify your email to access your guest shifts without an account."}{" "}
        Organizers won’t see it.
      </p>
      {error && <Alert>{error}</Alert>}
      <label>
        Email address
        <input
          name="email"
          type="email"
          autoComplete="email"
          maxLength={254}
          required
        />
      </label>
      <button disabled={busy} className="primary">
        {busy ? "Requesting…" : "Send verification code"}
      </button>
    </form>
  );
}

export function EmailCode({ email }: { email: string }) {
  return (
    <>
      <p className="small">
        Check <strong>{email}</strong> for a code. It expires in 15 minutes. If
        it doesn’t arrive, check your spam folder or request another code.
      </p>
      <label>
        Verification code
        <input
          name="verificationCode"
          autoComplete="one-time-code"
          autoCapitalize="characters"
          spellCheck={false}
          maxLength={32}
          required
        />
      </label>
    </>
  );
}

export function RecoveryEmail({ required }: { required: boolean }) {
  const current = useLoad(() => client.request(G.RecoveryEmailDocument), []);
  const [editing, setEditing] = useState(false);
  const [email, setEmail] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [saved, setSaved] = useState(false);
  async function save(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    setBusy(true);
    setError("");
    try {
      await client.request(G.ChangeRecoveryEmailDocument, {
        email,
        currentPassword: String(f.get("current")),
        verificationCode: String(f.get("verificationCode")),
      });
      setSaved(true);
      setEditing(false);
      setEmail("");
      current.refresh();
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  return (
    <section className="panel">
      <h2>Recovery email</h2>
      {required && (
        <p>
          This site requires a verified email to reset your password. Recovery
          keys are disabled.
        </p>
      )}
      {current.loading ? (
        <Loader />
      ) : current.error ? (
        <LoadError error={current.error} retry={current.refresh} />
      ) : !editing ? (
        <>
          <p role="status">
            {saved && "Email verified. "}
            {current.data?.recoveryEmail ||
              "Add a verified email to reset a forgotten password."}
          </p>
          <button
            onClick={() => {
              setEditing(true);
              setSaved(false);
            }}
          >
            {current.data?.recoveryEmail ? "Change email" : "Add email"}
          </button>
        </>
      ) : (
        <>
          {email ? (
            <form onSubmit={save}>
              <EmailCode email={email} />
              <label>
                Current password to verify email
                <input
                  type="password"
                  name="current"
                  autoComplete="current-password"
                  required
                />
              </label>
              {error && <Alert>{error}</Alert>}
              <div className="action-row">
                <button className="primary" disabled={busy}>
                  Verify and save email
                </button>
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => {
                    setEmail("");
                    setError("");
                  }}
                >
                  Request another code
                </button>
              </div>
            </form>
          ) : (
            <EmailRequest onSent={setEmail} />
          )}
          <button
            disabled={busy}
            onClick={() => {
              setEditing(false);
              setError("");
              setEmail("");
            }}
          >
            Cancel
          </button>
        </>
      )}
    </section>
  );
}
