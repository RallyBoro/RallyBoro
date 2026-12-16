import { useState } from "react";
import {
  Link,
  NavLink,
  Navigate,
  Route,
  Routes,
  useNavigate,
  useLocation,
} from "react-router-dom";
import { client, csrf, errorCode } from "./api";
import * as G from "./generated";
import { Session, useLoad, Loader, Empty } from "./ui";
import { EventList } from "./pages/EventList";
import { EventView } from "./pages/EventView";
import { Registrations } from "./pages/Registrations";
import { EventEditor } from "./pages/EventEditor";
import { Settings } from "./pages/Settings";
import { Login } from "./pages/Login";
import { CreateOrganization } from "./pages/Onboarding";
import { Invite } from "./pages/Invite";
import { Organization } from "./pages/Organization";
import { Discovery, PublicEventView } from "./pages/Discovery";
import { EventInvite, InvitedEvents } from "./pages/EventAccess";
import { GuestAccess, GuestInvitation } from "./pages/Guest";
import { Account } from "./pages/Account";
export function App() {
  const navigate = useNavigate();
  const location = useLocation();
  const [version, bump] = useState(0);
  const [selected, setSelected] = useState("");
  const session = useLoad(async () => {
    const config = await client.request(G.AppInfoDocument);
    try {
      const authenticated = await client.request(G.ViewerDocument);
      return {
        ...config,
        viewer: authenticated.viewer as G.ViewerQuery["viewer"] | undefined,
      };
    } catch (error) {
      if (errorCode(error) !== "UNAUTHENTICATED") throw error;
      return { ...config, viewer: undefined };
    }
  }, [version]);
  const discoveryEnabled =
    session.data?.appInfo.publicDiscoveryEnabled ?? false;
  if (session.loading) return <Loader />;
  if (
    location.pathname === "/guest" ||
    location.pathname.startsWith("/guest-invite/")
  )
    return (
      <main className="content public-content">
        <header className="onboarding-header">
          <Link className="brand" to="/">
            RallyBoro
          </Link>
          <nav className="action-row" aria-label="Guest navigation">
            <Link className="button" to="/guest">
              Guest access
            </Link>
            <Link
              className="button"
              to={session.data?.viewer ? "/events" : "/login"}
            >
              {session.data?.viewer ? "My workspace" : "Sign in"}
            </Link>
          </nav>
        </header>
        <Routes>
          <Route
            path="/guest-invite/:token"
            element={<GuestInvitation viewer={session.data?.viewer} />}
          />
          <Route path="/guest" element={<GuestAccess />} />
        </Routes>
      </main>
    );

  if (
    location.pathname === "/discover" ||
    location.pathname.startsWith("/public/events/") ||
    (discoveryEnabled && !session.data?.viewer && location.pathname === "/")
  )
    return (
      <main className="content public-content">
        <header className="onboarding-header">
          <Link className="brand" to="/">
            RallyBoro
          </Link>
          <nav className="action-row" aria-label="Public navigation">
            {discoveryEnabled && (
              <Link className="button" to="/discover">
                Browse events
              </Link>
            )}
            <Link
              className="button"
              to={session.data?.viewer ? "/events" : "/login"}
            >
              {session.data?.viewer ? "My workspace" : "Sign in"}
            </Link>
          </nav>
        </header>
        <Routes>
          <Route
            path="/public/events/:id"
            element={
              <PublicEventView
                viewer={session.data?.viewer}
                discoveryEnabled={discoveryEnabled}
              />
            }
          />
          <Route
            path="*"
            element={
              discoveryEnabled ? (
                <Discovery />
              ) : (
                <Empty title="Public discovery is disabled">
                  This deployment uses direct event and organization
                  invitations.
                </Empty>
              )
            }
          />
        </Routes>
      </main>
    );
  if (session.error || !session.data?.viewer)
    return (
      <>
        {discoveryEnabled && (
          <Link className="public-browse-link" to="/discover">
            Browse public events
          </Link>
        )}
        <Login
          minimum={session.data?.appInfo.minimumPasswordLength}
          onLogin={() => bump((v) => v + 1)}
          sessionError={session.error}
        />
      </>
    );
  const viewer = session.data.viewer;
  const organization =
    viewer.memberships.find((m) => m.organizationId === selected) ??
    viewer.memberships[0];
  async function logout() {
    const token = await csrf();
    await fetch("/auth/logout", {
      method: "POST",
      headers: { [token.headerName]: token.token },
    });
    bump((v) => v + 1);
  }
  function acceptedEvent(id: string) {
    navigate(`/events/${id}`, { replace: true });
    bump((v) => v + 1);
  }
  function joined(id: string) {
    setSelected(id);
    navigate("/", { replace: true });
    bump((v) => v + 1);
  }
  if (!organization)
    return (
      <main className="onboarding content">
        <div className="onboarding-header">
          <Link className="brand" to="/">
            RallyBoro
          </Link>
          <div className="action-row">
            {discoveryEnabled && (
              <Link className="button" to="/discover">
                Browse public events
              </Link>
            )}
            <Link className="button" to="/invited-events">
              Invited events
            </Link>
            <Link className="button" to="/my-registrations">
              My registrations
            </Link>
            <Link className="button" to="/account">
              Account
            </Link>
            <button onClick={logout}>Sign out</button>
          </div>
        </div>
        <Routes>
          <Route path="/events/:id" element={<EventView />} />
          <Route path="/invited-events" element={<InvitedEvents />} />
          <Route
            path="/event-invite/:token"
            element={<EventInvite onAccepted={acceptedEvent} />}
          />
          <Route path="/my-registrations" element={<Registrations />} />
          <Route
            path="/invite/:token"
            element={<Invite onAccepted={joined} />}
          />
          <Route
            path="/account"
            element={
              <Account
                minimum={session.data.appInfo.minimumPasswordLength}
                onChanged={() => bump((v) => v + 1)}
              />
            }
          />
          <Route
            path="*"
            element={
              <>
                <CreateOrganization onCreated={joined} />
                <p className="muted">
                  To join an existing organization, open the invitation link
                  shared with you.
                </p>
              </>
            }
          />
        </Routes>
      </main>
    );
  return (
    <Session.Provider
      value={{
        viewer,
        publicDiscoveryEnabled: discoveryEnabled,
        organization,
        reload: (id) => {
          if (id) setSelected(id);
          bump((v) => v + 1);
        },
      }}
    >
      <div className="workspace">
        <aside className="sidebar">
          <Link className="brand" to="/">
            RallyBoro
          </Link>
          {viewer.memberships.length > 1 ? (
            <label className="org-picker">
              Organization
              <select
                aria-label="Organization"
                value={organization.organizationId}
                onChange={(e) => {
                  setSelected(e.target.value);
                  navigate("/");
                }}
              >
                {viewer.memberships.map((m) => (
                  <option key={m.organizationId} value={m.organizationId}>
                    {m.organizationName}
                  </option>
                ))}
              </select>
            </label>
          ) : (
            <p className="organization-name">{organization.organizationName}</p>
          )}
          <nav aria-label="Main navigation">
            <NavLink to="/" end>
              <span aria-hidden="true">▦</span> Events
            </NavLink>
            {discoveryEnabled && (
              <NavLink to="/discover">Browse public events</NavLink>
            )}
            <NavLink to="/invited-events">Invited events</NavLink>
            <NavLink to="/my-registrations">
              <span aria-hidden="true">✓</span> My registrations
            </NavLink>
            {organization.canManage && (
              <NavLink to="/organizations">Organization</NavLink>
            )}
          </nav>
          <details className="account-menu">
            <summary>Account</summary>
            <div className="account-panel">
              <strong>{viewer.displayName}</strong>
              <small>Member reference · {organization.reference}</small>
              <small>
                {organization.canOrganize ? "Event organizer" : "Volunteer"}
              </small>
              <Link
                to="/organizations/new"
                onClick={(e) =>
                  e.currentTarget.closest("details")?.removeAttribute("open")
                }
              >
                Create organization
              </Link>
              <Link
                to="/account"
                onClick={(e) =>
                  e.currentTarget.closest("details")?.removeAttribute("open")
                }
              >
                Account settings
              </Link>
              <Link
                to="/settings"
                onClick={(e) =>
                  e.currentTarget.closest("details")?.removeAttribute("open")
                }
              >
                Agent access
              </Link>
              <button onClick={logout}>Sign out</button>
            </div>
          </details>
        </aside>
        <main className="content">
          <Routes>
            <Route path="/login" element={<Navigate to="/" replace />} />
            <Route path="/" element={<EventList />} />
            <Route path="/events" element={<EventList />} />
            <Route path="/events/new" element={<EventEditor />} />
            <Route path="/events/:id" element={<EventView />} />
            <Route path="/invited-events" element={<InvitedEvents />} />
            <Route
              path="/event-invite/:token"
              element={<EventInvite onAccepted={acceptedEvent} />}
            />
            <Route path="/events/:id/edit" element={<EventEditor />} />
            <Route path="/my-registrations" element={<Registrations />} />
            <Route path="/settings" element={<Settings />} />
            <Route
              path="/account"
              element={
                <Account
                  minimum={session.data.appInfo.minimumPasswordLength}
                  onChanged={() => bump((v) => v + 1)}
                />
              }
            />
            <Route
              path="/organizations"
              element={<Organization key={organization.organizationId} />}
            />
            <Route
              path="/organizations/new"
              element={<CreateOrganization onCreated={joined} />}
            />
            <Route
              path="/invite/:token"
              element={<Invite onAccepted={joined} />}
            />
            <Route
              path="*"
              element={
                <Empty title="Page not found">
                  <Link to="/">Return to events</Link>
                </Empty>
              }
            />
          </Routes>
        </main>
      </div>
    </Session.Provider>
  );
}
