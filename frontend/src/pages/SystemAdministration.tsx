import { useState } from "react";
import { client, message } from "../api";
import { AdminBilling } from "./AdminBilling";
import * as G from "../generated";
import { Alert, CopyButton } from "../ui";

type Review = G.ReviewSystemOrganizationMutation["reviewSystemOrganization"];
const pageSize = 20;

export default function SystemAdministration({
  viewerId,
  billingEnabled,
}: {
  billingEnabled: boolean;
  viewerId: string;
}) {
  const [term, setTerm] = useState("");
  const [results, setResults] = useState<{
    query: string;
    offset: number;
    rows: G.SystemOrganizationsQuery["systemOrganizations"];
  }>();
  const [review, setReview] = useState<Review>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function search(query: string, offset: number) {
    setBusy(true);
    setError("");
    setReview(undefined);
    try {
      const { systemOrganizations: rows } = await client.request(
        G.SystemOrganizationsDocument,
        { query, offset },
      );
      setResults({ query, offset, rows });
    } catch (e) {
      setResults(undefined);
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }

  async function open(organizationId: string) {
    setBusy(true);
    setError("");
    try {
      const result = await client.request(G.ReviewSystemOrganizationDocument, {
        organizationId,
      });
      setReview(result.reviewSystemOrganization);
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="settings-page">
      <div className="page-heading">
        <h1>System administration</h1>
      </div>
      {review ? (
        <>
          <section className="panel">
            <h2>{review.organization.name}</h2>
            <p>Organization ID · {review.organization.id}</p>
            <div className="action-row">
              <button onClick={() => setReview(undefined)}>
                Back to results
              </button>
              <CopyButton
                value={review.organization.id}
                label="Copy organization ID"
              />
            </div>
          </section>
          {billingEnabled && (
            <AdminBilling
              key={review.organization.id}
              organization={review.organization}
              onGranted={(activity) =>
                setReview((current) =>
                  current === review ? { ...review, activity } : current,
                )
              }
            />
          )}
          <section className="panel">
            <h2>Recent administrator activity</h2>
            <p className="muted">
              Up to 25 recent actions for this organization. Times are local to
              this device.
            </p>
            {review.activity.map((item) => (
              <div className="shift-row" key={item.id}>
                <div>
                  <strong>
                    {item.action === "ORGANIZATION_REVIEWED"
                      ? "Organization reviewed"
                      : item.action === "CREDITS_GRANTED"
                        ? "Event credits granted · " + item.quantity
                        : item.action === "PASS_EXTENDED"
                          ? "Pass days granted · " + item.quantity
                          : item.action}
                  </strong>
                  {item.reason && <p>{item.reason}</p>}
                  <br />
                  <small>
                    {item.actorId === viewerId ? "You" : "Administrator"} ·{" "}
                    {item.actorId}
                  </small>
                </div>
                <time dateTime={item.createdAt}>
                  {new Date(item.createdAt).toLocaleString()}
                </time>
              </div>
            ))}
          </section>
        </>
      ) : (
        <>
          <form
            className="panel"
            onSubmit={(e) => {
              e.preventDefault();
              void search(term.trim(), 0);
            }}
          >
            <label>
              Organization name or ID
              <input
                type="search"
                maxLength={120}
                required
                value={term}
                disabled={busy}
                onChange={(e) => setTerm(e.target.value)}
              />
            </label>
            <button className="primary" disabled={busy || !term.trim()}>
              Search organizations
            </button>
          </form>
          {busy && <p role="status">Loading…</p>}
          {error && <Alert>{error}</Alert>}
          {results && (
            <section className="panel">
              <h2>Results for “{results.query}”</h2>
              {!results.rows.length ? (
                <p role="status">No matching organizations.</p>
              ) : (
                <>
                  <p className="muted">
                    Reviewing an organization records your account ID and the
                    time in its administrator history.
                  </p>
                  {results.rows.slice(0, pageSize).map((org) => (
                    <div key={org.id} className="shift-row">
                      <div>
                        <strong>{org.name}</strong>
                        <br />
                        <small>{org.id}</small>
                      </div>
                      <button
                        disabled={busy}
                        aria-label={"Review " + org.name + " · " + org.id}
                        onClick={() => open(org.id)}
                      >
                        Review
                      </button>
                    </div>
                  ))}
                </>
              )}
              <div className="action-row">
                {results.offset > 0 && (
                  <button
                    disabled={busy}
                    onClick={() =>
                      search(results.query, results.offset - pageSize)
                    }
                  >
                    Previous
                  </button>
                )}
                {results.rows.length > pageSize &&
                  (results.offset < 10000 ? (
                    <button
                      disabled={busy}
                      onClick={() =>
                        search(results.query, results.offset + pageSize)
                      }
                    >
                      Next
                    </button>
                  ) : (
                    <p>Refine your search to see more matches.</p>
                  ))}
              </div>
            </section>
          )}
        </>
      )}
    </div>
  );
}
