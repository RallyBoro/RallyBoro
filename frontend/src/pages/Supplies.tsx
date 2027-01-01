import { ManagedSupply } from "./ManagedGuests";
import { AdjustStaffing } from "./StaffingAdjustments";
import { useContext, useLayoutEffect, useRef, useState, type FormEvent } from "react";
import { Link } from "react-router-dom";
import { Package, Plus } from "lucide-react";
import { client, message } from "../api";
import { Session, ActionResult, Alert, dateLabel, useLoad } from "../ui";
import * as G from "../generated";
import "./supplies.css";

type Item = G.SuppliesQuery["supplies"][number];
type Save = (action: () => Promise<unknown>, notice: string) => Promise<void>;

function RequestForm({
  eventId,
  item,
  save,
  cancel,
}: {
  eventId: string;
  item?: Item;
  save: Save;
  cancel: () => void;
}) {
  const locked = !!item && item.remaining !== item.quantity;
  function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    const input = {
      eventId,
      id: item?.id,
      revision: item?.revision,
      name: String(f.get("name")),
      description: String(f.get("description")),
      durable: locked ? item.durable : f.get("kind") === "durable",
      quantity: Number(f.get("quantity")),
    };
    void save(() => client.request(G.SaveSupplyDocument, { input }), "Supply request saved.");
  }
  return (
    <form onSubmit={submit} className="supply-form">
      <label>
        Item
        <input
          required
          maxLength={120}
          name="name"
          readOnly={locked}
          defaultValue={item?.name}
          placeholder="Folding chairs"
        />
      </label>
      <div className="form-grid">
        <label>
          Quantity needed
          <input
            type="number"
            name="quantity"
            required
            min={Math.max(1, item ? item.quantity - item.remaining : 1)}
            max={2147483647}
            defaultValue={item?.quantity ?? 1}
          />
        </label>
        <label>
          Item type
          <select name="kind" disabled={locked} defaultValue={item?.durable ? "durable" : "consumable"}>
            <option value="consumable">Consumable · one date</option>
            <option value="durable">Durable · reusable</option>
          </select>
        </label>
      </div>
      <label>
        Requirements (optional)
        <textarea name="description" maxLength={1000} readOnly={locked} defaultValue={item?.description} />
      </label>
      {locked && <p className="small muted">Only quantity can change while people have committed.</p>}
      <div className="action-row">
        <button className="primary">Save request</button>
        <button type="button" onClick={cancel}>
          Cancel
        </button>
        {item && !locked && (
          <button
            type="button"
            onClick={() => {
              if (confirm("Remove this request for " + item.name + "?")) {
                void save(
                  () =>
                    client.request(G.RemoveSupplyDocument, {
                      id: item.id,
                      revision: item.revision,
                    }),
                  "Request removed.",
                );
              }
            }}
          >
            Remove request
          </button>
        )}
      </div>
    </form>
  );
}

function CommitmentForm({
  item,
  save,
  cancel,
  returnKey,
}: {
  item: Item;
  save: Save;
  cancel: () => void;
  returnKey?: string;
}) {
  const [mode, setMode] = useState(item.dates.some((d) => d.id === item.id) ? "one" : "some");
  const [selected, setSelected] = useState([item.id]);
  const [amount, setAmount] = useState(String(item.mine || 1));
  const [withdraw, setWithdraw] = useState(item.mine > 0 && !item.dates.some((d) => d.id === item.id && d.open));
  const eligible = item.dates.filter((d) => (withdraw ? d.mine > 0 : d.open));
  const dates = eligible.filter((d) => (mode === "one" ? d.id === item.id : mode === "all" || selected.includes(d.id)));
  const max = dates.reduce((limit, d) => Math.min(limit, d.mine + d.remaining), 2147483647);
  const quantity = withdraw ? 0 : Number(amount);
  function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!dates.length) {
      return;
    }
    void save(
      () =>
        client.request(G.CommitSupplyDocument, {
          returnKey,
          quantity,
          dates: dates.map((d) => ({
            id: d.id,
            revision: d.revision,
            previous: d.mine,
            eventDate: d.eventDate,
          })),
        }),
      withdraw ? "Commitment withdrawn." : "Commitment saved.",
    );
  }
  return (
    <form onSubmit={submit} className="supply-form">
      {item.dates.some((d) => d.mine > 0) && (
        <label>
          Action
          <select
            value={withdraw ? "withdraw" : "provide"}
            onChange={(e) => {
              setWithdraw(e.target.value === "withdraw");
              setMode("one");
              setSelected([item.id]);
            }}
          >
            <option value="provide">Set my quantity</option>
            <option value="withdraw">Withdraw commitment</option>
          </select>
        </label>
      )}
      {item.durable && (item.dates.length > 1 || !item.dates.some((d) => d.id === item.id)) && (
        <label>
          Apply to
          <select value={mode} onChange={(e) => setMode(e.target.value)}>
            <option value="one">This event only</option>
            <option value="all">All remaining {withdraw ? "committed" : "open"} dates</option>
            <option value="some">Select specific dates</option>
          </select>
        </label>
      )}
      {(mode === "some" ? eligible : dates).map((d) => {
        const label = dateLabel(d.eventDate) + " · " + d.remaining + " needed · " + d.mine + " from you";
        return mode === "some" ? (
          <label className="check" key={d.id}>
            <input
              type="checkbox"
              checked={selected.includes(d.id)}
              onChange={(e) =>
                setSelected(e.target.checked ? [...selected, d.id] : selected.filter((id) => id !== d.id))
              }
            />
            {label}
          </label>
        ) : (
          <p key={d.id} className="small">
            {label}
          </p>
        );
      })}
      {!dates.length && <p>Select an eligible date to continue.</p>}
      {!withdraw &&
        dates.length > 0 &&
        (max > 0 ? (
          <label>
            My total per selected date (up to {max})
            <input
              type="number"
              required
              min={1}
              max={max}
              value={amount}
              onChange={(e) => setAmount(e.target.value)}
            />
          </label>
        ) : (
          <p>A selected date is full. Choose other dates.</p>
        ))}
      <div className="action-row">
        <button className="primary" disabled={!dates.length || (!withdraw && !max)}>
          {withdraw ? "Confirm withdrawal" : "Confirm quantity"}
        </button>
        <button type="button" onClick={cancel}>
          Cancel
        </button>
      </div>
    </form>
  );
}

