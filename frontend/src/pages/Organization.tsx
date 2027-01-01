import { useState, type FormEvent } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { LinkExpiry, ShareCode } from "./GroupLink";
import { SharedContact } from "./Contacts";
import { client, message } from "../api";
import { Alert, CopyButton, dateLabel, Loader, LoadError, useLoad, useSession } from "../ui";
import * as G from "../generated";
function Pager({
  offset,
  count,
  onChange,
  label,
}: {
  offset: number;
  count: number;
  onChange: (value: number) => void;
  label: string;
}) {
  if (!offset && count < 25) {
    return null;
  }
  return (
    <div className="pagination">
      <button disabled={!offset} onClick={() => onChange(Math.max(0, offset - 25))}>
        Previous {label}
      </button>
      <button disabled={count < 25} onClick={() => onChange(offset + 25)}>
        Next {label}
      </button>
    </div>
  );
}
function PermissionFields({ person }: { person: G.OrganizationMembersQuery["members"][number] }) {
  const [manage, setManage] = useState(person.canManage);
  const [organize, setOrganize] = useState(person.directOrganizer);
  return (
    <>
      <label className="check">
        <input type="checkbox" name="manage" checked={manage} onChange={(e) => setManage(e.target.checked)} />
        Manage organization and permissions
      </label>
      <label className="check">
        <input type="checkbox" name="organize" checked={organize} onChange={(e) => setOrganize(e.target.checked)} />
        Create and manage all events independently of organization management
      </label>
      <p aria-live="polite">
        After saving, this member{" "}
        {manage
          ? "can manage the organization and all events."
          : organize
            ? "can manage all events but cannot manage the organization."
            : "will have volunteer access plus any individual event grants."}{" "}
        Individual event grants retained: {person.eventGrantCount ?? 0}.
      </p>
    </>
  );
}

