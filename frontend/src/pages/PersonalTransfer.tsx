import { useState } from "react";
import { useNavigate } from "react-router-dom";
import { client, message } from "../api";
import * as G from "../generated";
import { Alert, dateLabel, useSession } from "../ui";
import { PlanningDialog } from "./PlanningDialog";

const actions = {
  EVENT: "Move to organization",
  TEMPLATE: "Copy to organization",
  PASS: "Move remaining pass",
  CREDITS: "Move credits",
};
const funding = {
  INACTIVE: "No coverage required",
  FREE: "Free publication",
  CREDIT: "Credit already used",
  PASS: "Covered by destination pass",
  UNCOVERED: "Destination pass does not cover this date",
};
type Review = G.PersonalTransferPreviewQuery["personalTransferPreview"];
type Props = {
  kind: G.TransferKind;
  workspaceId: string;
  eventId?: string;
  templateId?: string;
  available?: number;
  changed?: () => void;
};

export function PersonalTransfer({ kind, workspaceId, eventId, templateId, available, changed }: Props) {
  const { viewer } = useSession();
  const navigate = useNavigate();
  const [open, setOpen] = useState(false);
  const [destinationId, setDestination] = useState("");
  const [credits, setCredits] = useState(1);
  const [review, setReview] = useState<Review>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const choices = viewer.memberships.filter((m) => m.canOrganize);
  if (workspaceId !== viewer.personalWorkspaceId || !choices.length) {
    return null;
  }
  const title = actions[kind];
  const input = { kind, destinationId, eventId, templateId, credits: kind === "CREDITS" ? credits : 0 };
  const blocked = review?.events.some((e) => e.coverage === "UNCOVERED");
  async function submit() {
    if (busy || blocked) {
      return;
    }
    setBusy(true);
    setError("");
    try {
      if (!review) {
        const result = await client.request(G.PersonalTransferPreviewDocument, { input });
        setReview(result.personalTransferPreview);
        return;
      }
      await client.request(G.ConfirmPersonalTransferDocument, {
        input,
        version: review.version,
        requestId: crypto.randomUUID(),
      });
      setOpen(false);
      if (eventId) {
        void navigate("/events/" + eventId, { replace: true, state: { organization: destinationId } });
      } else {
        setNotice(
          (kind === "TEMPLATE" ? "Template copied to " : kind === "PASS" ? "Pass moved to " : "Credits moved to ") +
            review.destination +
            ".",
        );
      }
      changed?.();
    } catch (cause) {
      setReview(undefined);
      setError(message(cause));
    } finally {
      setBusy(false);
    }
  }
  return (
    <>
      <button
        type="button"
        onClick={() => {
          setReview(undefined);
          setError("");
          setNotice("");
          setDestination("");
          setCredits(1);
          setOpen(true);
        }}
      >
        {title}
      </button>
      {notice && <p role="status">{notice}</p>}
      {open && (
        <PlanningDialog
          title={title}
          close={() => {
            if (!busy) {
              setOpen(false);
            }
          }}
        >
          {error && <Alert>{error}</Alert>}
          {!review ? (
            <>
              <label>
                Destination organization
                <select value={destinationId} disabled={busy} onChange={(e) => setDestination(e.target.value)}>
                  <option value="">Choose an organization</option>
                  {choices.map((m) => (
                    <option key={m.organizationId} value={m.organizationId}>
                      {m.organizationName} · {m.reference}
                    </option>
                  ))}
                </select>
              </label>
              {kind === "CREDITS" && (
                <label>
                  Credits to move ({available} available)
                  <input
                    type="number"
                    min="1"
                    max={available}
                    step="1"
                    value={credits || ""}
                    disabled={busy}
                    onChange={(e) => setCredits(Number(e.target.value))}
                  />
                </label>
              )}
              {kind === "PASS" && (
                <p>
                  All remaining pass time moves with every active personal event without a redeemed credit, including
                  each event’s entire series.
                </p>
              )}
              {kind === "EVENT" && (
                <p>All dates in this series move together, including drafts and past or cancelled dates.</p>
              )}
              <button
                type="button"
                disabled={
                  busy ||
                  !destinationId ||
                  (kind === "CREDITS" && (!Number.isInteger(credits) || credits < 1 || credits > (available ?? 0)))
                }
                onClick={submit}
              >
                Review transfer
              </button>
            </>
          ) : (
            <>
              <p role="status">
                From Personal to <strong>{review.destination}</strong>
              </p>
              {kind === "CREDITS" && (
                <p>
                  Move {credits} credits. Personal will have {review.personalCredits - credits}. The organization will
                  have {review.destinationCredits + credits}.
                </p>
              )}
              {kind === "PASS" && review.resultingExpiry && (
                <p>
                  Your personal pass ends immediately. Estimated organization expiry ·{" "}
                  {new Date(review.resultingExpiry).toLocaleString()}. Remaining time is calculated when you confirm.
                </p>
              )}
              {kind === "TEMPLATE" && (
                <p>Copy “{review.templateName}” as an independent template. Your original stays in Personal.</p>
              )}
              {review.events.length > 0 && (
                <>
                  <p>
                    The organization will manage all {review.events.length} listed dates. Personal co-host permissions
                    end. Invitations and commitments stay in place. No notification will be sent.
                  </p>
                  <ul>
                    {review.events.map((e) => (
                      <li key={e.id}>
                        <strong>{e.title}</strong> · {dateLabel(e.date)} · {funding[e.coverage]}
                      </li>
                    ))}
                  </ul>
                </>
              )}
              {blocked ? (
                <Alert>
                  Nothing can move until the organization’s pass covers every marked date. No credits will be spent.
                </Alert>
              ) : (
                kind !== "TEMPLATE" && <p>This transfer cannot be undone.</p>
              )}
              <div className="action-row">
                <button type="button" disabled={busy} onClick={() => setReview(undefined)}>
                  Back
                </button>
                {!blocked && (
                  <button type="button" className="primary" disabled={busy} onClick={submit}>
                    {kind === "TEMPLATE" ? "Confirm copy" : "Confirm transfer"}
                  </button>
                )}
              </div>
            </>
          )}
        </PlanningDialog>
      )}
    </>
  );
}
