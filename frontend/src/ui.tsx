import { message, errorCode } from "./api";
import {
  createContext,
  useContext,
  useEffect,
  useRef,
  useState,
  type ReactNode,
} from "react";
import * as G from "./generated";
type Viewer = G.ViewerQuery["viewer"];
type Membership = Viewer["memberships"][number];
export const Session = createContext<{
  viewer: Viewer;
  publicDiscoveryEnabled: boolean;
  organization: Membership;
  reload: (organizationId?: string) => void;
} | null>(null);
export function useSession() {
  const session = useContext(Session);
  if (!session) throw new Error("Session unavailable");
  return session;
}

export function Alert({ children }: { children: ReactNode }) {
  return (
    <div className="alert" role="alert">
      {children}
    </div>
  );
}

export function Empty({
  title,
  children,
}: {
  title: string;
  children: ReactNode;
}) {
  return (
    <section className="empty">
      <span className="empty-icon" aria-hidden="true">
        ✦
      </span>
      <h2>{title}</h2>
      <p>{children}</p>
    </section>
  );
}

export function useLoad<T>(loader: () => Promise<T>, deps: unknown[]) {
  const [state, set] = useState<{
    data?: T;
    error?: string;
    code?: string;
    loading: boolean;
  }>({ loading: true });
  const [version, bump] = useState(0);
  useEffect(() => {
    let live = true;
    set({ loading: true });
    loader()
      .then((data) => {
        if (live) set({ data, loading: false });
      })
      .catch((e) => {
        if (live)
          set({ error: message(e), code: errorCode(e), loading: false });
      });
    return () => {
      live = false;
    };
  }, [...deps, version]);
  return {
    ...state,
    refresh: () => {
      set({ loading: true });
      bump((v) => v + 1);
    },
  };
}

export function Loader() {
  return (
    <p className="loading" role="status">
      Loading your workspace…
    </p>
  );
}

export function LoadError({
  error,
  retry,
}: {
  error: string;
  retry: () => void;
}) {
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
  return async function submit<T>(
    key: string,
    send: (requestId: string) => Promise<T>,
  ) {
    const requestId = pending.current.get(key) ?? crypto.randomUUID();
    pending.current.set(key, requestId);
    try {
      const response = await send(requestId);
      pending.current.delete(key);
      return response;
    } catch (error) {
      if (errorCode(error)) pending.current.delete(key);
      throw error;
    }
  };
}

export function passwordError(password: string, minimum: number) {
  if ([...password].length < minimum)
    return `Use at least ${minimum} characters.`;
  if (new TextEncoder().encode(password).length > 72)
    return "That password is too long. Try a shorter one.";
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

export function shiftRange(
  shift: { startsAt: string; endsAt: string },
  zone: string,
) {
  const valid = supportedZone(zone);
  const fmt = new Intl.DateTimeFormat(undefined, {
    timeZone: valid ? zone : "UTC",
    year: "numeric",
    month: "short",
    day: "numeric",
    hour: "numeric",
    minute: "2-digit",
  });
  const text = fmt.formatRange(
    new Date(shift.startsAt),
    new Date(shift.endsAt),
  );
  return valid ? text : text + " UTC (event timezone unavailable)";
}

export function BookingTime({ booked }: { booked: G.BookedFragment }) {
  return (
    <>
      <strong>{booked.jobName}</strong>
      <p>
        {shiftRange(booked, booked.timezone)} · {booked.timezone}
      </p>
      {booked.reconstructed && (
        <small>Schedule reconstructed from earlier records.</small>
      )}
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

export function Badge({ event }: { event: G.EventFieldsFragment }) {
  return (
    <span className={"badge " + (event.signupOpen ? "open" : "closed")}>
      {event.visibility === "HIDDEN"
        ? "Draft"
        : event.signupOpen
          ? "Signup open"
          : "Signup closed"}
    </span>
  );
}
