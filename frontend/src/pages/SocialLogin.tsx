import { useEffect, useState, type FormEvent } from "react";
import { csrf, message } from "../api";
import { Alert } from "../ui";

export type Provider = { id: string; name: string };
export type LoginOptions = { local: boolean; providers: Provider[] };
type Methods = {
  password: boolean;
  linked: { id: string; provider: string; current: boolean }[];
};

async function read<T>(path: string): Promise<T> {
  const response = await fetch(path, { cache: "no-store" });
  if (!response.ok)
    throw new Error("Could not load sign-in details. Please sign in again.");
  return response.json();
}

async function submit(path: string, values: Record<string, string>) {
  const token = await csrf();
  const response = await fetch("/auth/social/" + path, {
    method: "POST",
    headers: { [token.headerName]: token.token },
    body: new URLSearchParams(values),
  });
  if (!response.ok)
    throw new Error(
      response.status === 401
        ? "For security, sign out and sign back in before changing sign-in methods."
        : "Could not complete this request. Please reload and try again.",
    );
  return response;
}

export function ProviderButtons({
  providers,
  link = false,
}: {
  providers: Provider[];
  link?: boolean;
}) {
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  async function start(provider: string) {
    setBusy(true);
    try {
      const result = await submit("start/" + provider, {
        path: window.location.pathname,
        link: String(link),
      });
      window.location.assign((await result.json()).url);
    } catch (e) {
      setError(message(e));
      setBusy(false);
    }
  }
  return (
    <div className="provider-buttons">
      {error && <Alert>{error}</Alert>}
      {providers.map((provider) => (
        <button
          key={provider.id}
          type="button"
          disabled={busy}
          onClick={() => start(provider.id)}
        >
          {link ? "Connect" : "Continue with"} {provider.name}
        </button>
      ))}
    </div>
  );
}

export function Enrollment() {
  const [pending, setPending] = useState<{ provider: string; nonce: string }>();
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    read<{ provider: string; nonce: string }>("/auth/social/pending")
      .then(setPending)
      .catch(() => setError("This sign-in has expired. Please start again."));
  }, []);
  async function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!pending) return;
    const name = String(new FormData(event.currentTarget).get("name")).trim();
    if (!name) return setError("Enter your display name.");
    setBusy(true);
    try {
      const result = await submit("enroll", { name, nonce: pending.nonce });
      window.location.replace((await result.json()).path);
    } catch (e) {
      setError(message(e));
      setBusy(false);
    }
  }
  return (
    <>
      {error && <Alert>{error}</Alert>}
      {pending && (
        <>
          <p>
            This {pending.provider} sign-in isn’t connected to RallyBoro yet.
          </p>
          <p>
            Already have an account? Sign in with your usual method, then
            connect {pending.provider} under Account to keep your bookings.
          </p>
          <form onSubmit={create}>
            <label>
              Display name
              <input name="name" autoComplete="name" required maxLength={80} />
            </label>
            <button className="primary" disabled={busy}>
              Create account with {pending.provider}
            </button>
          </form>
        </>
      )}
      <a className="button enrollment-back" href={window.location.pathname}>
        Back to sign in
      </a>
    </>
  );
}

export function SignInMethods({
  onPassword,
}: {
  onPassword: (available: boolean) => void;
}) {
  const [options, setOptions] = useState<LoginOptions>();
  const [methods, setMethods] = useState<Methods>();
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const status = new URLSearchParams(window.location.search).get("social");
  useEffect(() => {
    Promise.all([
      read<LoginOptions>("/auth/options"),
      read<Methods>("/auth/social/methods"),
    ])
      .then(([config, account]) => {
        setOptions(config);
        setMethods(account);
        onPassword(account.password);
      })
      .catch((e) => setError(message(e)));
  }, [onPassword]);
  async function disconnect(id: string) {
    if (
      !window.confirm(
        "Disconnect this sign-in method? Sessions using it will lose access.",
      )
    )
      return;
    setBusy(true);
    try {
      await submit("disconnect", { id });
      window.location.replace("/account");
    } catch (e) {
      setError(message(e));
      setBusy(false);
    }
  }
  if (error) return <Alert>{error}</Alert>;
  if (
    !methods ||
    !options ||
    (!options.providers.length && !methods.linked.length)
  )
    return null;
  return (
    <section className="panel">
      <h2>Sign-in methods</h2>
      {status === "failed" && (
        <Alert>
          Couldn’t connect that sign-in. It may already be connected to an
          account. Sign in again and retry.
        </Alert>
      )}
      {status === "linked" && <p role="status">Sign-in method connected.</p>}
      <p>
        Connect another sign-in to keep access to your bookings. To disconnect
        your current method, sign in with another one first.
      </p>
      {methods.password && <p>Username and password</p>}
      {methods.linked.map((method) => (
        <div className="sign-in-method" key={method.id}>
          <span>
            {method.provider} · {method.id.slice(0, 6)}
          </span>
          {method.current ? (
            <strong>Current</strong>
          ) : (
            <button
              type="button"
              disabled={busy}
              onClick={() => disconnect(method.id)}
            >
              Disconnect
            </button>
          )}
        </div>
      ))}
      <ProviderButtons providers={options.providers} link />
    </section>
  );
}
