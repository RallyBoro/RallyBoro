import { CalendarDays, Copy, Flag } from "lucide-react";
import { Link, useLocation, useNavigate, type Location } from "react-router-dom";
import { message, errorCode } from "./api";
import { useCallback, createContext, useContext, useEffect, useRef, useState, type ReactNode } from "react";
import type * as G from "./generated";
type Viewer = G.ViewerQuery["viewer"];
type Membership = Viewer["memberships"][number];
// Stable selection before and after the first personal event materializes the workspace.
export const PERSONAL = "personal";
export const Session = createContext<{
  viewer: Viewer;
  billingMode: G.BillingMode;
  templatesEnabled: boolean;
  rsvpsEnabled: boolean;
  memberInvitationsEnabled: boolean;
  managedGuestsEnabled: boolean;
  approvalsEnabled: boolean;
  waitlistsEnabled: boolean;
  publicDiscoveryEnabled: boolean;
  organization: Membership;
  reload: (organizationId?: string) => void;
} | null>(null);
export function useSession() {
  const session = useContext(Session);
  if (!session) {
    throw new Error("Session unavailable");
  }
  return session;
}

// Only pop a known in-app visit. Bookmarks and new tabs have no return marker.
export function BackLink({ to, children, state }: { to: string; children: ReactNode; state?: unknown }) {
  const navigate = useNavigate();
  const location = useLocation() as Location<{ previous?: string } | null>;
  return (
    <Link
      className="back"
      to={to}
      replace
      state={state}
      onClick={(e) => {
        if (location.state?.previous === to && e.button === 0 && !e.ctrlKey && !e.metaKey && !e.shiftKey && !e.altKey) {
          e.preventDefault();
          void navigate(-1);
        }
      }}
    >
      {children}
    </Link>
  );
}

export function Alert({ children }: { children: ReactNode }) {
  return (
    <div className="alert" role="alert">
      {children}
    </div>
  );
}

// Only mount for an explicit user action. Background refreshes must leave focus alone.
export function ActionResult({ notice, error }: { notice: string; error: string }) {
  const result = useRef<HTMLParagraphElement>(null);
  useEffect(() => {
    result.current?.focus();
  }, [notice, error]);
  if (!notice && !error) {
    return null;
  }
  return (
    <p ref={result} tabIndex={-1} className={error ? "alert" : "success"} role={error ? "alert" : "status"}>
      {error || notice}
    </p>
  );
}

export function Empty({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section className="empty">
      <span className="empty-icon" aria-hidden="true">
        <CalendarDays size={34} />
      </span>
      <h2>{title}</h2>
      <p>{children}</p>
    </section>
  );
}

export function useLoad<T>(loader: () => Promise<T>, deps: unknown[], keepPrevious = false, autoRefresh = false) {
  const [state, set] = useState<{
    data?: T;
    error?: string;
    code?: string;
    loading: boolean;
    refreshing?: boolean;
  }>({ loading: true });
  const [version, bump] = useState(0);
  const lastDeps = useRef(deps);
  // Callers supply the request key. Inline loaders and the key array itself change on every render.
  /* oxlint-disable react-hooks/exhaustive-deps */
  useEffect(() => {
    let live = true;
    const canRetain = keepPrevious && deps.every((d, i) => Object.is(d, lastDeps.current[i]));
    lastDeps.current = deps;
    set((current) => (canRetain && current.data ? { ...current, refreshing: true } : { loading: true }));
    loader()
      .then((data) => {
        if (live) {
          set({ data, loading: false });
        }
      })
      .catch((e) => {
        if (live) {
          set({ error: message(e), code: errorCode(e), loading: false });
        }
      });
    return () => {
      live = false;
    };
  }, [...deps, version]);
  /* oxlint-enable react-hooks/exhaustive-deps */
  useEffect(() => {
    if (!autoRefresh || state.loading || state.refreshing || state.error) {
      return;
    }
    const update = () => {
      if (document.visibilityState === "visible") {
        bump((v) => v + 1);
      }
    };
    const timer = setInterval(update, 15000);
    document.addEventListener("visibilitychange", update);
    return () => {
      clearInterval(timer);
      document.removeEventListener("visibilitychange", update);
    };
  }, [autoRefresh, state]);
  const refresh = useCallback(() => {
    if (!keepPrevious) {
      set({ loading: true });
    }
    bump((v) => v + 1);
  }, [keepPrevious]);
  return { ...state, refresh };
}

export function Loader() {
  return (
    <p className="loading" role="status">
      Loading your workspace…
    </p>
  );
}

export function LoadError({ error, retry }: { error: string; retry: () => void }) {
  return (
    <>
      <Alert>{error}</Alert>
      <button onClick={retry}>Try again</button>
    </>
  );
}

