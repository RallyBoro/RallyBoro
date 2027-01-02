import { useContext, useState } from "react";
import { Link } from "react-router-dom";
import { client, errorCode, message } from "../api";
import * as G from "../generated";
import { PERSONAL, Alert, dateLabel, Session, useSession } from "../ui";

export function SeriesLinks({
  dates,
  id,
  from,
  guest = false,
}: {
  dates: G.EventQuery["seriesDates"];
  id: string;
  from?: string;
  guest?: boolean;
}) {
  const index = dates?.findIndex((d) => d.id === id) ?? -1;
  if (index < 0 || dates.length < 2) {
    return null;
  }
  function link(i: number, label: string) {
    const date = dates[i];
    if (!date) {
      return null;
    }
    return (
      <Link to={guest ? "/guest?date=" + date.id : "/events/" + date.id} state={{ from }}>
        {label} · {dateLabel(date.eventDate)}
      </Link>
    );
  }
  return (
    <nav className="series-links" aria-label="Series dates">
      {link(index - 1, "← Previous day")}
      <span>
        Day {index + 1} of {dates.length}
      </span>
      {link(index + 1, "Next day →")}
    </nav>
  );
}

export async function saveWithFunding(input: G.EventInput) {
  try {
    return await client.request(G.SaveEventDocument, { input });
  } catch (error) {
    if (errorCode(error) !== "CREDIT_CONFIRMATION_REQUIRED") {
      throw error;
    }
    if (!confirm(message(error))) {
      return;
    }
    return client.request(G.SaveEventDocument, { input, confirmCredit: true });
  }
}

export function FundingHelp({ organizationId }: { organizationId: string }) {
  const { viewer } = useSession();
  return viewer.personalWorkspaceId === organizationId ||
    viewer.memberships.some((m) => m.organizationId === organizationId && m.canOrganize) ? (
    <a href={"/organizations/billing?organization=" + organizationId} target="_blank" rel="noopener noreferrer">
      Buy credits or a pass in a new tab
    </a>
  ) : (
    <>Ask an organizer to add coverage.</>
  );
}

export function EvaluationNotice({ organizationId, compact }: { organizationId: string; compact?: boolean }) {
  const session = useContext(Session);
  if (session?.billingMode !== "EVALUATION") {
    return null;
  }
  if (compact) {
    return <small>Free during evaluation. Future publications will require credits or a pass.</small>;
  }
  const organizer =
    (organizationId === PERSONAL && session.viewer.personalHostingEnabled) ||
    session.viewer.personalWorkspaceId === organizationId ||
    session.viewer.memberships.some((m) => m.organizationId === organizationId && m.canOrganize);
  const single = session.viewer.evaluationPricing.find(
    (offer) => offer.product === "EVENT_CREDITS" && offer.quantity === 1,
  );
  const cost =
    organizer && single
      ? new Intl.NumberFormat("en-US", { style: "currency", currency: single.currency }).format(
          single.amountCents / 100,
        )
      : null;
  return (
    <aside className="info evaluation-notice">
      <strong>Free during evaluation</strong>
      <p>
        Publish now at no charge. After evaluation, publishing or changing an event’s dates or times will require an
        event credit{cost ? " (" + cost + " for one event)" : ""} or a prepaid pass. Events you publish now can stay
        published for free.
      </p>
      {organizer && (
        <a target="_blank" rel="noopener noreferrer" href={"/organizations/pricing?organization=" + organizationId}>
          View planned pricing in a new tab
        </a>
      )}
    </aside>
  );
}

export function OpenSignups({
  event,
  onChanged,
  compact,
}: {
  event: G.EventFieldsFragment;
  onChanged: () => void;
  compact?: boolean;
}) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [uncovered, setUncovered] = useState(false);
  const viewer = useContext(Session)?.viewer;
  if (event.cancelled || !event.canManage || event.signupOpen || Date.parse(event.endsAt) <= Date.now()) {
    return null;
  }
  const hidden = event.visibility === "HIDDEN";
  async function open() {
    if (
      hidden &&
      !confirm(
        viewer?.personalHostingEnabled
          ? "Hosting as " +
              event.organizationName +
              ". Publish privately and open signup to " +
              (event.organizationId === viewer.personalWorkspaceId
                ? "invited attendees?"
                : "members and invited attendees?")
          : "Make this event private and open signups? Members and invited volunteers will be able to see it and sign up.",
      )
    ) {
      return;
    }
    setBusy(true);
    setUncovered(false);
    setError("");
    const {
      id,
      organizationId,
      title,
      description,
      location,
      eventDate,
      timezone,
      revision,
      latitude,
      longitude,
      discoverable,
    } = event;
    try {
      const result = await saveWithFunding({
        id,
        organizationId,
        title,
        description,
        location,
        eventDate,
        startsAt: event.startsAt,
        endsAt: event.endsAt,
        timezone,
        revision,
        latitude,
        longitude,
        discoverable,
        visibility: hidden ? "PRIVATE" : event.visibility,
        signupOpen: true,
        rsvpRules: undefined,
      });
      if (result) {
        onChanged();
      }
    } catch (e) {
      setUncovered(errorCode(e) === "COVERAGE_REQUIRED");
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  return (
    <>
      {hidden && <EvaluationNotice compact={compact} organizationId={event.organizationId} />}
      <button type="button" className="primary open-signups" disabled={busy} onClick={open}>
        {busy ? "Opening…" : "Open signups"}
      </button>
      {error && (
        <Alert>
          {error} {uncovered && <FundingHelp organizationId={event.organizationId} />}
        </Alert>
      )}
    </>
  );
}