export function Supplies({
  eventId,
  manager = false,
  version,
  changed,
  returnKey,
  ended,
}: {
  eventId: string;
  manager?: boolean;
  version?: unknown;
  changed?: () => void;
  returnKey?: string;
  ended: boolean;
}) {
  const managed = useContext(Session)?.managedGuestsEnabled && manager;
  const [edit, setEdit] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const load = useLoad(
    () => client.request(G.SuppliesDocument, { eventId, returnKey }),
    [eventId, returnKey, version],
    true,
    !edit && !busy,
  );
  const items = load.data?.supplies ?? [];
  const section = useRef<HTMLElement>(null);
  const focusAfterChange = useRef<string | null>(null);
  useLayoutEffect(() => {
    const target = focusAfterChange.current;
    if (target === null || load.refreshing || !section.current) {
      return;
    }
    const control = edit
      ? section.current.querySelector<HTMLElement>("form :is(input:not([type=hidden]),select,textarea,button):enabled")
      : Array.from(section.current.querySelectorAll<HTMLButtonElement>("button[data-editor]")).find(
          (button) => button.dataset.editor === target,
        );
    (control ?? section.current.querySelector("h2"))?.focus();
    focusAfterChange.current = null;
  }, [edit, load.refreshing]);
  function show(id: string) {
    focusAfterChange.current = id || edit;
    setEdit(id);
    setError("");
    setNotice("");
  }
  const cancel = () => show("");
  const save: Save = async (action, text) => {
    setBusy(true);
    setError("");
    try {
      await action();
      setEdit("");
      setNotice(text);
      changed?.();
      load.refresh();
    } catch (e) {
      setError(message(e));
      load.refresh();
    } finally {
      setBusy(false);
    }
  };
  if (load.error) {
    return (
      <Alert>
        {load.error} <button onClick={load.refresh}>Retry supplies</button>
      </Alert>
    );
  }
  if (!manager && !items.length && !notice && !error) {
    return null;
  }
  return (
    <section ref={section} className="supplies" aria-label="Supplies">
      <div className="schedule-toolbar">
        <h2 tabIndex={-1}>
          <Package size={19} aria-hidden /> Supplies
        </h2>
        {manager && !ended && !edit && (
          <button data-editor="new" onClick={() => show("new")}>
            <Plus size={16} aria-hidden />
            Request supplies
          </button>
        )}
      </div>
      <ActionResult notice={notice} error={error} />
      <fieldset disabled={busy || load.refreshing}>
        {edit === "new" && <RequestForm eventId={eventId} save={save} cancel={cancel} />}
        {items.map((item) => (
          <div className="supply-item" key={item.id}>
            <div className="schedule-toolbar">
              <h3>{item.name}</h3>
              <span className="small muted">{item.durable ? "Durable" : "Consumable"}</span>
            </div>
            {item.description && <p>{item.description}</p>}
            <div className="supply-progress">
              <progress value={item.quantity - item.remaining} max={item.quantity} aria-label={item.name} />
              <span>
                {item.quantity - item.remaining} of {item.quantity} committed · {item.remaining} needed
              </span>
            </div>
            {item.mine > 0 && (
              <p className="success">
                {item.awaiting ? "Awaiting reconfirmation · " : "You’re bringing "}
                {item.mine}.
              </p>
            )}
            {manager && item.contributors.length > 0 && (
              <details>
                <summary>Contributors ({item.contributors.length})</summary>
                <ul>
                  {item.contributors.map((c, index) => (
                    <li key={index}>
                      {c.name} · {c.quantity} {managed && " · " + c.reference}
                      {c.awaiting && " · Awaiting reconfirmation"}
                    </li>
                  ))}
                </ul>
              </details>
            )}
            {!edit && !ended && (
              <div className="action-row">
                {item.dates.some((d) => d.mine > 0 || d.remaining > 0) && (
                  <button
                    data-editor={"commit" + item.id}
                    aria-label={(item.mine ? "Manage commitment" : "Provide supplies") + " · " + item.name}
                    onClick={() => show("commit" + item.id)}
                  >
                    {item.mine ? "Manage commitment" : "Provide supplies"}
                  </button>
                )}
                {managed && item.dates.some((d) => d.id === item.id && d.open) && (
                  <button
                    data-editor={"managed" + item.id}
                    aria-label={"Assign guest supplies · " + item.name}
                    onClick={() => show("managed" + item.id)}
                  >
                    Assign guest supplies
                  </button>
                )}
                {manager && item.quantity - item.remaining > 1 && (
                  <AdjustStaffing
                    eventId={eventId}
                    supplyId={item.id}
                    changed={() => {
                      load.refresh();
                      changed?.();
                    }}
                  />
                )}
                {manager && (
                  <button
                    data-editor={"edit" + item.id}
                    aria-label={"Edit request · " + item.name}
                    onClick={() => show("edit" + item.id)}
                  >
                    Edit request
                  </button>
                )}
              </div>
            )}
            {edit === "edit" + item.id && <RequestForm eventId={eventId} item={item} save={save} cancel={cancel} />}
            {managed && edit === "managed" + item.id && (
              <ManagedSupply eventId={eventId} item={item} save={save} cancel={cancel} />
            )}
            {edit === "commit" + item.id && (
              <CommitmentForm item={item} save={save} cancel={cancel} returnKey={returnKey} />
            )}
          </div>
        ))}
      </fieldset>
    </section>
  );
}

