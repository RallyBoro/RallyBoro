import { useState } from "react";
import { client, message } from "../api";
import * as G from "../generated";
import { Alert, CopyButton, useLoad, useBookingRequests } from "../ui";

type Candidate = G.ManagedGuestCandidatesQuery["managedGuestCandidates"][number];
export type GuestChoice = { name: string; person?: Candidate };

export function GuestPicker({
  eventId,
  supply = false,
  choose,
}: {
  eventId: string;
  supply?: boolean;
  choose: (value?: GuestChoice) => void;
}) {
  const [name, setName] = useState("");
  const [selected, setSelected] = useState("");
  const matches = useLoad(async () => {
    const people =
      name.trim() || supply
        ? (
            await client.request(G.ManagedGuestCandidatesDocument, {
              eventId,
              name: name.trim() || null,
              managedOnly: supply,
            })
          ).managedGuestCandidates
        : [];
    return { name, people };
  }, [eventId, name, supply]);
  const people = matches.data?.name === name ? matches.data.people : [];
  const ready = matches.data?.name === name && !matches.error;
  return (
    <div className="assignment-summary">
      <p>
        Use an existing person when possible so their schedule stays together. You’re responsible for notifying anyone
        you add by name.
      </p>
      <label>
        Volunteer name
        <input
          autoComplete="off"
          maxLength={80}
          value={name}
          onChange={(e) => {
            setName(e.target.value);
            setSelected("");
            choose();
          }}
        />
      </label>
      {matches.error && <Alert>{matches.error}</Alert>}
      {ready && (people.length > 0 || name.trim()) && (
        <label>
          {people.length ? "Choose the correct person" : "New guest"}
          <select
            value={selected}
            required
            onChange={(e) => {
              const value = e.target.value;
              setSelected(value);
              const person = people.find((p) => p.id === value);
              choose(
                person ? { name: person.displayName, person } : value === "new" ? { name: name.trim() } : undefined,
              );
            }}
          >
            <option value="">Choose a person</option>
            {people.map((p) => (
              <option key={p.id} value={p.id}>
                {p.displayName} · {p.managed ? "Managed guest" : p.guest ? "Guest" : "Account"} · {p.reference}
              </option>
            ))}
            {name.trim() && <option value="new">Add {name.trim()} as a new guest</option>}
          </select>
        </label>
      )}
      {people.length === 100 && <p>Showing the first 100. Enter the full name to narrow the list.</p>}
    </div>
  );
}

export function ManagedSupply({
  eventId,
  item,
  cancel,
  save,
}: {
  eventId: string;
  item: G.SuppliesQuery["supplies"][number];
  cancel: () => void;
  save: (action: () => Promise<unknown>, notice: string) => Promise<void>;
}) {
  const [choice, setChoice] = useState<GuestChoice>();
  const submit = useBookingRequests();
  const date = item.dates.find((d) => d.id === item.id);
  const previous = item.contributors.find((c) => c.reference === choice?.person?.reference)?.quantity ?? 0;
  if (!date) {
    return null;
  }
  return (
    <form
      className="panel"
      onSubmit={(e) => {
        e.preventDefault();
        if (!choice) {
          return;
        }
        const quantity = Number(new FormData(e.currentTarget).get("quantity"));
        const selection = { id: item.id, revision: item.revision, eventDate: date.eventDate, previous };
        void save(
          () =>
            submit(JSON.stringify([choice, quantity, selection]), (requestId) =>
              client.request(G.AssignManagedGuestDocument, {
                input: {
                  eventId,
                  requestId,
                  shiftId: null,
                  guestId: choice.person?.id ?? null,
                  name: choice.person ? null : choice.name,
                  supply: selection,
                  quantity,
                  answers: [],
                },
              }),
            ),
          "Updated " + item.name + " for " + choice.name + ".",
        );
      }}
    >
      <GuestPicker eventId={eventId} supply choose={setChoice} />
      {choice && (
        <label>
          Quantity for this date {previous > 0 && "(enter 0 to withdraw)"}
          <input
            key={choice.person?.id ?? choice.name}
            type="number"
            name="quantity"
            required
            min={previous ? 0 : 1}
            max={previous + item.remaining}
            defaultValue={previous || 1}
          />
        </label>
      )}
      <div className="action-row">
        <button className="primary" disabled={!choice}>
          Save guest commitment
        </button>
        <button type="button" onClick={cancel}>
          Cancel
        </button>
      </div>
    </form>
  );
}

export function ClaimLink({ eventId, userId }: { eventId: string; userId: string }) {
  const [link, setLink] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [revoked, setRevoked] = useState(false);
  async function change(revoke: boolean) {
    setBusy(true);
    setError("");
    setRevoked(false);
    setLink("");
    try {
      const result = await client.request(G.GuestClaimLinkDocument, { eventId, userId, revoke });
      if (result.guestClaimLink) {
        setLink(new URL("/guest#claim=" + result.guestClaimLink, window.location.origin).href);
      }
      setRevoked(revoke);
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  return (
    <details className="panel">
      <summary>Guest claim link</summary>
      <p>
        Share privately with this volunteer only. Anyone with the link can take control of this guest’s commitments
        across their dates. A new link replaces the previous one and expires in seven days.
      </p>
      {error && <Alert>{error}</Alert>}
      {revoked && <p role="status">Claim link revoked.</p>}
      {link && (
        <>
          <label>
            Private claim link
            <input readOnly value={link} onFocus={(e) => e.currentTarget.select()} />
          </label>
          <CopyButton value={link} label="Copy claim link" />
        </>
      )}
      <div className="action-row">
        <button disabled={busy} onClick={() => void change(false)}>
          Create claim link
        </button>
        <button disabled={busy} onClick={() => void change(true)}>
          Revoke claim link
        </button>
      </div>
    </details>
  );
}
