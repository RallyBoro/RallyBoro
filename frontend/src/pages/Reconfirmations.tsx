import { useState } from "react";
import { client, message } from "../api";
import * as G from "../generated";
import { ActionResult, Alert, useLoad } from "../ui";

type Pending = G.ReconfirmationsQuery["reconfirmations"][number];

export function Reconfirmations({
  managedEvent,
  returnKey,
  version,
  changed,
}: {
  managedEvent?: string;
  returnKey?: string;
  version: unknown;
  changed: () => void;
}) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const load = useLoad(
    async () => (await client.request(G.ReconfirmationsDocument, { managedEvent, returnKey })).reconfirmations,
    [managedEvent, returnKey, version],
    true,
    !busy,
  );
  const groups = new Map<string, Pending[]>();
  for (const row of load.data ?? []) {
    const group = groups.get(row.eventId) ?? [];
    group.push(row);
    groups.set(row.eventId, group);
  }

  function actionName(action: string, row: Pending) {
    return [action, row.participant, row.commitment, row.title, row.interval].filter(Boolean).join(" · ");
  }

  async function respond(rows: Pending[], accept: boolean) {
    const first = rows[0];
    if (
      !accept &&
      !confirm(
        (managedEvent ? "Remove " + first.participant + " from " : "Decline ") +
          first.commitment +
          " at " +
          first.title +
          " and release the reservation?",
      )
    ) {
      return;
    }
    if (
      accept &&
      managedEvent &&
      !confirm(
        "I contacted " + first.participant + " and they agreed to " + first.commitment + " · " + first.interval + ".",
      )
    ) {
      return;
    }
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await client.request(G.RespondToScheduleDocument, {
        returnKey,
        eventId: first.eventId,
        ids: rows.map((row) => row.id),
        confirm: accept,
        agreed: accept && !!managedEvent,
      });
      setNotice(accept ? "Reconfirmed · " + first.title : "Reservation released · " + first.title);
      changed();
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
      load.refresh();
    }
  }
  if (!groups.size && !load.error && !notice && !error) {
    return null;
  }
  return (
    <section className="panel" aria-label="Schedule responses">
      <ActionResult notice={notice} error={error} />
      {load.error && <Alert>{load.error}</Alert>}
      {groups.size > 0 && (
        <>
          <h2>Awaiting reconfirmation</h2>
          <p>
            {managedEvent
              ? "These places and supplies remain reserved. Follow up with each volunteer before confirming on their behalf."
              : "Your places and supplies are held. Review the new times and confirm what you can still do."}
          </p>
          {[...groups.entries()].map(([id, rows]) => (
            <div key={id}>
              {!managedEvent && <h3>{rows[0].title}</h3>}
              {rows.map((row) => (
                <article key={row.id} className="supply-item">
                  {row.participant && <strong>{row.participant}</strong>}
                  <div>{row.commitment}</div>
                  <div>{row.interval}</div>
                  {row.conflict && (
                    <p className="alert">
                      Time conflict with another confirmed commitment. Resolve it before confirming.
                    </p>
                  )}
                  <div className="action-row">
                    <button
                      aria-label={actionName(managedEvent ? "Confirm for volunteer" : "Reconfirm", row)}
                      disabled={busy || row.conflict}
                      onClick={() => void respond([row], true)}
                    >
                      {managedEvent ? "Confirm for volunteer" : "Reconfirm"}
                    </button>
                    <button
                      aria-label={actionName(managedEvent ? "Remove commitment" : "Decline", row)}
                      disabled={busy}
                      onClick={() => void respond([row], false)}
                    >
                      {managedEvent ? "Remove commitment" : "Decline"}
                    </button>
                  </div>
                </article>
              ))}
              {!managedEvent && rows.length > 1 && !rows.some((row) => row.conflict) && (
                <button
                  className="primary"
                  aria-label={"Confirm all for this event · " + rows[0].title}
                  disabled={busy}
                  onClick={() => void respond(rows, true)}
                >
                  Confirm all for this event
                </button>
              )}
            </div>
          ))}
        </>
      )}
    </section>
  );
}
