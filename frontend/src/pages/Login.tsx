import { useState, useEffect, type FormEvent } from "react";
import { Link, useLocation } from "react-router-dom";
import { client, csrf, message } from "../api";
import { Brand, CopyButton, Alert, passwordError } from "../ui";
import * as G from "../generated";
import { EmailRequest, EmailCode } from "./RecoveryEmail";
import { Enrollment, ProviderButtons, type LoginOptions } from "./SocialLogin";

const aboutUrl = import.meta.env.VITE_ABOUT_URL;
const privacyUrl = import.meta.env.VITE_PRIVACY_URL;

export function Login({
  guestEmail,
  externalMessagingRequired,
  emailEnabled,
  resetToken,
  clearReset,
  minimum,
  onLogin,
  sessionError,
}: {
  guestEmail: boolean;
  externalMessagingRequired: boolean;
  emailEnabled: boolean;
  resetToken: string | null;
  clearReset: () => void;
  minimum?: number;
  onLogin: () => void;
  sessionError?: string;
}) {
  const { pathname } = useLocation();
  const social = new URLSearchParams(window.location.search).get("social");
  const enrolling = social === "enroll" && !resetToken;
  const invitation = /^\/(event-)?invite\//.test(pathname);
  const [options, setOptions] = useState<LoginOptions>();
  const [mode, setMode] = useState<
    "login" | "register" | "recover" | "forgot" | "reset"
  >(resetToken ? "reset" : "login");
  const [email, setEmail] = useState("");
  const [skipEmail, setSkipEmail] = useState(false);
  const [requested, setRequested] = useState(false);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [key, setKey] = useState("");
  const [saved, setSaved] = useState(false);
  const [username, setUsername] = useState("");
  useEffect(() => {
    if (resetToken) {
      setMode("reset");
      setError("");
      setRequested(false);
    }
  }, [resetToken]);
  useEffect(() => {
    fetch("/auth/options")
      .then((r) => r.json())
      .then(setOptions)
      .catch(() => setError("Could not load sign-in options."));
  }, []);
  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const data = new FormData(e.currentTarget);
    const name = String(data.get("username"));
    if (mode !== "login" && mode !== "forgot" && minimum) {
      const problem = passwordError(String(data.get("password")), minimum);
      if (problem) return setError(problem);
    }
    if (mode !== "reset") setUsername(name);
    setBusy(true);
    setError("");
    try {
      if (mode === "forgot") {
        await client.request(G.RequestPasswordResetDocument, {
          username: name,
        });
        setRequested(true);
      } else if (mode === "reset" && resetToken) {
        const result = await client.request(G.ResetPasswordDocument, {
          token: resetToken,
          newPassword: String(data.get("password")),
        });
        setKey(result.resetPassword);
        setSaved(false);
        clearReset();
      } else if (mode === "register") {
        const result = await client.request(G.RegisterAccountDocument, {
          username: name,
          displayName: String(data.get("displayName")),
          email: email || null,
          verificationCode: email ? String(data.get("verificationCode")) : null,
          password: String(data.get("password")),
        });
        setKey(result.registerAccount.recoveryKey);
        setSaved(false);
      } else if (mode === "recover") {
        const result = await client.request(G.RecoverAccountDocument, {
          username: name,
          recoveryKey: String(data.get("recoveryKey")),
          newPassword: String(data.get("password")),
        });
        setKey(result.recoverAccount);
        setSaved(false);
      } else {
        const token = await csrf();
        const response = await fetch("/auth/login", {
          method: "POST",
          headers: { [token.headerName]: token.token },
          body: new URLSearchParams({
            username: name,
            password: String(data.get("password")),
          }),
        });
        if (!response.ok)
          throw new Error("Sign-in failed. Check your username and password.");
        onLogin();
      }
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  function choose(next: typeof mode) {
    clearReset();
    setSkipEmail(false);
    setEmail("");
    setRequested(false);
    setMode(next);
    setError("");
  }
  return (
    <main className="login">
      <div className="login-frame">
        <div className="login-art">
          <div className="login-caption">
            <Brand />
            <p>Show up for your community.</p>
          </div>
        </div>
        <section className="login-panel">
          <h1>
            {enrolling
              ? "Create account"
              : key
                ? externalMessagingRequired
                  ? mode === "reset"
                    ? "Password reset"
                    : "Account created"
                  : "Save your recovery key"
                : mode === "forgot"
                  ? "Forgot password?"
                  : mode === "reset"
                    ? "Choose a new password"
                    : mode === "register"
                      ? "Create account"
                      : mode === "recover"
                        ? "Recover account"
                        : "Sign in"}
          </h1>
          {(error ||
            (mode === "login" &&
              sessionError &&
              !sessionError.includes("Please sign in"))) && (
            <Alert>{error || sessionError}</Alert>
          )}
          {!key && invitation && (
            <p className="muted">
              {mode === "register" ? "Create an account" : "Sign in"} to
              continue to your invitation.
            </p>
          )}
          {enrolling ? (
            <Enrollment />
          ) : key && externalMessagingRequired ? (
            <>
              <p>
                Sign in with your password. Use your verified email if you need
                to reset it.
              </p>
              <details>
                <summary>Save a backup key for future use</summary>
                <p>
                  This key only works if the site switches to recovery keys.
                  Store it privately.
                </p>
                <textarea aria-label="Backup key" readOnly value={key} />
                <CopyButton label="Copy backup key" value={key} />
              </details>
              <button
                className="primary"
                onClick={() => {
                  setKey("");
                  choose("login");
                }}
              >
                Continue to sign in
              </button>
            </>
          ) : key ? (
            <>
              <p>
                This key is shown once. Store it privately so you can reset your
                password without email.{" "}
                {(mode === "recover" || mode === "reset") &&
                  "Your password was reset. Your previous key no longer works."}
              </p>
              <textarea
                aria-label="Recovery key"
                readOnly
                value={key}
                onFocus={(e) => e.currentTarget.select()}
              />
              <CopyButton label="Copy recovery key" value={key} />
              <label className="check">
                <input
                  type="checkbox"
                  checked={saved}
                  onChange={(e) => setSaved(e.target.checked)}
                />
                I saved my recovery key
              </label>
              <button
                className="primary"
                disabled={!saved}
                onClick={() => {
                  setKey("");
                  choose("login");
                }}
              >
                Continue to sign in
              </button>
            </>
          ) : (
            <>
              {mode === "login" && social === "failed" && (
                <Alert>
                  Sign-in was canceled or could not be completed. Please try
                  again.
                </Alert>
              )}
              {mode === "login" && !!options?.providers.length && (
                <>
                  <ProviderButtons providers={options.providers} />
                  {options.local && (
                    <p className="small muted">Or sign in with your username</p>
                  )}
                </>
              )}
              {options?.local && (
                <>
                  {mode === "register" &&
                  emailEnabled &&
                  !email &&
                  !skipEmail ? (
                    <>
                      {!externalMessagingRequired && (
                        <p>
                          Email is optional. You can also save a recovery key
                          and add an email later.
                        </p>
                      )}
                      <EmailRequest onSent={setEmail} />
                      {!externalMessagingRequired && (
                        <button onClick={() => setSkipEmail(true)}>
                          Continue without email
                        </button>
                      )}
                    </>
                  ) : mode === "forgot" && requested ? (
                    <p role="status">
                      If that username has a verified email, a reset link is on
                      its way. It expires in 15 minutes. Check your spam folder
                      too.
                    </p>
                  ) : mode === "reset" && !emailEnabled ? (
                    <Alert>
                      Email recovery is unavailable. Use your saved recovery
                      key.
                    </Alert>
                  ) : (
                    <form key={mode} onSubmit={submit}>
                      {mode === "register" && email && (
                        <EmailCode email={email} />
                      )}
                      {mode === "forgot" && (
                        <p>
                          Enter your username to request a reset link at your
                          verified email address.
                        </p>
                      )}
                      {mode === "register" && (
                        <label>
                          Display name
                          <input
                            name="displayName"
                            autoComplete="name"
                            required
                            maxLength={80}
                          />
                        </label>
                      )}
                      {mode !== "reset" && (
                        <label>
                          Username
                          <input
                            name="username"
                            autoComplete="username"
                            required
                            minLength={mode === "login" ? 1 : 3}
                            maxLength={40}
                            pattern="[-a-zA-Z0-9_]+"
                            title="Use letters, numbers, underscores or hyphens."
                            defaultValue={username}
                          />
                        </label>
                      )}
                      {mode === "recover" && (
                        <label>
                          Recovery key
                          <input
                            name="recoveryKey"
                            autoComplete="off"
                            required
                            maxLength={100}
                          />
                        </label>
                      )}
                      {mode !== "forgot" && (
                        <label>
                          {mode === "recover" || mode === "reset"
                            ? "New password"
                            : "Password"}
                          <input
                            name="password"
                            type="password"
                            autoComplete={
                              mode === "login"
                                ? "current-password"
                                : "new-password"
                            }
                            required
                          />
                        </label>
                      )}
                      {mode !== "login" && mode !== "forgot" && minimum && (
                        <p className="small muted">
                          Use at least {minimum} characters.
                        </p>
                      )}
                      <button className="primary" disabled={busy}>
                        {busy
                          ? "Please wait…"
                          : mode === "register"
                            ? "Create account"
                            : mode === "forgot"
                              ? "Send reset link"
                              : mode === "recover" || mode === "reset"
                                ? "Reset password"
                                : "Sign in"}
                      </button>
                    </form>
                  )}
                  <div className="login-actions">
                    {mode === "register" && skipEmail && (
                      <button
                        disabled={busy}
                        onClick={() => choose("register")}
                      >
                        Add recovery email
                      </button>
                    )}
                    {mode === "register" && emailEnabled && email && (
                      <button
                        disabled={busy}
                        onClick={() => choose("register")}
                      >
                        Change email or resend code
                      </button>
                    )}
                    {!externalMessagingRequired &&
                      (mode === "forgot" || mode === "reset") && (
                        <button
                          disabled={busy}
                          onClick={() => choose("recover")}
                        >
                          Use recovery key
                        </button>
                      )}
                    {emailEnabled && (mode === "reset" || requested) && (
                      <button disabled={busy} onClick={() => choose("forgot")}>
                        Request another link
                      </button>
                    )}
                    {mode !== "login" && (
                      <button disabled={busy} onClick={() => choose("login")}>
                        Back to sign in
                      </button>
                    )}
                    {mode === "login" && (
                      <>
                        <button
                          disabled={busy}
                          onClick={() => choose("register")}
                        >
                          Create account
                        </button>
                        <button
                          disabled={busy}
                          onClick={() =>
                            choose(emailEnabled ? "forgot" : "recover")
                          }
                        >
                          {emailEnabled
                            ? "Forgot password?"
                            : "Recover account"}
                        </button>
                      </>
                    )}
                  </div>
                  {mode === "login" && (
                    <div className="guest-entry">
                      {guestEmail
                        ? "Returning as a guest?"
                        : "Have a private return link?"}{" "}
                      <Link to="/guest">Open guest access</Link>
                    </div>
                  )}
                </>
              )}
              {options && !options.local && !options.providers.length && (
                <Alert>
                  Sign-in has not been configured by the deployment operator.
                </Alert>
              )}
            </>
          )}
          {(aboutUrl || privacyUrl) && (
            <small className="muted">
              {aboutUrl && <a href={aboutUrl}>About</a>}
              {aboutUrl && privacyUrl && " · "}
              {privacyUrl && <a href={privacyUrl}>Privacy</a>}
            </small>
          )}
        </section>
      </div>
    </main>
  );
}
