import { Unsubscribe } from "./pages/MemberInvitations";
import { detachBrowser } from "./pages/PushSettings";
import {
  CalendarDays,
  CheckCheck,
  ChevronDown,
  Compass,
  Mail,
  UsersRound,
  UserRound,
  LogOut,
  Settings2,
  KeyRound,
  Plus,
} from "lucide-react";
import { lazy, Suspense, useEffect, useLayoutEffect, useRef, useState } from "react";
import { Link, NavLink, Navigate, Route, Routes, useNavigate, useLocation, type Location } from "react-router-dom";
import { client, csrf, errorCode } from "./api";
import * as G from "./generated";
import { PERSONAL, Session, useLoad, Loader, Empty, Brand, Alert } from "./ui";
import { EventList } from "./pages/EventList";

import { Registrations } from "./pages/Registrations";

import { Settings } from "./pages/Settings";
import { Login } from "./pages/Login";
import { CreateOrganization } from "./pages/Onboarding";
import { Invite } from "./pages/Invite";

import { Discovery, PublicEventView } from "./pages/Discovery";
const EventInvite = lazy(async () => ({
  default: (await import("./pages/EventAccess")).EventInvite,
}));

import { Account } from "./pages/Account";
const SystemAdministration = lazy(() => import("./pages/SystemAdministration"));
const EventEditor = lazy(async () => ({
  default: (await import("./pages/EventEditor")).EventEditor,
}));
const EventView = lazy(async () => ({
  default: (await import("./pages/EventView")).EventView,
}));
const GuestImport = lazy(async () => ({ default: (await import("./pages/GuestImport")).GuestImport }));
const GuestAccess = lazy(async () => ({
  default: (await import("./pages/Guest")).GuestAccess,
}));
const GuestInvitation = lazy(async () => ({
  default: (await import("./pages/Guest")).GuestInvitation,
}));
const EvaluationPricing = lazy(async () => ({
  default: (await import("./pages/OrganizerBilling")).EvaluationPricing,
}));
const OrganizerBilling = lazy(async () => ({
  default: (await import("./pages/OrganizerBilling")).OrganizerBilling,
}));
const Organization = lazy(async () => ({
  default: (await import("./pages/Organization")).Organization,
}));
export function App() {
  const navigate = useNavigate();
  const location = useLocation() as Location<{ organization?: string } | null>;
  const [reset, setReset] = useState<string | null>(null);
  useEffect(() => {
    if (location.pathname !== "/login") {
      return;
    }
    const token = new URLSearchParams(location.hash.slice(1)).get("reset");
    if (token) {
      setReset(token);
      void navigate("/login", { replace: true });
    }
  }, [location.pathname, location.hash, navigate]);
  const [logoutError, setLogoutError] = useState("");
  const menu = useRef<HTMLDetailsElement>(null);
  useEffect(() => {
    function close(e: Event) {
      if (menu.current && !menu.current.contains(e.target as Node)) {
        menu.current.open = false;
      }
    }
    function escape(e: KeyboardEvent) {
      if (e.key === "Escape" && menu.current?.open) {
        menu.current.open = false;
        menu.current.querySelector("summary")?.focus();
      }
    }
    document.addEventListener("pointerdown", close);
    document.addEventListener("focusin", close);
    document.addEventListener("keydown", escape);
    return () => {
      document.removeEventListener("pointerdown", close);
      document.removeEventListener("focusin", close);
      document.removeEventListener("keydown", escape);
    };
  }, []);
  const [version, bump] = useState(0);
  const [selected, setSelected] = useState("");
  // Links inherit the current workspace. Remember it per history entry for Back and Forward.
  const [workspaces] = useState(() => new Map<string, string>());
  const workspace = location.state?.organization ?? workspaces.get(location.key) ?? selected;
  const [pending, setPending] = useState("");
  const session = useLoad(async () => {
    const config = await client.request(G.AppInfoDocument);
    try {
      const authenticated = await client.request(G.ViewerDocument);
      return {
        ...config,
        viewer: authenticated.viewer,
      };
    } catch (error) {
      if (errorCode(error) !== "UNAUTHENTICATED") {
        throw error;
      }
      return { ...config, viewer: undefined };
    }
  }, [version]);
  const viewer = session.data?.viewer;
  const billingTarget =
    location.pathname === "/organizations/billing" || location.pathname === "/organizations/pricing"
      ? new URLSearchParams(location.search).get("organization")
      : null;
  const billingOrg = billingTarget && billingTarget === viewer?.personalWorkspaceId ? PERSONAL : billingTarget;
  const choices = viewer?.memberships.slice() ?? [];
  if (viewer?.personalHostingEnabled) {
    choices.push({
      organizationId: PERSONAL,
      organizationName: "Personal",
      reference: "",
      canOrganize: true,
      canManage: false,
    });
  }
  const organization = choices.find((m) => m.organizationId === (billingOrg ?? workspace)) ?? choices[0];
  const personal = organization?.organizationId === PERSONAL;
  const currentId = organization?.organizationId;
  const discoveryEnabled = session.data?.appInfo.publicDiscoveryEnabled ?? false;
  useEffect(() => {
    if (menu.current) {
      menu.current.open = false;
    }
    if (session.loading) {
      return;
    }
    // Route data often arrives after the route itself.
    window.scrollTo(0, 0);
    function focusHeading() {
      const heading = document.querySelector("main h1, main .empty h2, main [role=alert]");
      if (!(heading instanceof HTMLElement)) {
        return false;
      }
      document.title = heading.matches("[role=alert]") ? "RallyBoro" : heading.textContent + " · RallyBoro";
      heading.tabIndex = -1;
      if (document.activeElement === document.body || !document.activeElement?.closest("main")) {
        heading.focus({ preventScroll: true });
      }
      return true;
    }
    if (focusHeading()) {
      return;
    }
    document.title = "RallyBoro";
    const observer = new MutationObserver(() => {
      if (focusHeading()) {
        observer.disconnect();
      }
    });
    observer.observe(document.body, { childList: true, subtree: true });
    return () => observer.disconnect();
  }, [location.pathname, session.loading, currentId]);
  useLayoutEffect(() => {
    setPending("");
    if (currentId) {
      workspaces.set(location.key, currentId);
      setSelected(currentId);
    }
  }, [location.key, currentId, workspaces]);
  if (session.loading) {
    return <Loader />;
  }
  const unsubscribe = new URLSearchParams(location.hash.slice(1)).get("unsubscribe");
  if (location.pathname === "/account" && unsubscribe) {
    return <Unsubscribe key={unsubscribe} value={unsubscribe} />;
  }
  const guest = location.pathname === "/guest" || location.pathname.startsWith("/guest-invite/");
  const guestEmail = session.data?.appInfo.guestEmailEnabled ?? false;
  if (
    guest ||
    location.pathname === "/discover" ||
    location.pathname.startsWith("/public/events/") ||
    (discoveryEnabled && !viewer && location.pathname === "/")
  ) {
    return (
      <>
        <header className="masthead">
          <div className="topline">
            <Brand />
            <nav className="action-row" aria-label={guest ? "Guest navigation" : "Public navigation"}>
              {guest ? (
                <Link to="/guest">Guest access</Link>
              ) : (
                discoveryEnabled && <Link to="/discover">Browse events</Link>
              )}
              <Link className="button" to={viewer ? "/" : "/login"}>
                {viewer ? "My workspace" : "Sign in"}
              </Link>
            </nav>
          </div>
        </header>
        <main className="content public-content" id="main" tabIndex={-1}>
          <Suspense fallback={<Loader />}>
            <Routes>
              <Route
                path="/guest-invite/:token"
                element={<GuestInvitation emailEnabled={guestEmail} viewer={viewer} />}
              />
              <Route path="/guest" element={<GuestAccess signedIn={!!viewer} emailEnabled={guestEmail} />} />
              <Route
                path="/public/events/:id"
                element={<PublicEventView viewer={viewer} discoveryEnabled={discoveryEnabled} />}
              />
              <Route
                path="*"
                element={
                  discoveryEnabled ? (
                    <Discovery />
                  ) : (
                    <Empty title="Public discovery is disabled">
                      Open the event or organization invitation shared with you.
                    </Empty>
                  )
                }
              />
            </Routes>
          </Suspense>
        </main>
      </>
    );
  }
  if (reset && viewer) {
    return (
      <main className="login">
        <section className="panel">
          <h1>Reset password</h1>
          <p>Sign out to continue with this reset link.</p>
          {logoutError && <p role="alert">{logoutError}</p>}
          <div className="action-row">
            <button className="primary" onClick={logout}>
              Sign out and continue
            </button>
            <button
              onClick={() => {
                setReset(null);
                void navigate("/");
              }}
            >
              Cancel
            </button>
          </div>
        </section>
      </main>
    );
  }
  if (session.error || !session.data || !viewer) {
    return (
      <>
        {discoveryEnabled && (
          <Link className="public-browse-link" to="/discover">
            Browse public events
          </Link>
        )}
        <Login
          externalMessagingRequired={session.data?.appInfo.externalMessagingRequired ?? false}
          emailEnabled={session.data?.appInfo.emailEnabled ?? false}
          guestEmail={guestEmail}
          resetToken={reset}
          clearReset={() => setReset(null)}
          minimum={session.data?.appInfo.minimumPasswordLength}
          onLogin={() => bump((v) => v + 1)}
          sessionError={session.error}
        />
      </>
    );
  }

  const billingMode = session.data.appInfo.billingMode;
  const canBuy = billingMode === "ENABLED" && organization?.canOrganize;
  const canPreview = billingMode === "EVALUATION" && organization?.canOrganize;
  async function logout() {
    if (document.querySelector('[data-unsaved="true"]') && !confirm("Discard your changes and sign out?")) {
      return;
    }
    setLogoutError("");
    try {
      const token = await csrf();
      const response = await fetch("/auth/logout", {
        method: "POST",
        headers: { [token.headerName]: token.token },
      });
      if (!response.ok) {
        throw new Error();
      }
      void detachBrowser();
      workspaces.clear();
      setSelected("");
      bump((v) => v + 1);
    } catch {
      setLogoutError("We couldn’t sign you out. Check your connection and try again.");
    }
  }
  function acceptedEvent(id: string) {
    void navigate(`/events/${id}`, { replace: true });
    bump((v) => v + 1);
  }
  function joined(id: string) {
    void navigate("/", { replace: true, state: { organization: id } });
    bump((v) => v + 1);
  }
  const content = (
    <div className="workspace">
      <a className="skip" href="#main">
        Skip to content
      </a>
      <header className="masthead">
        <div className="topline">
          <Brand />
          <nav aria-label="Main navigation" className="main-nav">
            {organization && (
              <NavLink to="/" end className={location.pathname.startsWith("/events") ? "active" : undefined}>
                <CalendarDays />
                Events
              </NavLink>
            )}
            <NavLink to="/invited-events" aria-label="Invited events">
              <Mail />
              Invited<span className="wide"> events</span>
            </NavLink>
            <NavLink to="/my-registrations">
              <CheckCheck />
              <span className="wide">My registrations</span>
              <span className="compact">My shifts</span>
            </NavLink>
            {discoveryEnabled && (
              <NavLink to="/discover" aria-label="Browse public events">
                <Compass />
                Browse<span className="wide"> public events</span>
              </NavLink>
            )}
          </nav>
          <details className="account-menu" ref={menu}>
            <summary aria-label="Account">
              <UserRound size={18} />
              <span>Account</span>
              <ChevronDown size={15} />
            </summary>
            <div className="account-panel">
              <strong>{viewer.displayName}</strong>
              {organization && (
                <small>
                  {personal ? (
                    "Personal workspace"
                  ) : (
                    <>
                      {organization.canOrganize ? "Event organizer" : "Volunteer"} · {organization.reference}
                    </>
                  )}
                </small>
              )}
              <Link to="/account">
                <Settings2 />
                Account settings
              </Link>
              {viewer.systemAdministrator && (
                <Link to="/system-administration">
                  <Settings2 />
                  System administration
                </Link>
              )}
              <Link to="/organizations/new">
                <Plus />
                Create organization
              </Link>
              <Link to="/settings">
                <KeyRound />
                API keys &amp; integrations
              </Link>
              <button onClick={logout}>
                <LogOut />
                Sign out
              </button>
              <small>
                On a shared device, also <Link to="/guest">clear your guest link</Link> if you used a private return
                link.
              </small>
            </div>
          </details>
        </div>
        {organization && (
          <div className="organization-bar">
            <div className="organization-switcher">
              <UsersRound size={18} aria-hidden />
              {choices.length > 1 ? (
                <form
                  className="org-switch"
                  onSubmit={(e) => {
                    e.preventDefault();
                    const target = choices.find((m) => m.organizationId === pending);
                    if (!target || target.organizationId === currentId) {
                      return;
                    }
                    setPending("");
                    void navigate(location.pathname === "/organizations" && target.canManage ? "/organizations" : "/", {
                      state: { organization: target.organizationId },
                    });
                  }}
                >
                  <label className="org-label" htmlFor="organization-picker">
                    {viewer.personalHostingEnabled ? "Switch workspace" : "Switch organization"}
                  </label>
                  <select
                    id="organization-picker"
                    className="org-picker"
                    value={pending || currentId}
                    onChange={(e) => setPending(e.target.value)}
                  >
                    {choices.map((m) => (
                      <option key={m.organizationId} value={m.organizationId}>
                        {m.organizationName}
                      </option>
                    ))}
                  </select>
                  <button disabled={!pending || pending === currentId}>Switch</button>
                </form>
              ) : (
                <>
                  <span className="org-label">{personal ? "Workspace" : "Current organization"}</span>
                  <span className="organization-name">{organization.organizationName}</span>
                </>
              )}

              {(canBuy || canPreview) && (
                <NavLink
                  className="billing-link"
                  to={
                    (canBuy ? "/organizations/billing" : "/organizations/pricing") +
                    "?organization=" +
                    organization.organizationId
                  }
                >
                  {canBuy ? "Billing" : "Pricing"}
                </NavLink>
              )}
              {organization.canManage && <NavLink to="/organizations">Manage organization</NavLink>}
            </div>
          </div>
        )}
      </header>
      <main className="content" id="main" tabIndex={-1}>
        {logoutError && <Alert>{logoutError}</Alert>}
        <Suspense fallback={<Loader />}>
          <Routes>
            <Route path="/login" element={<Navigate to="/" replace />} />
            <Route path="/" element={organization ? <EventList /> : <Navigate to="/invited-events" replace />} />
            <Route path="/events" element={organization ? <EventList /> : <Navigate to="/invited-events" replace />} />
            <Route path="/events/:id" element={<EventView />} />
            <Route path="/invited-events" element={<EventList invited />} />
            <Route path="/event-invite/:token" element={<EventInvite onAccepted={acceptedEvent} />} />
            <Route
              path="/settings"
              element={<Settings memberships={viewer.memberships} policy={session.data.appInfo} />}
            />
            <Route path="/account/import" element={<GuestImport key={viewer.id} />} />
            <Route path="/my-registrations" element={<Registrations />} />
            {viewer.systemAdministrator && (
              <Route
                path="/system-administration"
                element={<SystemAdministration viewerId={viewer.id} billingEnabled={billingMode === "ENABLED"} />}
              />
            )}
            <Route
              path="/account"
              element={
                <Account
                  accountId={viewer.id}
                  externalMessagingRequired={session.data.appInfo.externalMessagingRequired}
                  emailEnabled={session.data.appInfo.emailEnabled}
                  minimum={session.data.appInfo.minimumPasswordLength}
                  onChanged={() => bump((v) => v + 1)}
                />
              }
            />
            <Route path="/organizations/new" element={<CreateOrganization onCreated={joined} />} />
            <Route path="/invite/:token" element={<Invite onAccepted={joined} />} />
            {organization && (
              <>
                <Route path="/events/new" element={<EventEditor />} />
                <Route path="/events/:id/edit" element={<EventEditor />} />

                {canPreview && (!billingOrg || billingOrg === organization.organizationId) && (
                  <Route
                    path="/organizations/pricing"
                    element={<EvaluationPricing key={organization.organizationId} />}
                  />
                )}
                {canBuy && (!billingOrg || billingOrg === organization.organizationId) && (
                  <Route
                    path="/organizations/billing"
                    element={<OrganizerBilling key={organization.organizationId} />}
                  />
                )}
                {!personal && (
                  <Route path="/organizations" element={<Organization key={organization.organizationId} />} />
                )}
              </>
            )}
            <Route
              path="*"
              element={
                <Empty title="Page not found">
                  <Link to="/">Return to events</Link>
                </Empty>
              }
            />
          </Routes>
        </Suspense>
      </main>
    </div>
  );
  return organization ? (
    <Session.Provider
      value={{
        viewer,
        organization,
        billingMode,
        templatesEnabled: session.data?.appInfo.templatesEnabled ?? false,
        rsvpsEnabled: session.data?.appInfo.rsvpsEnabled ?? false,
        memberInvitationsEnabled: session.data?.appInfo.memberInvitationsEnabled ?? false,
        managedGuestsEnabled: session.data?.appInfo.managedGuestsEnabled ?? false,
        approvalsEnabled: session.data?.appInfo.approvalsEnabled ?? false,
        waitlistsEnabled: session.data?.appInfo.waitlistsEnabled ?? false,
        publicDiscoveryEnabled: discoveryEnabled,
        reload: (id) => {
          if (id) {
            setSelected(id);
          }
          bump((v) => v + 1);
        },
      }}
    >
      {content}
    </Session.Provider>
  ) : (
    content
  );
}
