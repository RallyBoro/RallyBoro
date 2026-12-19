import { useState, useEffect, type FormEvent } from "react";
import { Link, useLocation } from "react-router-dom";
import { client, csrf, message } from "../api";
import { Brand, CopyButton, Alert, passwordError } from "../ui";
import * as G from "../generated";
export function Login({
  minimum,
  onLogin,
  sessionError,
}: {
  minimum?: number;
  onLogin: () => void;
  sessionError?: string;
}) {
  const { pathname } = useLocation();
  const invitation = /^\/(event-)?invite\//.test(pathname);
  const [options, setOptions] = useState<{ local: boolean; oidc: boolean }>();
  const [mode, setMode] = useState<"login" | "register" | "recover">("login");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [key, setKey] = useState("");
  const [saved, setSaved] = useState(false);
  const [username, setUsername] = useState("");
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
    if (mode !== "login" && minimum) {
      const problem = passwordError(String(data.get("password")), minimum);
      if (problem) return setError(problem);
    }
    setUsername(name);
    setBusy(true);
    setError("");
    try {
      if (mode === "register") {
        const result = await client.request(G.RegisterAccountDocument, {
          username: name,
          displayName: String(data.get("displayName")),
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
            {key
              ? "Save your recovery key"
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
          {key ? (
            <>
              <p>
                This key is shown once. Store it privately so you can reset your
                password without email.{" "}
                {mode === "recover" && "Your previous key no longer works."}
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
              {mode === "login" && options?.oidc && (
                <a
                  className="button primary"
                  href="/oauth2/authorization/google"
                >
                  Continue with Google
                </a>
              )}
              {options?.local && (
                <>
                  <form key={mode} onSubmit={submit}>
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
                    <label>
                      {mode === "recover" ? "New password" : "Password"}
                      <input
                        name="password"
                        type="password"
                        autoComplete={
                          mode === "login" ? "current-password" : "new-password"
                        }
                        required
                      />
                    </label>
                    {mode !== "login" && minimum && (
                      <p className="small muted">
                        Use at least {minimum} characters.
                      </p>
                    )}
                    <button className="primary" disabled={busy}>
                      {busy
                        ? "Please wait…"
                        : mode === "register"
                          ? "Create account"
                          : mode === "recover"
                            ? "Reset password"
                            : "Sign in"}
                    </button>
                  </form>
                  <div className="login-actions">
                    {mode !== "login" && (
                      <button onClick={() => choose("login")}>
                        Back to sign in
                      </button>
                    )}
                    {mode === "login" && (
                      <>
                        <button onClick={() => choose("register")}>
                          Create account
                        </button>
                        <button onClick={() => choose("recover")}>
                          Recover account
                        </button>
                      </>
                    )}
                  </div>
                  {mode === "login" && (
                    <div className="guest-entry">
                      Have a private return link?{" "}
                      <Link to="/guest">Open guest access</Link>
                    </div>
                  )}
                </>
              )}
              {options && !options.local && !options.oidc && (
                <Alert>
                  Sign-in has not been configured by the deployment operator.
                </Alert>
              )}
            </>
          )}
        </section>
      </div>
    </main>
  );
}
