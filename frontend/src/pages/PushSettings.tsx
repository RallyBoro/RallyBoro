import { useState } from "react";
import { client, message } from "../api";
import { Alert, useLoad } from "../ui";
import * as G from "../generated";

function scope(guest: boolean) {
  return guest ? "/guest" : "/";
}

async function current(guest: boolean) {
  if (!("serviceWorker" in navigator) || !("PushManager" in window)) {
    return null;
  }
  const registration = await navigator.serviceWorker.getRegistration(scope(guest));
  // A guest tab also matches the account worker at the origin root.
  if (!registration || new URL(registration.scope).pathname !== scope(guest)) {
    return null;
  }
  return registration.pushManager.getSubscription();
}

export async function detachBrowser(returnKey?: string) {
  try {
    const subscription = await current(!!returnKey);
    if (subscription && returnKey) {
      await Promise.allSettled([
        client.request(G.UnsubscribePushDocument, { returnKey, endpoint: subscription.endpoint, all: false }),
        subscription.unsubscribe(),
      ]);
    } else {
      await subscription?.unsubscribe();
    }
  } catch {
    // Account sign-out also removes the server-side subscription by foreign key.
  }
}

async function subscribe(publicKey: string, guest: boolean) {
  const permission = await Notification.requestPermission();
  if (permission !== "granted") {
    throw new Error("Notifications were not enabled. Your commitments are unchanged.");
  }
  const registration = await navigator.serviceWorker.register("/push-worker.js", { scope: scope(guest) });
  if (!registration.active) {
    const worker = registration.installing ?? registration.waiting;
    if (!worker) {
      throw new Error("Notifications could not start. Please try again.");
    }
    await new Promise<void>((resolve, reject) => {
      const check = () => {
        if (worker.state === "activated") {
          resolve();
        }
        if (worker.state === "redundant") {
          reject(new Error("Notifications could not start. Please try again."));
        }
      };
      worker.addEventListener("statechange", check);
      check();
    });
  }
  const bytes = Uint8Array.from(atob(publicKey.replaceAll("-", "+").replaceAll("_", "/")), (c) => c.charCodeAt(0));
  const existing = await registration.pushManager.getSubscription();
  if (existing) {
    await existing.unsubscribe();
  }
  return registration.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: bytes });
}

export function PushSettings({ returnKey, offer = false }: { returnKey?: string; offer?: boolean }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const guest = !!returnKey;
  const load = useLoad(async () => {
    const subscription = await current(guest).catch(() => null);
    const endpoint = subscription?.endpoint ?? null;
    const { pushSettings } = await client.request(G.PushSettingsDocument, { returnKey, endpoint });
    return { ...pushSettings, endpoint };
  }, [returnKey]);
  const settings = load.data;
  if (!settings?.publicKey || (offer && settings.subscribed)) {
    return null;
  }
  const { publicKey, subscribed, devices, endpoint } = settings;
  const ios =
    /iPad|iPhone|iPod/.test(navigator.userAgent) || (navigator.platform === "MacIntel" && navigator.maxTouchPoints > 1);
  const install = ios && !window.matchMedia("(display-mode: standalone)").matches;
  const supported =
    window.isSecureContext && "Notification" in window && "serviceWorker" in navigator && "PushManager" in window;
  async function change(action: "enable" | "disable" | "all") {
    setBusy(true);
    setError("");
    setNotice("");
    try {
      if (action === "enable") {
        const device = await subscribe(publicKey, guest);
        try {
          await client.request(G.SubscribePushDocument, { returnKey, endpoint: device.endpoint });
        } catch (e) {
          await device.unsubscribe();
          throw e;
        }
        setNotice("Notifications enabled on this device.");
      } else {
        await client.request(G.UnsubscribePushDocument, { returnKey, endpoint, all: action === "all" });
        if (subscribed) {
          await current(guest)
            .then((subscription) => subscription?.unsubscribe())
            .catch(() => undefined);
        }
        setNotice(
          action === "all" ? "Notifications disabled on all devices." : "Notifications disabled on this device.",
        );
      }
      load.refresh();
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  return (
    <section className="panel" aria-label="Schedule notifications">
      <h2>Schedule notifications</h2>
      <p>Get important changes to your volunteer commitments on this device. Your calendar handles reminders.</p>
      {guest && (
        <p className="small muted">Applies to this guest link. Keep your private link to reopen your schedule.</p>
      )}
      {install ? (
        <p>
          In Safari, tap Share, choose Add to Home Screen, then open RallyBoro from your Home Screen to enable
          notifications.
        </p>
      ) : !supported ? (
        <p>This browser doesn’t support notifications here.</p>
      ) : Notification.permission === "denied" ? (
        <p>Notifications are blocked. Allow them in your browser settings to enable alerts.</p>
      ) : null}
      <div className="action-row">
        {subscribed ? (
          <button disabled={busy} onClick={() => void change("disable")}>
            Disable on this device
          </button>
        ) : (
          supported &&
          !install &&
          Notification.permission !== "denied" && (
            <button disabled={busy} onClick={() => void change("enable")}>
              Enable notifications
            </button>
          )
        )}
        {devices > 0 && !offer && (
          <button disabled={busy} onClick={() => void change("all")}>
            Disable on all devices ({devices})
          </button>
        )}
      </div>
      {notice && <p role="status">{notice}</p>}
      {error && <Alert>{error}</Alert>}
    </section>
  );
}
