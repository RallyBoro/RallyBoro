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
              sharing.
            </p>
            {profile.sharing.map((org) => (
              <div className="shift-row" key={org.organizationId}>
                <strong>{org.organizationName}</strong>
                <div className="action-row">
                  <label className="check">
                    <input
                      type="checkbox"
                      name="shareEmail"
                      aria-label={"Share email with " + org.organizationName}
                      value={org.organizationId}
                      defaultChecked={org.email}
                    />{" "}
                    Email
                  </label>
                  <label className="check">
                    <input
                      type="checkbox"
                      name="sharePhone"
                      aria-label={"Share phone with " + org.organizationName}
                      value={org.organizationId}
                      defaultChecked={org.phone}
                    />{" "}
                    Phone
                  </label>
                </div>
              </div>
            ))}
          </>
        )}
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
        <span>No contact details shared with this organization.</span>
      )}
    </div>
  );
}
