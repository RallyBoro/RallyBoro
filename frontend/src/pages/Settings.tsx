import { CalendarTools } from "./Calendar";
import { useState, type FormEvent } from "react";
import { client, message } from "../api";
import { CopyButton, Alert, useLoad, Loader, LoadError } from "../ui";
import * as G from "../generated";
export function Settings({
  memberships,
  policy,
}: {
  memberships: G.ViewerQuery["viewer"]["memberships"];
  policy: G.AppInfoQuery["appInfo"];
}) {
  const [lifetime, setLifetime] = useState(
    String(policy.apiKeyDefaultDays ?? "never"),
  );
  const [org, setOrg] = useState("");
  const endpoint = new URL("/graphql", window.location.origin).href;
  const [offset, setOffset] = useState(0);
  const load = useLoad(
    () => client.request(G.TokensDocument, { offset }),
    [offset],
  );
  const tokens = load.data?.agentTokens ?? [];
  const history = tokens.filter((t) => t.revoked || t.expired);
  const [error, setError] = useState("");
  const [token, setToken] = useState("");
  const [busy, setBusy] = useState(false);
  async function create(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    setBusy(true);
    setError("");
    setToken("");
    try {
      const input = {
        name: String(f.get("name")),
        days: lifetime === "never" ? null : Number(lifetime),
        writeEnabled: f.has("write"),
      };
      const grant = org
        ? (
            await client.request(G.CreateTokenDocument, {
              ...input,
              organizationId: org,
            })
          ).createAgentToken
        : (await client.request(G.CreatePersonalTokenDocument, input))
            .createPersonalToken;
      setToken(grant.token);
      load.refresh();
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  async function revoke(id: string) {
    if (!confirm("Revoke this API key? Apps using it will lose access."))
      return;
    setBusy(true);
    setError("");
    setToken("");
    try {
      await client.request(G.RevokeDocument, { id });
      load.refresh();
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  return (
    <div className="settings-page">
      <div className="page-heading">
        <div>
          <h1>API keys &amp; integrations</h1>
          <p className="muted">
            Give a trusted app or agent access without sharing your password.
          </p>
        </div>
      </div>
      <CalendarTools />
      {error && <Alert>{error}</Alert>}
      {token && (
        <section className="panel">
          <h2>Save your API key</h2>
          <p>
            Shown once. Store it privately. Never paste it into shared
            conversations or source files.
          </p>
          <textarea
            aria-label="New API key"
            readOnly
            value={token}
            onFocus={(e) => e.currentTarget.select()}
          />
          <CopyButton value={token} label="Copy API key" />
          <button onClick={() => setToken("")}>Dismiss key</button>
        </section>
      )}
      <section className="panel">
        <h2>GraphQL endpoint</h2>
        <p>
          <code>{endpoint}</code>
        </p>
        <div className="action-row">
          <CopyButton label="Copy endpoint" value={endpoint} />
          <a
            className="button"
            href="/api/docs"
            target="_blank"
            rel="noreferrer"
          >
            API guide
          </a>
          <a className="button" href="/llms.txt" download="rallyboro-agent.txt">
            Download agent setup
          </a>
        </div>
      </section>
      <form className="panel" onSubmit={create}>
        <h2>New API key</h2>
        <label>
          Key name
          <input name="name" maxLength={80} required />
        </label>
        <label>
          Access scope
          <select value={org} onChange={(e) => setOrg(e.target.value)}>
            <option value="">Personal</option>
            {memberships.map((m) => (
              <option key={m.organizationId} value={m.organizationId}>
                Organization · {m.organizationName}
              </option>
            ))}
          </select>
        </label>
        <p className="small muted">
          {org
            ? "Only this organization. Includes staffing management if you have permission."
            : "Your events and registrations across organizations. No rosters or management access."}
        </p>
        <label>
          Expires after
          <select
            name="days"
            value={lifetime}
            onChange={(e) => setLifetime(e.target.value)}
          >
            {policy.apiKeyLifetimes.map((days) => (
              <option key={days} value={days}>
                {days} {days === 1 ? "day" : "days"}
              </option>
            ))}
            {policy.apiKeyNeverAllowed && <option value="never">Never</option>}
          </select>
        </label>
        {lifetime === "never" && (
          <p className="small muted">
            This key stays valid until you revoke it or an account security
            change invalidates it.
          </p>
        )}
        <label key={org} className="check">
          <input type="checkbox" name="write" />{" "}
          {org
            ? "Allow changes within my staffing permissions"
            : "Allow signing up and cancelling my shifts"}
        </label>
        <button className="primary" disabled={busy}>
          Create API key
        </button>
      </form>
      {load.loading ? (
        <Loader />
      ) : load.error ? (
        <LoadError error={load.error} retry={load.refresh} />
      ) : (
        <>
          <h2>Your API keys</h2>
          <p>Active keys appear first, followed by expired or revoked keys.</p>
          {tokens.map((t) => (
            <div className="registration-card" key={t.id}>
              <div>
                <strong>
                  {t.name} · {t.organizationName ?? "Personal"}
                </strong>
                <p className="small muted">
                  {t.writeEnabled ? "Read & write" : "Read only"} ·{" "}
                  {t.expiresAt
                    ? "Expires " + new Date(t.expiresAt).toLocaleDateString()
                    : "Never expires"}{" "}
                  ·{" "}
                  {t.revoked ? "Revoked" : t.expired ? "Expired" : "Active"}
                </p>
                <p className="small muted">
                  {t.lastUsedAt
                    ? "Last used " + new Date(t.lastUsedAt).toLocaleString()
                    : "No recorded use"}
                </p>
              </div>
              <button
                disabled={busy || t.revoked || t.expired}
                onClick={() => revoke(t.id)}
              >
                Revoke
              </button>
            </div>
          ))}
          <div className="pagination">
            <button disabled={!offset} onClick={() => setOffset(offset - 25)}>
              Previous key history
            </button>
            <button
              disabled={history.length < 25 || offset >= 10000}
              onClick={() => setOffset(offset + 25)}
            >
              Next key history
            </button>
          </div>
        </>
      )}
    </div>
  );
}
