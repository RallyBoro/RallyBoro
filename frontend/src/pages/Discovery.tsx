import { useState, type FormEvent } from "react";
import { Link, useParams } from "react-router-dom";
import { client } from "../api";
import * as G from "../generated";
import {
  Alert,
  Empty,
  Loader,
  LoadError,
  useLoad,
  dateLabel,
  localDate,
} from "../ui";

function dateValue(date: Date) {
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, "0")}-${String(date.getDate()).padStart(2, "0")}`;
}

export function Discovery() {
  const [input, setInput] = useState<G.PublicSearchInput>(() => ({
    latitude: null,
    longitude: null,
    radiusKm: null,
    fromDate: dateValue(new Date()),
    throughDate: dateValue(new Date(Date.now() + 90 * 86400000)),
  }));
  const [offset, setOffset] = useState(0);
  const [latitude, setLatitude] = useState("");
  const [longitude, setLongitude] = useState("");
  const [nearby, setNearby] = useState(false);
  const [locating, setLocating] = useState(false);
  const [error, setError] = useState("");
  const load = useLoad(
    () => client.request(G.PublicEventsDocument, { input, offset }),
    [input, offset],
  );
  function search(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    setError("");
    setOffset(0);
    setInput({
      fromDate: String(f.get("from")),
      throughDate: String(f.get("through")),
      latitude: nearby ? Number(latitude) : null,
      longitude: nearby ? Number(longitude) : null,
      radiusKm: nearby ? Number(f.get("radius")) * 1.609344 : null,
    });
  }
  function locate() {
    setError("");
    if (!navigator.geolocation) {
      setError("Device location is unavailable. Enter coordinates instead.");
      return;
    }
    setLocating(true);
    navigator.geolocation.getCurrentPosition(
      (position) => {
        setLatitude(String(position.coords.latitude));
        setLongitude(String(position.coords.longitude));
        setLocating(false);
      },
      () => {
        setLocating(false);
        setError(
          "Could not get your location. Allow location access or enter coordinates instead.",
        );
      },
      { enableHighAccuracy: false, timeout: 10000, maximumAge: 60000 },
    );
  }
  return (
    <>
      <div className="page-heading">
        <h1>Browse public events</h1>
      </div>
      <form className="panel" onSubmit={search}>
        <div className="form-grid">
          <label>
            From date
            <input
              type="date"
              name="from"
              defaultValue={input.fromDate}
              required
            />
          </label>
          <label>
            Through date
            <input
              type="date"
              name="through"
              defaultValue={input.throughDate}
              required
            />
          </label>
        </div>
        <label className="check">
          <input
            type="checkbox"
            checked={nearby}
            onChange={(e) => setNearby(e.target.checked)}
          />
          Search near a location
        </label>
        {nearby && (
          <>
            <button type="button" onClick={locate} disabled={locating}>
              {locating ? "Finding location…" : "Use my location"}
            </button>
            <div className="form-grid">
              <label>
                Search latitude
                <input
                  type="number"
                  step="any"
                  min={-90}
                  max={90}
                  value={latitude}
                  onChange={(e) => setLatitude(e.target.value)}
                  required
                />
              </label>
              <label>
                Search longitude
                <input
                  type="number"
                  step="any"
                  min={-180}
                  max={180}
                  value={longitude}
                  onChange={(e) => setLongitude(e.target.value)}
                  required
                />
              </label>
              <label>
                Within miles
                <input
                  type="number"
                  step="any"
                  name="radius"
                  min={0.1}
                  max={310}
                  defaultValue={25}
                  required
                />
              </label>
            </div>
            <p className="small muted">
              Approximate straight-line distance. Your search location is used
              for this request and is not saved.
            </p>
          </>
        )}
        {error && <Alert>{error}</Alert>}
        <button className="primary">Search events</button>
      </form>
      {load.loading ? (
        <Loader />
      ) : load.error ? (
        <LoadError error={load.error} retry={load.refresh} />
      ) : (
        load.data && (
          <>
            <p role="status">
              {load.data.publicEvents.total} public events ·{" "}
              {input.latitude != null ? "Nearest first" : "Earliest first"}
            </p>
            {load.data.publicEvents.items.length === 0 ? (
              <Empty title="No public events found">
                Try different dates or a wider radius. Nearby searches include
                only events with venue coordinates.
              </Empty>
            ) : (
              <div className="event-grid">
                {load.data.publicEvents.items.map((event) => (
                  <article className="event-card" key={event.id}>
                    <div className="card-top">
                      <span className="event-date">
                        {dateLabel(event.eventDate)}
                      </span>
                      <span>
                        {event.signupOpen ? "Signup open" : "Signup closed"}
                      </span>
                    </div>
                    <div className="card-heading">
                      <h2>
                        <Link to={`/public/events/${event.id}`}>
                          {event.title}
                        </Link>
                      </h2>
                      <Link
                        className="card-action"
                        to={`/public/events/${event.id}`}
                      >
                        View event →
                      </Link>
                    </div>
                    <p>{event.organizationName}</p>
                    <p className="location">
                      {event.location || "Location to be confirmed"}
                    </p>
                    {event.distanceKm != null && (
                      <p>
                        {(event.distanceKm / 1.609344).toFixed(1)} miles away
                      </p>
                    )}
                    <p className="card-description">
                      {event.description || "No description provided."}
                    </p>
                  </article>
                ))}
              </div>
            )}
            <div className="pagination">
              <button
                disabled={offset === 0}
                onClick={() => setOffset(Math.max(0, offset - 12))}
              >
                Previous
              </button>
              <span>{load.data.publicEvents.total} events</span>
              <button
                disabled={offset + 12 >= load.data.publicEvents.total}
                onClick={() => setOffset(offset + 12)}
              >
                Next
              </button>
            </div>
          </>
        )
      )}
    </>
  );
}

export function PublicEventView({
  viewer,
  discoveryEnabled,
}: {
  viewer?: G.ViewerQuery["viewer"];
  discoveryEnabled: boolean;
}) {
  const { id } = useParams();
  const load = useLoad(
    () => client.request(G.PublicEventDocument, { id: id! }),
    [id],
  );
  const event = load.data?.publicEvent;
  return (
    <>
      <Link className="back" to={discoveryEnabled ? "/discover" : "/"}>
        {discoveryEnabled ? "← Browse public events" : "← Home"}
      </Link>
      {load.loading ? (
        <Loader />
      ) : load.error ? (
        load.code === "NOT_FOUND" ? (
          <Alert>This event is unavailable.</Alert>
        ) : (
          <LoadError error={load.error} retry={load.refresh} />
        )
      ) : (
        event && (
          <>
            <div className="page-heading">
              <h1>{event.title}</h1>
            </div>
            <section className="panel">
              <p>{event.organizationName}</p>
              <p>
                {dateLabel(event.eventDate)} · {event.timezone}
              </p>
              <p>{event.location || "Location to be confirmed"}</p>
              <p className="event-description">{event.description}</p>
              <p>
                {event.signupOpen
                  ? "Signup is open to organization members and invited attendees."
                  : "Volunteer signup is closed."}
              </p>
              {viewer ? (
                <Link className="button primary" to={`/events/${event.id}`}>
                  Open signup
                </Link>
              ) : (
                <>
                  <p>
                    Ask the organizer for an event or organization invitation to
                    participate.
                  </p>
                  {!viewer && (
                    <Link className="button" to={`/events/${event.id}`}>
                      Sign in to open signup
                    </Link>
                  )}
                </>
              )}
            </section>
            {event.jobs.map((job) => (
              <section className="panel" key={job.id}>
                <h2>{job.name}</h2>
                <p>{job.description}</p>
                {job.eligibility && <p>Eligibility: {job.eligibility}</p>}
                {job.shifts.map((shift) => (
                  <div className="shift-row" key={shift.id}>
                    <span>
                      {localDate(shift.startsAt, event.timezone)} –{" "}
                      {localDate(shift.endsAt, event.timezone)}
                    </span>
                    <strong>
                      {shift.remaining} of {shift.capacity} places available
                    </strong>
                  </div>
                ))}
              </section>
            ))}
          </>
        )
      )}
    </>
  );
}
