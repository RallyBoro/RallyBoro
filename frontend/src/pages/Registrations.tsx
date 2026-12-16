import { useState } from "react";
import { Link } from "react-router-dom";
import { client, message } from "../api";
import { Alert, Empty, useLoad, Loader, LoadError, BookingTime } from "../ui";
import * as G from "../generated";
export function Registrations() {
  const [offset, setOffset] = useState(0);
  const load = useLoad(
    () => client.request(G.RegistrationsDocument, { offset }),
    [offset],
  );
  const [error, setError] = useState("");
  const [busy, setBusy] = useState("");
  async function cancel(id: string) {
    if (!confirm("Cancel this registration and free your place?")) return;
    setBusy(id);
    setError("");
    try {
      await client.request(G.CancelDocument, { id });
      load.refresh();
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy("");
    }
  }
  return (
    <>
      <div className="page-heading">
        <div>
          <h1>My registrations</h1>
        </div>
      </div>
      {error && <Alert>{error}</Alert>}
      {load.loading ? (
        <Loader />
      ) : load.error ? (
        <LoadError error={load.error} retry={load.refresh} />
      ) : (
        load.data && (
          <>
            {load.data.myRegistrations.length === 0 ? (
              <Empty title="No registrations yet">
                <Link to="/">View events</Link>
              </Empty>
            ) : (
              load.data.myRegistrations.map((r) => (
                <article className="registration-card" key={r.id}>
                  <div>
                    <span
                      className={
                        "badge " +
                        (r.status === "CONFIRMED" ? "open" : "closed")
                      }
                    >
                      {r.status === "CONFIRMED" ? "Confirmed" : "Cancelled"}
                    </span>
                    <h2>
                      <Link to={"/events/" + r.event.id}>{r.event.title}</Link>
                    </h2>
                    <BookingTime booked={r.booked} />
                    <small>Event reference · {r.reference}</small>
                  </div>
                  {r.status === "CONFIRMED" && (
                    <button disabled={!!busy} onClick={() => cancel(r.id)}>
                      {busy === r.id ? "Cancelling…" : "Cancel registration"}
                    </button>
                  )}
                </article>
              ))
            )}
            <div className="pagination">
              <button
                disabled={!offset}
                onClick={() => setOffset(Math.max(0, offset - 25))}
              >
                Previous
              </button>
              <button
                disabled={load.data.myRegistrations.length < 25}
                onClick={() => setOffset(offset + 25)}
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