// Retain the request ID across uncertain responses until a definitive result arrives.
export function useBookingRequests() {
  const pending = useRef(new Map<string, string>());
  return async function submit<T>(key: string, send: (requestId: string) => Promise<T>) {
    const requestId = pending.current.get(key) ?? crypto.randomUUID();
    pending.current.set(key, requestId);
    try {
      const response = await send(requestId);
      pending.current.delete(key);
      return response;
    } catch (error) {
      if (errorCode(error)) {
        pending.current.delete(key);
      }
      throw error;
    }
  };
}

export function passwordError(password: string, minimum: number) {
  if (Array.from(password).length < minimum) {
    return `Use at least ${minimum} characters.`;
  }
  if (new TextEncoder().encode(password).length > 72) {
    return "That password is too long. Try a shorter one.";
  }
  return "";
}

export function supportedZone(zone: string) {
  try {
    new Intl.DateTimeFormat(undefined, { timeZone: zone });
    return true;
  } catch {
    return false;
  }
}

export function shiftRange(shift: { startsAt: string; endsAt: string }, zone: string) {
  const valid = supportedZone(zone);
  const fmt = new Intl.DateTimeFormat(undefined, {
    timeZone: valid ? zone : "UTC",
    year: "numeric",
    month: "short",
    day: "numeric",
    hour: "numeric",
    minute: "2-digit",
  });
  const text = fmt.formatRange(new Date(shift.startsAt), new Date(shift.endsAt));
  return valid ? text : text + " UTC (event timezone unavailable)";
}

export function BookingTime({ booked }: { booked: G.BookedFragment }) {
  return (
    <>
      <strong>{booked.jobName}</strong>
      <p>
        {shiftRange(booked, booked.timezone)} · {booked.timezone}
      </p>
    </>
  );
}

export function dateLabel(date: string) {
  return new Intl.DateTimeFormat(undefined, {
    weekday: "short",
    month: "short",
    day: "numeric",
    year: "numeric",
    timeZone: "UTC",
  }).format(new Date(date + "T12:00:00Z"));
}

export function useNow() {
  const [now, setNow] = useState(Date.now);
  useEffect(() => {
    const tick = () => setNow(Date.now());
    const interval = setInterval(tick, 15000);
    document.addEventListener("visibilitychange", tick);
    return () => {
      clearInterval(interval);
      document.removeEventListener("visibilitychange", tick);
    };
  }, []);
  return now;
}

export function today(timezone: string, now = Date.now()) {
  const parts = new Intl.DateTimeFormat("en", {
    timeZone: supportedZone(timezone) ? timezone : "UTC",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).formatToParts(now);
  return ["year", "month", "day"].map((type) => parts.find((p) => p.type === type)?.value).join("-");
}

export function shiftOpen(shift: { endsAt: string; cancelled?: boolean }, now: number) {
  return !shift.cancelled && Date.parse(shift.endsAt) > now;
}

type Schedule = Pick<G.EventFieldsFragment, "signupOpen" | "jobs" | "eventDate" | "timezone"> & {
  cancelled?: boolean;
  visibility?: string;
  endsAt?: string;
  firstPublishedAt?: string | null;
};
export function availability(event: Schedule, now: number) {
  const shifts = event.jobs.flatMap((job) => job.shifts);
  const active = shifts.filter((s) => shiftOpen(s, now));
  const openings = active.reduce((n, s) => n + s.remaining, 0);
  const ended = event.endsAt ? Date.parse(event.endsAt) <= now : shifts.length > 0 && !active.length;
  const label = event.cancelled
    ? "Cancelled"
    : event.visibility === "HIDDEN"
      ? "Draft"
      : ended
        ? "Ended"
        : !event.signupOpen
          ? "Signup closed"
          : shifts.length && !openings
            ? "Full"
            : "Signup open";
  return { label, openings, active, shifts, open: label === "Signup open" };
}

export function Badge({ event, now = Date.now() }: { event: Schedule; now?: number }) {
  const { label, open } = availability(event, now);
  return <span className={"badge " + (open ? "open" : "closed")}>{label}</span>;
}

export function Brand() {
  return (
    <Link className="brand" to="/">
      <span>
        <Flag size={22} strokeWidth={2.3} fill="currentColor" aria-hidden />
      </span>
      RallyBoro
    </Link>
  );
}

export function CopyButton({
  value,
  label = "Copy link",
  onCopied,
}: {
  value: string;
  label?: string;
  onCopied?: () => void;
}) {
  const [feedback, setFeedback] = useState("");
  useEffect(() => setFeedback(""), [value]);
  return (
    <div className="copy-action">
      <button
        type="button"
        onClick={async () => {
          try {
            await navigator.clipboard.writeText(value);
            setFeedback("Copied.");
            onCopied?.();
          } catch {
            setFeedback("Select the text above and copy it manually.");
          }
        }}
      >
        <Copy size={16} aria-hidden />
        {label}
      </button>
      {feedback && <span role="status">{feedback}</span>}
    </div>
  );
}

export function count(n: number, label: string) {
  return n + " " + label + (n === 1 ? "" : "s");
}
