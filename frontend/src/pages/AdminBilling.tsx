import { useState, type FormEvent } from "react";
import { client, message } from "../api";
import * as G from "../generated";
import { Alert, useBookingRequests, useLoad } from "../ui";

type Review = G.ReviewSystemOrganizationMutation["reviewSystemOrganization"];

export function AdminBilling({
  organization,
  onGranted,
}: {
  organization: Review["organization"];
  onGranted: (activity: Review["activity"]) => void;
}) {
  const [offset, setOffset] = useState(0);
  const [product, setProduct] = useState<G.BillingProduct>("EVENT_CREDITS");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const retry = useBookingRequests();
  const load = useLoad(
    async () =>
      (
        await client.request(G.BillingAccountDocument, {
          organizationId: organization.id,
          offset,
        })
      ).billingAccount,
    [organization.id, offset],
    true,
  );
  const balance = load.data?.balance;
  const purchases = load.data?.purchases ?? [];
  const unit = product === "PASS" ? "pass days" : "event credits";

  async function grant(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const fields = new FormData(form);
    const quantity = Number(fields.get("quantity"));
    const reason = String(fields.get("reason")).trim();
    setError("");
    setNotice("");
    if (!reason) {
      setError("Enter a reason for the grant.");
      return;
    }
    if (
      !confirm(
        "Grant " +
          quantity +
          " " +
          unit +
          " to " +
          organization.name +
          " without payment?",
      )
    )
      return;
    const input = {
      organizationId: organization.id,
      product,
      quantity,
      reason,
    };
    setBusy(true);
    try {
      const { grantBilling } = await retry(JSON.stringify(input), (requestId) =>
        client.request(G.GrantBillingDocument, {
          input: { ...input, requestId },
        }),
      );
      onGranted(grantBilling.activity);
      form.reset();
      setProduct("EVENT_CREDITS");
      setNotice("Granted " + quantity + " " + unit + ".");
      load.refresh();
    } catch (err) {
      setError(message(err));
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="panel">
      <h2>Organization billing</h2>
      {load.loading && <p role="status">Loading billing history…</p>}
      {load.error && (
        <>
          <Alert>{load.error}</Alert>
          <button onClick={load.refresh}>Try again</button>
        </>
      )}
      {balance && (
        <>
          <p>
            <strong>Event credits · {balance.credits}</strong>
            <br />
            {balance.passExpiresAt
              ? "Pass expiration · " +
                new Date(balance.passExpiresAt).toLocaleString()
              : "No pass"}
          </p>
          <details className="admin-grant">
            <summary>Grant credits or pass days</summary>
            <form onSubmit={grant}>
              <fieldset disabled={busy || load.refreshing}>
                <p>
                  Complimentary grants are recorded in administrator history.
                  Pass days extend active coverage or start now.
                </p>
                <label>
                  Grant type
                  <select
                    value={product}
                    onChange={(e) =>
                      setProduct(e.target.value as G.BillingProduct)
                    }
                  >
                    <option value="EVENT_CREDITS">Event credits</option>
                    <option value="PASS">Pass days</option>
                  </select>
                </label>
                <label>
                  Number of {unit}
                  <input
                    type="number"
                    min={1}
                    max={2147483647}
                    name="quantity"
                    required
                  />
                </label>
                <label>
                  Reason for grant
                  <textarea maxLength={500} required name="reason" />
                </label>
                <button type="submit" className="primary">
                  {busy ? "Saving…" : "Grant " + unit}
                </button>
              </fieldset>
            </form>
          </details>
          {error && <Alert>{error}</Alert>}
          {notice && (
            <p className="success" role="status">
              {notice}
            </p>
          )}
          <h3>Purchase history</h3>
          {!purchases.length && <p>No purchases recorded.</p>}
          {purchases.slice(0, 20).map((p) => (
            <div className="shift-row" key={p.id}>
              <div>
                <strong>
                  {p.quantity}{" "}
                  {p.product === "PASS" ? "pass days" : "event credits"}
                </strong>
                <br />
                <small>
                  {new Date(p.completedAt ?? p.createdAt).toLocaleString()} ·{" "}
                  {p.status}
                </small>
              </div>
              <span>
                {(p.amountCents / 100).toLocaleString("en-US", {
                  style: "currency",
                  currency: p.currency,
                })}
              </span>
            </div>
          ))}
          <div className="action-row">
            {!!offset && (
              <button disabled={busy} onClick={() => setOffset(offset - 20)}>
                Newer purchases
              </button>
            )}
            {purchases.length > 20 && offset < 10000 && (
              <button disabled={busy} onClick={() => setOffset(offset + 20)}>
                Older purchases
              </button>
            )}
          </div>
        </>
      )}
    </section>
  );
}