export function Organization() {
  const { organization, viewer, reload } = useSession();
  const org = organization.organizationId;
  const tabs = ["Members & invitations", "Event access", "Access history"];
  const [params, setParams] = useSearchParams();
  const sections = ["members", "access", "history"];
  const tab = tabs[sections.indexOf(params.get("section") ?? "")] ?? tabs[0];
  const [scope, setScope] = useState("volunteer");
  const showEvents = tab === tabs[1] || (tab === tabs[0] && scope === "event");
  const [memberOffset, setMemberOffset] = useState(0),
    [inviteOffset, setInviteOffset] = useState(0),
    [auditOffset, setAuditOffset] = useState(0),
    [eventOffset, setEventOffset] = useState(0),
    [managerOffset, setManagerOffset] = useState(0);
  const [eventId, setEventId] = useState("");
  const members = useLoad(
    () =>
      client.request(G.OrganizationMembersDocument, {
        organizationId: org,
        offset: memberOffset,
      }),
    [org, memberOffset],
  );
  const invitations = useLoad(
    () =>
      client.request(G.OrganizationInvitationsDocument, {
        organizationId: org,
        offset: inviteOffset,
      }),
    [org, inviteOffset],
  );
  const events = useLoad(
    () =>
      showEvents
        ? client.request(G.OrganizationEventsDocument, {
            organizationId: org,
            offset: eventOffset,
          })
        : Promise.resolve(null),
    [org, eventOffset, showEvents],
  );
  const selected = events.data?.events.items.find((event) => event.id === eventId);
  const eventLabel = selected && `${selected.title} · ${dateLabel(selected.eventDate)}`;
  const audit = useLoad(
    () =>
      tab === tabs[2]
        ? client.request(G.OrganizationAuditDocument, {
            organizationId: org,
            offset: auditOffset,
          })
        : Promise.resolve(null),
    [org, auditOffset, tab],
  );
  const managers = useLoad(
    () =>
      tab === tabs[1] && eventId
        ? client.request(G.EventManagersDocument, {
            eventId,
            offset: managerOffset,
          })
        : Promise.resolve(null),
    [org, eventId, managerOffset, tab],
  );
  const [error, setError] = useState(""),
    [notice, setNotice] = useState(""),
    [link, setLink] = useState("");
  const [busy, setBusy] = useState(false);
  const current = invitations.data?.organizationShareLink;
  const [group, setGroup] = useState<G.CreateOrganizationShareLinkMutation["createOrganizationShareLink"]>();
  const [days, setDays] = useState("7");
  function changeLink(revoke: boolean) {
    if (
      current &&
      !confirm(
        (revoke ? "Revoke" : "Replace") +
          " this group link? The old link and QR code will stop working. Existing members keep their access.",
      )
    ) {
      return;
    }
    void run(
      async () => {
        try {
          if (revoke && current) {
            await client.request(G.RevokeInvitationDocument, { organizationId: org, id: current.id });
            setGroup(undefined);
          } else {
            const result = await client.request(G.CreateOrganizationShareLinkDocument, {
              organizationId: org,
              expiresInDays: days ? Number(days) : null,
              replaceId: current?.id,
            });
            setGroup(result.createOrganizationShareLink);
          }
        } catch (error) {
          invitations.refresh();
          throw error;
        }
      },
      revoke ? "Group link revoked." : "Group link ready. Save the link or QR code now.",
    );
  }
  function refresh() {
    members.refresh();
    invitations.refresh();
    audit.refresh();
    managers.refresh();
    events.refresh();
  }
  async function run(action: () => Promise<unknown>, success: string) {
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await action();
      setNotice(success);
      refresh();
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  async function invite(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (scope === "event" && !selected) {
      return;
    }
    setLink("");
    await run(async () => {
      const result = await client.request(G.CreateInvitationDocument, {
        organizationId: org,
        canManage: scope === "manage",
        canOrganize: scope === "organize",
        eventId: scope === "event" ? selected!.id : null,
      });
      setLink(new URL("/invite/" + result.createInvitation.token, window.location.origin).href);
    }, "Invitation created.");
  }
  async function permissions(e: FormEvent<HTMLFormElement>, userId: string) {
    e.preventDefault();
    const data = new FormData(e.currentTarget);
    await run(async () => {
      await client.request(G.SetPermissionsDocument, {
        organizationId: org,
        userId,
        canManage: data.get("manage") === "on",
        canOrganize: data.get("organize") === "on",
      });
      if (userId === viewer.id) {
        reload();
      }
    }, "Permissions saved.");
  }
  const ownership = members.data?.organizationOwnership;
  function changeOwnership(person: G.OrganizationMembersQuery["members"][number], action: G.OwnershipAction) {
    const name = person.displayName + " (" + person.reference + ")";
    const question = {
      ADD: "Make " + name + " an equal owner? They can remove your ownership or add other owners.",
      TRANSFER: "Transfer your ownership to " + name + "? You will remain a manager and lose ownership immediately.",
      REMOVE: "Remove ownership from " + name + "? They will remain an organization manager.",
    };
    if (confirm(organization.organizationName + "\n\n" + question[action])) {
      void run(
        () => client.request(G.ChangeOwnershipDocument, { organizationId: org, userId: person.id, action }),
        { ADD: "Owner added.", TRANSFER: "Ownership transferred.", REMOVE: "Ownership removed." }[action],
      );
    }
  }
  if (!organization.canManage) {
    return <Alert>Organization management permission is required.</Alert>;
  }
  return (
    <>
      <div className="page-heading">
        <div>
          <h1>Organization</h1>
          <p className="muted">{organization.organizationName}</p>
        </div>
      </div>
      <div className="tabs org-tabs" role="group" aria-label="Organization sections">
        {tabs.map((name) => (
          <button
            key={name}
            disabled={busy}
            aria-pressed={tab === name}
            onClick={() => {
              if (name === tab) {
                return;
              }
              setParams(name === tabs[0] ? {} : { section: sections[tabs.indexOf(name)] });
              setNotice("");
              setError("");
              setEventId("");
              setEventOffset(0);
              setManagerOffset(0);
            }}
          >
            {name}
          </button>
        ))}
      </div>
      {error && <Alert>{error}</Alert>}
      {notice && (
        <p className="success" role="status">
          {notice}
        </p>
      )}
      {tab === tabs[0] && (
        <>
          <section className="panel">
            <h2>Members</h2>
            <p className="small muted">Select a name to see contact details shared with this organization.</p>
            {ownership?.viewerIsOwner && (
              <details className="permission-editor">
                <summary>Organization ownership ({ownership.ownerCount})</summary>
                <p>
                  Owners can add or remove other owners. Keep at least one owner. To add a backup or transfer your role,
                  choose an existing manager below. You can give a member management permissions first.
                </p>
                <p>Confirm changes within ten minutes of signing in. Changes take effect immediately.</p>
              </details>
            )}
            {members.loading ? (
              <Loader />
            ) : members.error ? (
              <LoadError error={members.error} retry={members.refresh} />
            ) : (
              members.data?.members.map((person) => (
                <form
                  className="member-row"
                  key={person.id + person.canManage + person.directOrganizer + person.owner}
                  onSubmit={(e) => permissions(e, person.id)}
                >
                  <SharedContact
                    heading
                    name={person.displayName + (person.id === viewer.id ? " (you)" : "")}
                    target={{ organizationId: org, userId: person.id }}
                  />
                  <small>Member reference · {person.reference}</small>
                  <p className="member-role">
                    {person.owner
                      ? "Organization owner"
                      : person.canManage
                        ? "Organization manager"
                        : person.canOrganize
                          ? "Event organizer"
                          : "Volunteer"}
                    {person.eventGrantCount ? " · " + person.eventGrantCount + " individual event grants" : ""}
                  </p>
                  {ownership?.viewerIsOwner &&
                    person.canManage &&
                    (person.owner ? (
                      ownership.ownerCount > 1 ? (
                        <button type="button" disabled={busy} onClick={() => changeOwnership(person, "REMOVE")}>
                          {person.id === viewer.id ? "Step down as owner" : "Remove ownership"}
                        </button>
                      ) : (
                        <p className="small muted">
                          Sole owner. Add another owner or transfer ownership before stepping down.
                        </p>
                      )
                    ) : (
                      <div className="action-row">
                        <button type="button" disabled={busy} onClick={() => changeOwnership(person, "ADD")}>
                          Add as owner
                        </button>
                        <button type="button" disabled={busy} onClick={() => changeOwnership(person, "TRANSFER")}>
                          Transfer my ownership
                        </button>
                      </div>
                    ))}
                  {!person.owner && (
                    <>
                      <details className="permission-editor">
                        <summary>Edit permissions</summary>
                        <PermissionFields person={person} />
                        <div className="action-row">
                          <button disabled={busy} className="primary">
                            Save permissions
                          </button>
                        </div>
                      </details>
                      <div className="member-remove">
                        <button
                          type="button"
                          className="text-button"
                          disabled={busy}
                          onClick={() => {
                            if (
                              confirm(
                                "Remove " +
                                  person.displayName +
                                  " (" +
                                  person.reference +
                                  ")" +
                                  " from this organization? Separately accepted event invitations and existing registrations remain.",
                              )
                            ) {
                              void run(async () => {
                                await client.request(G.RemoveMemberDocument, {
                                  organizationId: org,
                                  userId: person.id,
                                });
                                if (person.id === viewer.id) {
                                  reload();
                                }
                              }, "Member removed.");
                            }
                          }}
                        >
                          Remove member
                        </button>
                      </div>
                    </>
                  )}
                </form>
              ))
            )}
            <Pager
              offset={memberOffset}
              count={members.data?.members.length ?? 0}
              onChange={setMemberOffset}
              label="members"
            />
          </section>
          <section className="panel">
            <h2>Invite a group</h2>
            <p>
              Share one link or QR code with your mailing list. Anyone with the link, even if forwarded, can sign in and
              join this organization as a volunteer.
            </p>
            {invitations.data && (
              <>
                {current && (
                  <>
                    <p>
                      <strong>{current.status === "AVAILABLE" ? "Current group link" : "Inactive group link"}</strong> ·{" "}
                      {current.expiresAt ? "Expires " + new Date(current.expiresAt).toLocaleString() : "No expiry"}
                    </p>
                    {current.status === "AVAILABLE" && group?.invitation.id === current.id ? (
                      <>
                        <ShareCode
                          key={current.id}
                          organization
                          url={new URL("/invite/" + group.token, window.location.origin).href}
                        />
                        <button onClick={() => setGroup(undefined)}>Dismiss group link</button>
                      </>
                    ) : (
                      <p className="small">
                        {current.status === "AVAILABLE"
                          ? "Use your saved copy or replace the link if you lost it."
                          : "Replace the link to invite more volunteers."}
                      </p>
                    )}
                  </>
                )}
                <div className="invitation-form">
                  {current && <h3>Replacement settings</h3>}
                  <LinkExpiry days={days} onChange={setDays} busy={busy} />
                  <div className="action-row">
                    <button disabled={busy} onClick={() => changeLink(false)}>
                      {current ? "Replace group link" : "Create group link"}
                    </button>
                    {current && (
                      <button disabled={busy} onClick={() => changeLink(true)}>
                        Revoke group link
                      </button>
                    )}
                  </div>
                </div>
              </>
            )}
          </section>
          <section className="panel">
            <h2>Individual invitations</h2>
            {link && (
              <section className="info">
                <h2>Share invitation</h2>
                <p>
                  This single-use link expires in seven days. Share it only with the intended recipient. It is shown
                  once.
                </p>
                <textarea
                  aria-label="Invitation link"
                  value={link}
                  readOnly
                  onFocus={(e) => e.currentTarget.select()}
                />
                <CopyButton value={link} label="Copy invitation link" />
                <button onClick={() => setLink("")}>Dismiss invitation link</button>
              </section>
            )}
            <form className="invitation-form" onSubmit={invite}>
              <h3>Invite to this organization</h3>
              <p>
                Each link adds one member with the permissions you choose. To invite volunteers to an event without
                adding members, open the event and choose <strong>Invite volunteers</strong>.
              </p>
              <label>
                Invitation permissions
                <select value={scope} onChange={(e) => setScope(e.target.value)}>
                  <option value="volunteer">Participate as a volunteer</option>
                  <option value="organize">Create and manage all events</option>
                  <option value="event">Manage one event</option>
                  <option value="manage">Manage organization, members, and events</option>
                </select>
              </label>
              {scope === "event" && (
                <>
                  {events.error && <Alert>{events.error}</Alert>}
                  <label>
                    Event
                    <select
                      value={eventId}
                      onChange={(e) => {
                        setEventId(e.target.value);
                        setManagerOffset(0);
                      }}
                    >
                      <option value="">Choose an event</option>
                      {events.data?.events.items.map((event) => (
                        <option key={event.id} value={event.id}>
                          {event.title} · {dateLabel(event.eventDate)}
                        </option>
                      ))}
                    </select>
                  </label>
                  <Pager
                    offset={eventOffset}
                    count={events.data?.events.items.length ?? 0}
                    onChange={(next) => {
                      setEventId("");
                      setManagerOffset(0);
                      setEventOffset(next);
                    }}
                    label="events"
                  />
                </>
              )}
              <button className="primary" disabled={busy || (scope === "event" && !selected)}>
                Create invitation
              </button>
            </form>
            {invitations.data?.organizationInvitations.length === 0 && (
              <p className="muted">No individual invitations yet.</p>
            )}
            {invitations.loading ? (
              <Loader />
            ) : invitations.error ? (
              <LoadError error={invitations.error} retry={invitations.refresh} />
            ) : (
              invitations.data?.organizationInvitations.map((invitation) => (
                <div className="shift-row invitation-row" key={invitation.id}>
                  <div>
                    <strong>
                      {invitation.canManage
                        ? "Organization management"
                        : invitation.canOrganize
                          ? "All events"
                          : invitation.eventId
                            ? "One event"
                            : "Volunteer"}
                    </strong>
                    <span className="small muted">
                      {invitation.status}
                      {invitation.expiresAt && " · Expires " + new Date(invitation.expiresAt).toLocaleString()}
                    </span>
                  </div>
                  {invitation.status === "AVAILABLE" && (
                    <button
                      disabled={busy}
                      onClick={() =>
                        void run(
                          () =>
                            client.request(G.RevokeInvitationDocument, {
                              organizationId: org,
                              id: invitation.id,
                            }),
                          "Invitation revoked.",
                        )
                      }
                    >
                      Revoke invitation
                    </button>
                  )}
                </div>
              ))
            )}
            <Pager
              offset={inviteOffset}
              count={invitations.data?.organizationInvitations.length ?? 0}
              onChange={setInviteOffset}
              label="invitations"
            />
          </section>
        </>
      )}
      {tab === tabs[1] && (
        <section className="panel">
          <h2>Event access</h2>
          {events.error && <Alert>{events.error}</Alert>}
          {events.loading && <Loader />}
          {events.data && (
            <>
              <p>
                <strong>All events</strong> · {events.data.events.allEvents.join(", ")}
              </p>
              {!events.data.events.items.length && <p>No events yet.</p>}
              {events.data.events.items.map((event) => (
                <div key={event.id} className="shift-row access-row">
                  <div>
                    <Link to={"/events/" + event.id}>{event.title}</Link>
                    <span className="small muted">{dateLabel(event.eventDate)}</span>
                    <span>
                      {event.managers.length
                        ? "Individual grants · " + event.managers.join(", ")
                        : "No individual grants"}
                    </span>
                  </div>
                  <button
                    aria-expanded={eventId === event.id}
                    onClick={() => {
                      setEventId(eventId === event.id ? "" : event.id);
                      setManagerOffset(0);
                    }}
                  >
                    {eventId === event.id ? "Close" : "Manage access"}
                  </button>
                  {eventId === event.id && (
                    <div className="grant-editor">
                      {selected && (
                        <>
                          <h3>{eventLabel}</h3>
                          <form
                            onSubmit={(e) => {
                              e.preventDefault();
                              const data = new FormData(e.currentTarget);
                              void run(
                                () =>
                                  client.request(G.SetEventManagerDocument, {
                                    eventId: selected.id,
                                    userId: String(data.get("user")),
                                    enabled: true,
                                  }),
                                "Event access granted.",
                              );
                            }}
                          >
                            <label>
                              Member to organize this event
                              <select name="user" required>
                                <option value="">Choose a member</option>
                                {members.data?.members
                                  .filter((p) => !p.owner)
                                  .map((p) => (
                                    <option value={p.id} key={p.id}>
                                      {p.displayName} · {p.reference}
                                    </option>
                                  ))}
                              </select>
                            </label>
                            <p className="small muted">
                              This grant applies only to this event. Organization owners already have access.
                            </p>
                            <button disabled={busy}>Grant event access</button>
                          </form>
                          {members.error && <LoadError error={members.error} retry={members.refresh} />}
                          <Pager
                            offset={memberOffset}
                            count={members.data?.members.length ?? 0}
                            onChange={setMemberOffset}
                            label="members"
                          />
                          {managers.loading ? (
                            <Loader />
                          ) : managers.error ? (
                            <LoadError error={managers.error} retry={managers.refresh} />
                          ) : (
                            managers.data?.eventManagers.map((p) => (
                              <div className="shift-row" key={p.id}>
                                <strong>{p.displayName}</strong> · {p.reference}
                                {!p.owner && (
                                  <button
                                    disabled={busy}
                                    onClick={() =>
                                      void run(
                                        () =>
                                          client.request(G.SetEventManagerDocument, {
                                            eventId: selected.id,
                                            userId: p.id,
                                            enabled: false,
                                          }),
                                        "Event grant removed.",
                                      )
                                    }
                                  >
                                    Remove event grant
                                  </button>
                                )}
                              </div>
                            ))
                          )}
                          <p className="small muted">
                            Organization managers and all-event organizers retain their organization-wide access.
                          </p>
                          <Pager
                            offset={managerOffset}
                            count={managers.data?.eventManagers.length ?? 0}
                            onChange={setManagerOffset}
                            label="event grants"
                          />
                        </>
                      )}
                    </div>
                  )}
                </div>
              ))}
            </>
          )}
          <Pager
            offset={eventOffset}
            count={events.data?.events.items.length ?? 0}
            onChange={(next) => {
              setEventId("");
              setManagerOffset(0);
              setEventOffset(next);
            }}
            label="events"
          />
        </section>
      )}
      {tab === tabs[2] && (
        <section className="panel">
          <h2>Access history</h2>
          {audit.loading ? (
            <Loader />
          ) : audit.error ? (
            <LoadError error={audit.error} retry={audit.refresh} />
          ) : (
            audit.data?.organizationAudit.map((entry) => (
              <div className="member-row" key={entry.id}>
                <strong>{entry.action.toLowerCase().replaceAll("_", " ")}</strong>
                {entry.recipientCount != null && <span> · {entry.recipientCount} recipients</span>}
                <p className="small muted">
                  {entry.actorName} · {new Date(entry.createdAt).toLocaleString()}
                </p>
              </div>
            ))
          )}
          <Pager
            offset={auditOffset}
            count={audit.data?.organizationAudit.length ?? 0}
            onChange={setAuditOffset}
            label="history"
          />
        </section>
      )}
    </>
  );
}