export function MySupplies({
  returnKey,
  excludeEvent,
  version,
  changed,
}: {
  returnKey?: string;
  excludeEvent?: string;
  version?: unknown;
  changed?: () => void;
}) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const load = useLoad(
    () => client.request(G.MySuppliesDocument, { returnKey }),
    [returnKey, excludeEvent, version],
    true,
    !busy,
  );
  const [notice, setNotice] = useState("");
  const rows = load.data?.mySupplies.filter((item) => item.eventId !== excludeEvent);
  if (!rows?.length && !notice && !error) {
    return null;
  }
  async function withdraw(item: G.MySuppliesQuery["mySupplies"][number]) {
    if (!confirm("Withdraw " + item.quantity + " × " + item.name + " for " + dateLabel(item.eventDate) + "?")) {
      return;
    }
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await client.request(G.CommitSupplyDocument, {
        returnKey,
        quantity: 0,
        dates: [
          {
            id: item.id,
            revision: item.revision,
            eventDate: item.eventDate,
            previous: item.quantity,
          },
        ],
      });
      setNotice("Withdrawn · " + item.name + " · " + dateLabel(item.eventDate));
      changed?.();
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
      load.refresh();
    }
  }
  return (
    <section className="supplies" aria-label="My supplies">
      <h2>{excludeEvent ? "Supplies on other dates" : "My supplies"}</h2>
      <ActionResult notice={notice} error={error} />
      {rows?.map((item) => (
        <div key={item.id} className="supply-item">
          <div className="schedule-toolbar">
            <strong>
              {item.quantity} × {item.name} · {dateLabel(item.eventDate)}
              {item.awaiting && " · Awaiting reconfirmation"}
            </strong>
            <button
              aria-label={["Withdraw", item.name, item.title, dateLabel(item.eventDate)].filter(Boolean).join(" · ")}
              disabled={busy}
              onClick={() => withdraw(item)}
            >
              Withdraw
            </button>
          </div>
          {item.eventId &&
            item.title &&
            (returnKey ? <span>{item.title}</span> : <Link to={"/events/" + item.eventId}>{item.title}</Link>)}
        </div>
      ))}
    </section>
  );
}
