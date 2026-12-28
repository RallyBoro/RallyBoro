import { useState, type FormEvent } from "react";
import { Link } from "react-router-dom";
import { CalendarPlus } from "lucide-react";
import { client, message } from "../api";
import { Alert, dateLabel, today } from "../ui";
import * as G from "../generated";

export function AddDates({
  event,
  onChanged,
}: {
  event: G.EventFieldsFragment;
  onChanged: () => void;
}) {
  const [open, setOpen] = useState(false);
  const [days, setDays] = useState([""]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [created, setCreated] = useState<
    G.AddEventDatesMutation["addEventDates"]
  >([]);
  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setError("");
    if (new Set([...days, event.eventDate]).size !== days.length + 1)
      return setError(
        "Choose different dates from each other and the original event.",
      );
    setBusy(true);
    try {
      const result = await client.request(G.AddEventDatesDocument, {
        sourceId: event.id,
        revision: event.revision,
        dates: days,
      });
      setCreated(result.addEventDates);
      onChanged();
      setDays([""]);
    } catch (err) {
      setError(message(err));
    } finally {
      setBusy(false);
    }
  }
  return (
    <>
      <button type="button" aria-expanded={open} onClick={() => setOpen(!open)}>
        <CalendarPlus size={16} aria-hidden /> Add dates
      </button>
      {open && (
        <section className="event-access-details series-panel">
          <h2>Add dates to this series</h2>
          {created.length ? (
            <>
              <p role="status">
                Added {created.length} hidden{" "}
                {created.length === 1 ? "date" : "dates"}. Review each date
                before opening signup.
              </p>
              <ul>
                {created.map((item) => (
                  <li key={item.id}>
                    <Link to={"/events/" + item.id + "/edit"}>
                      Edit {dateLabel(item.eventDate)}
                    </Link>
                  </li>
                ))}
              </ul>
              <button onClick={() => setCreated([])}>Add more dates</button>
            </>
          ) : (
            <form onSubmit={submit} data-unsaved={days.some(Boolean)}>
              <p>
                Copy jobs, shifts and supply requests from{" "}
                {dateLabel(event.eventDate)} at local times ({event.timezone}).
                Keep all dates within 12 months of the first. New dates are
                drafts without bookings or supply commitments. Series guests can
                join once signup opens.
              </p>
              {days.map((day, i) => (
                <div className="action-row" key={i}>
                  <label>
                    Date {i + 1}
                    <input
                      required
                      type="date"
                      min={today(event.timezone)}
                      value={day}
                      disabled={busy}
                      onChange={(e) =>
                        setDays(
                          days.map((d, j) => (i === j ? e.target.value : d)),
                        )
                      }
                    />
                  </label>
                  {days.length > 1 && (
                    <button
                      type="button"
                      disabled={busy}
                      aria-label={"Remove date " + (i + 1)}
                      onClick={() => setDays(days.filter((_, j) => i !== j))}
                    >
                      Remove
                    </button>
                  )}
                </div>
              ))}
              {error && <Alert>{error}</Alert>}
              <div className="action-row">
                {days.length < 12 && (
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => setDays([...days, ""])}
                  >
                    Add another date
                  </button>
                )}
                <button className="primary" disabled={busy}>
                  {busy
                    ? "Creating…"
                    : days.length === 1
                      ? "Add date"
                      : "Add " + days.length + " dates"}
                </button>
              </div>
            </form>
          )}
        </section>
      )}
    </>
  );
}
