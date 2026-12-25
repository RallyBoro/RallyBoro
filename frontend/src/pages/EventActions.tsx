import { useState } from "react";
import { Link } from "react-router-dom";
import { client, message } from "../api";
import * as G from "../generated";
import { Alert, dateLabel, today } from "../ui";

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
  if (index < 0 || dates.length < 2) return null;
  function link(i: number, label: string) {
    const date = dates[i];
    if (!date) return null;
    return (
      <Link
        to={guest ? "/guest?date=" + date.id : "/events/" + date.id}
        state={{ from }}
      >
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

export function OpenSignups({
  event,
  onChanged,
}: {
  event: G.EventFieldsFragment;
  onChanged: () => void;
}) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  if (
    !event.canManage ||
    event.signupOpen ||
    event.eventDate < today(event.timezone) ||
    (event.jobs.some((job) => job.shifts.length > 0) &&
      !event.jobs.some((job) =>
        job.shifts.some((shift) => Date.parse(shift.endsAt) > Date.now()),
      ))
  )
    return null;
  const hidden = event.visibility === "HIDDEN";
  async function open() {
    if (
      hidden &&
      !confirm(
        "Make this event private and open signups? Members and invited volunteers will be able to see it and sign up.",
      )
    )
      return;
    setBusy(true);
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
      await client.request(G.SaveEventDocument, {
        input: {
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
          visibility: hidden ? "PRIVATE" : event.visibility,
          signupOpen: true,
        },
      });
      onChanged();
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  return (
    <>
      <button
        type="button"
        className="primary open-signups"
        disabled={busy}
        onClick={open}
      >
        {busy ? "Opening…" : "Open signups"}
      </button>
      {error && <Alert>{error}</Alert>}
    </>
  );
}
