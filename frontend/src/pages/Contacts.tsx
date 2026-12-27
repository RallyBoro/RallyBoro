import { useState, type FormEvent } from "react";
import { client, message } from "../api";
import * as G from "../generated";
import { Alert, Loader, LoadError, useLoad } from "../ui";

export function ContactSettings() {
  const load = useLoad(() => client.request(G.ContactProfileDocument), []);
  const profile = load.data?.contactProfile;
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [saved, setSaved] = useState(false);
  async function save(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!profile) return;
    const form = new FormData(e.currentTarget);
    setError("");
    setBusy(true);
    try {
      await client.request(G.SaveContactDocument, {
        revision: profile.revision,
        phone: String(form.get("phone")),
        email: String(form.get("email")),
        sharePhone: form.getAll("sharePhone").map(String),
        shareEmail: form.getAll("shareEmail").map(String),
        eventPhone: form.getAll("eventPhone").map(String),
        eventEmail: form.getAll("eventEmail").map(String),
      });
      setSaved(true);
      load.refresh();
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  if (load.loading) return <Loader />;
  if (load.error) return <LoadError error={load.error} retry={load.refresh} />;
  if (!profile)
    return (
      <section className="panel">
        <h2>Contact information</h2>
        <p className="muted">
          Contact sharing is unavailable until this site enables encrypted
          contact storage.
        </p>
      </section>
    );
  return (
    <form className="panel" onSubmit={save} onChange={() => setSaved(false)}>
      <h2>Contact information</h2>
      <p>
        Optional and private by default. These details are separate from your
        sign-in and recovery settings.
      </p>
      <fieldset disabled={busy} className="contact-fields">
        <div className="form-grid">
          <label>
            Contact email
            <input
              type="email"
              name="email"
              autoComplete="email"
              maxLength={254}
              defaultValue={profile.contact.email ?? ""}
            />
          </label>
          <label>
            Phone number
            <input
              type="tel"
              name="phone"
              autoComplete="tel"
              maxLength={40}
              defaultValue={profile.contact.phone ?? ""}
            />
          </label>
        </div>
        {profile.sharing.length > 0 && (
          <>
            <h3>Share by organization</h3>
            <p className="small muted">
              Organization managers and managers of events you’re signed up for
              can see the fields you select. Clear a box and save to stop
              organization-wide sharing.
            </p>
            {profile.sharing.map((org) => (
              <SharingRow
                key={org.organizationId}
                id={org.organizationId}
                label={org.organizationName}
                scope="share"
                selection={org}
              />
            ))}
          </>
        )}
        <h3>Share by event</h3>
        <p className="small muted">
          {profile.events.length === 0
            ? "After you sign up, you can share details with managers of just that event."
            : "Event managers can see selected details for all your confirmed shifts at that event. Canceling your last shift clears the event selection. Fields shared with the organization remain visible even if unchecked here."}
        </p>
        {profile.events.map((event) => (
          <SharingRow
            key={event.eventId}
            id={event.eventId}
            label={event.title}
            detail={event.date + " · " + event.organizationName}
            scope="event"
            selection={event}
          />
        ))}
      </fieldset>
      {error && <Alert>{error}</Alert>}
      {saved && (
        <p role="status" className="success">
          Contact preferences saved.
        </p>
      )}
      <button className="primary" disabled={busy}>
        Save contact preferences
      </button>
    </form>
  );
}

function SharingRow({
  id,
  label,
  detail,
  scope,
  selection,
}: {
  id: string;
  label: string;
  detail?: string;
  scope: "share" | "event";
  selection: { email: boolean; phone: boolean };
}) {
  const recipient = detail ? label + " · " + detail : label;
  return (
    <div className="shift-row">
      <div>
        <strong>{label}</strong>
        {detail && <div className="small muted">{detail}</div>}
      </div>
      <div className="action-row">
        {(["email", "phone"] as const).map((field) => {
          const title = field === "email" ? "Email" : "Phone";
          return (
            <label className="check" key={field}>
              <input
                type="checkbox"
                name={scope + title}
                aria-label={"Share " + field + " with " + recipient}
                value={id}
                defaultChecked={selection[field]}
              />{" "}
              {title}
            </label>
          );
        })}
      </div>
    </div>
  );
}

type Target =
  { organizationId: string; userId: string } | { registrationId: string };
export function SharedContact({
  name,
  target,
  heading = false,
}: {
  heading?: boolean;
  name: string;
  target: Target;
}) {
  const [open, setOpen] = useState(false);
  return (
    <details
      className="shared-contact"
      onToggle={(e) => setOpen(e.currentTarget.open)}
    >
      <summary>{heading ? <h3>{name}</h3> : name}</summary>
      {open && <ContactDetails target={target} />}
    </details>
  );
}

function ContactDetails({ target }: { target: Target }) {
  const load = useLoad(
    () =>
      "registrationId" in target
        ? client.request(G.AssignmentContactDocument, target)
        : client.request(G.MemberContactDocument, target),
    [],
  );
  if (load.loading) return <span role="status">Loading contact…</span>;
  if (load.error) return <LoadError error={load.error} retry={load.refresh} />;
  const contact = load.data?.contact;
  return (
    <div className="contact-details">
      {contact?.email && (
        <a href={"mailto:" + encodeURIComponent(contact.email)}>
          {contact.email}
        </a>
      )}
      {contact?.phone && <a href={"tel:" + contact.phone}>{contact.phone}</a>}
      {!contact?.phone && !contact?.email && (
        <span>No contact details shared.</span>
      )}
    </div>
  );
}
