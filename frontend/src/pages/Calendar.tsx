import { useState } from "react";
import { CalendarDays } from "lucide-react";
import { client, message } from "../api";
import { Alert, CopyButton, Loader, LoadError, useLoad } from "../ui";
import * as G from "../generated";

export function CalendarDownload({
  id,
  guestKey,
  eventId,
}: {
  id?: string;
  guestKey?: string;
  eventId?: string;
}) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  async function download() {
    setError("");
    setBusy(true);
    try {
      const text =
        guestKey && eventId
          ? (
              await client.request(G.GuestEventCalendarDocument, {
                key: guestKey,
                eventId,
              })
            ).guestEventCalendar
          : guestKey
            ? (
                await client.request(G.GuestCalendarDocument, {
                  key: guestKey,
                  id,
                })
              ).guestCalendar
            : (await client.request(G.PersonalCalendarDocument, { id }))
                .personalCalendar;
      const link = document.createElement("a");
      link.download = eventId
        ? "rallyboro-event.ics"
        : id
          ? "rallyboro-shift.ics"
          : "rallyboro-shifts.ics";
      link.href = URL.createObjectURL(
        new Blob([text], { type: "text/calendar;charset=utf-8" }),
      );
      document.body.append(link);
      link.click();
      link.remove();
      setTimeout(() => URL.revokeObjectURL(link.href), 30000);
    } catch (e) {
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  return (
    <>
      <button type="button" disabled={busy} onClick={download}>
        <CalendarDays size={16} aria-hidden />{" "}
        {busy
          ? "Preparing…"
          : id
            ? "Download shift (.ics)"
            : eventId
              ? "Full event schedule (.ics)"
              : guestKey
                ? "My shifts (.ics)"
                : "Download upcoming shifts (.ics)"}
      </button>
      {error && <Alert>{error}</Alert>}
    </>
  );
}

export function ShiftCalendar({
  id,
  guestKey,
  title,
  location,
  shift,
}: {
  id: string;
  guestKey?: string;
  title: string;
  location: string;
  shift: { startsAt: string; endsAt: string };
}) {
  const start = new Date(shift.startsAt).toISOString();
  const end = new Date(shift.endsAt).toISOString();
  const compact = (time: string) =>
    time.replace(/[-:]/g, "").replace(/\.\d{3}/, "");
  const google = new URLSearchParams({
    action: "TEMPLATE",
    text: title,
    location,
    dates: compact(start) + "/" + compact(end),
  });
  const outlook = new URLSearchParams({
    path: "/calendar/action/compose",
    rru: "addevent",
    subject: title,
    location,
    startdt: start,
    enddt: end,
  });
  return (
    <details className="shift-calendar">
      <summary>Add to calendar</summary>
      <div className="calendar-options">
        <a
          target="_blank"
          rel="noreferrer"
          href={"https://calendar.google.com/calendar/render?" + google}
        >
          Google Calendar
        </a>
        <a
          target="_blank"
          rel="noreferrer"
          href={
            "https://outlook.live.com/calendar/0/deeplink/compose?" + outlook
          }
        >
          Outlook
        </a>
        <CalendarDownload id={id} guestKey={guestKey} />
        <small>
          Use the file for Apple Calendar. Opening a provider shares the shift
          title, time and location with it.
        </small>
      </div>
    </details>
  );
}

export function CalendarTools() {
  const [open, setOpen] = useState(false);
  return (
    <details
      className="panel calendar-tools"
      onToggle={(e) => setOpen(e.currentTarget.open)}
    >
      <summary>Calendar export &amp; subscription</summary>
      {open && <CalendarSettings />}
    </details>
  );
}

function CalendarSettings() {
  const load = useLoad(() => client.request(G.CalendarStatusDocument), []);
  const id = load.data?.calendarSubscriptionId;
  const [url, setUrl] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  async function update(revoke: boolean) {
    if (
      id &&
      !confirm(
        (revoke ? "Revoke" : "Replace") +
          " your calendar link? Calendars using it will stop receiving updates.",
      )
    )
      return;
    setBusy(true);
    setError("");
    setNotice("");
    setUrl("");
    try {
      if (revoke && id) {
        await client.request(G.RevokeCalendarDocument, { id });
        setNotice(
          "Calendar link revoked. Previously saved entries may remain in calendar apps.",
        );
      } else {
        const result = await client.request(G.SubscribeCalendarDocument, {
          id,
        });
        setUrl(
          new URL(
            "/calendar/" + result.subscribeCalendar + ".ics",
            window.location.origin,
          ).href,
        );
      }
    } catch (e) {
      setError(message(e));
    } finally {
      load.refresh();
      setBusy(false);
    }
  }
  return (
    <>
      <p>
        Downloads and subscriptions include your upcoming confirmed shifts
        across all organizations and invited events. Guest bookings are
        separate.
      </p>
      <CalendarDownload />
      <h2>Subscribe for updates</h2>
      <p>
        Anyone with this private link can see your upcoming shifts and
        locations, including private events. Your calendar app decides how often
        to refresh.
      </p>
      {url && (
        <div>
          <p role="status">
            Copy this link now. It’s shown only once. Add it by URL in Google
            Calendar, Apple Calendar or Outlook.
          </p>
          <label>
            Private calendar link
            <textarea
              readOnly
              rows={3}
              value={url}
              onFocus={(e) => e.currentTarget.select()}
            />
          </label>
          <CopyButton value={url} />
        </div>
      )}
      {error && <Alert>{error}</Alert>}
      {notice && <p role="status">{notice}</p>}
      {load.loading ? (
        <Loader />
      ) : load.error ? (
        <LoadError error={load.error} retry={load.refresh} />
      ) : (
        <>
          {id && !url && (
            <p>
              A subscription link is active. Replace it if you need a new copy.
            </p>
          )}
          <div className="action-row">
            <button disabled={busy} onClick={() => update(false)}>
              {id ? "Replace link" : "Create private link"}
            </button>
            {id && (
              <button disabled={busy} onClick={() => update(true)}>
                Revoke link
              </button>
            )}
          </div>
        </>
      )}
    </>
  );
}
