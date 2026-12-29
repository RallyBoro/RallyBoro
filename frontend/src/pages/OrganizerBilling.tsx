import { useEffect, useRef, useState } from "react";
import { useSearchParams } from "react-router-dom";
import { client, message } from "../api";
import * as G from "../generated";
import { Alert, Loader, useLoad, useSession } from "../ui";

type Account = G.BillingAccountQuery["billingAccount"];
type Offer = Account["catalog"][number];
type Selection = Offer & { id?: string };
const price = new Intl.NumberFormat("en-US", { style: "currency", currency: "USD" });
const pageSize = 20;

function label(offer: Offer) {
  if (offer.product === "PASS") {
    return offer.quantity + "-day pass";
  }
  return offer.quantity + (offer.quantity === 1 ? " event credit" : " event credits");
}

function projection(offer: Offer, balance: Account["balance"]) {
  if (offer.product === "EVENT_CREDITS") {
    return "New credit balance · " + (balance.credits + offer.quantity);
  }
  const start = Math.max(Date.now(), balance.passExpiresAt ? Date.parse(balance.passExpiresAt) : 0);
  return "Estimated pass expiration · " + new Date(start + offer.quantity * 86400000).toLocaleString();
}

export function OrganizerBilling() {
  const { organization } = useSession();
  const { organizationId, organizationName } = organization;
  const [params] = useSearchParams();
  const returned = params.get("purchase");
  const review = useRef<HTMLHeadingElement>(null);
  const [offset, setOffset] = useState(0);
  const [selection, setSelection] = useState<Selection>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const load = useLoad(
    async () => (await client.request(G.BillingAccountDocument, { organizationId, offset })).billingAccount,
    [organizationId, offset],
    true,
  );
  const account = load.data;
  const recent = account?.purchases.find((sale) => sale.id === returned);
  useEffect(() => {
    if (selection) {
      review.current?.focus();
    }
  }, [selection]);
  useEffect(() => {
    if (!recent || recent.completedAt || selection || load.refreshing) {
      return;
    }
    const timer = setTimeout(load.refresh, 15000);
    return () => clearTimeout(timer);
  }, [recent, selection, load.refresh, load.refreshing]);

  async function pay(offer: Selection, provider: G.PaymentProvider) {
    if (busy) {
      return;
    }
    setBusy(true);
    setError("");
    try {
      const { startCheckout } = await client.request(G.StartCheckoutDocument, {
        input: {
          organizationId,
          product: offer.product,
          quantity: offer.quantity,
          amountCents: offer.amountCents,
          purchaseId: offer.id,
          provider,
          requestId: crypto.randomUUID(),
        },
      });
      window.location.assign(startCheckout.redirect);
    } catch (cause) {
      setBusy(false);
      setSelection(undefined);
      setOffset(0);
      setError(message(cause) + " Check purchase history before trying again.");
      load.refresh();
    }
  }

  if (!account) {
    return load.error ? (
      <Alert>
        {load.error} <button onClick={load.refresh}>Try again</button>
      </Alert>
    ) : (
      <Loader />
    );
  }
  const { balance, catalog, providers, purchases } = account;
  const expiration = balance.passExpiresAt && new Date(balance.passExpiresAt);
  return (
    <div className="organizer-billing">
      <h1>Billing</h1>
      <section className="panel">
        <h2>{organizationName}</h2>
        <div className="action-row">
          <strong>Event credits · {balance.credits}</strong>
          <span>
            {expiration && expiration.getTime() > Date.now()
              ? "Pass expires " + expiration.toLocaleString()
              : "No active pass"}
          </span>
        </div>
        {recent && (
          <p role="status">
            {label(recent)} ·{" "}
            {recent.completedAt
              ? "Payment confirmed."
              : "Payment not confirmed yet. If you paid, wait for confirmation before trying again."}
          </p>
        )}
      </section>
      {error && <Alert>{error}</Alert>}
      {selection ? (
        <section className="panel checkout-review">
          <h2 tabIndex={-1} ref={review}>
            Review purchase
          </h2>
          <p>
            {label(selection)} for <strong>{organizationName}</strong>
          </p>
          <p>{projection(selection, balance)}</p>
          <p>
            <strong>Total · {price.format(selection.amountCents / 100)} USD</strong> including any applicable tax
          </p>
          <p>One-time purchase. No automatic renewal. Purchases and credit redemptions are final.</p>
          {selection.id && (
            <p>Only continue if you haven’t paid for this purchase. A previous checkout may still complete.</p>
          )}
          <div className="action-row">
            {providers.map((provider) => (
              <button className="primary" disabled={busy} key={provider} onClick={() => void pay(selection, provider)}>
                {provider === "STRIPE" ? "Pay with card" : "Pay with PayPal"}
              </button>
            ))}
            <button disabled={busy} onClick={() => setSelection(undefined)}>
              Back
            </button>
          </div>
          {busy && <p role="status">Opening secure checkout…</p>}
        </section>
      ) : (
        <>
          <div className="billing-options">
            {(["EVENT_CREDITS", "PASS"] as const).map((product) => (
              <section key={product} className="panel">
                <h2>{product === "PASS" ? "Prepaid passes" : "Event credits"}</h2>
                <p>
                  {product === "PASS"
                    ? "Cover events within the pass period. Days extend an active pass or start at payment. No automatic renewal."
                    : "One credit publishes one event of up to 24 hours. Each date in a series uses a separate credit."}
                </p>
                {catalog
                  .filter((offer) => offer.product === product)
                  .map((offer) => (
                    <button
                      key={offer.quantity}
                      onClick={() => {
                        setSelection(offer);
                        setError("");
                      }}
                    >
                      <span>{label(offer)}</span>
                      <strong>{price.format(offer.amountCents / 100)}</strong>
                    </button>
                  ))}
              </section>
            ))}
          </div>
          <section className="panel">
            <div className="section-heading">
              <h2>Purchase history</h2>
              <button onClick={load.refresh} disabled={load.refreshing}>
                Refresh
              </button>
            </div>
            {!purchases.length && <p>No purchases yet.</p>}
            {purchases.slice(0, pageSize).map((sale) => (
              <div className="purchase-row" key={sale.id}>
                <div>
                  <strong>
                    {label(sale)} · {price.format(sale.amountCents / 100)}
                  </strong>
                  <p>
                    {new Date(sale.createdAt).toLocaleString()} · {sale.completedAt ? "Paid" : "Pending"}
                  </p>
                </div>
                {sale.canResume && (
                  <button
                    onClick={() => {
                      setSelection(sale);
                      setError("");
                    }}
                  >
                    Review pending purchase
                  </button>
                )}
              </div>
            ))}
            {(offset > 0 || purchases.length > pageSize) && (
              <div className="pagination">
                <button disabled={!offset} onClick={() => setOffset(offset - pageSize)}>
                  Newer
                </button>
                <button disabled={purchases.length <= pageSize} onClick={() => setOffset(offset + pageSize)}>
                  Older
                </button>
              </div>
            )}
          </section>
        </>
      )}
    </div>
  );
}
