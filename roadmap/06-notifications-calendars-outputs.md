---
title: "Phase 6 — Calendars, Web Push and operational outputs"
---

# Phase 6 — Calendars, Web Push and operational outputs

## Outcome

Volunteers can track commitments and see changes on mobile and desktop without granting notification permission. Organizers can use accurate staffing information during an event.

## Current status

Calendar tools and the organizer coverage view are available. Printable check-in sheets, CSV exports, hours reports and Web Push remain planned. The existing mail options for identity and recovery are independent of staffing alerts.

## Calendar support already delivered

- Account holders can download one confirmed shift or all upcoming bookings as iCalendar files. They can also subscribe to one private, replaceable and revocable feed covering upcoming bookings across organizations and invited events.
- Guests can download individual bookings, their upcoming bookings or a full authorized date's schedule. Guest bookings are outside the account feed.
- Shift links open Google Calendar and Outlook. Apple Calendar can import the file. See the [calendar API](../docs/api.md#personal-calendars) and [hosting requirements](../docs/running.md#personal-calendar-subscriptions).

One-time imports and provider links create snapshots. Subscriptions depend on client refresh timing and a reachable feed. RallyBoro exports no preset alarms. Volunteers control reminders in their calendar apps. Calendar edits do not change RallyBoro registrations.

## Remaining calendar work

Verify Apple Calendar, Google Calendar and Outlook behavior for time zones, overnight shifts, feed replacement and revocation. Check whether canceled bookings disappear after refresh. Repeat for rescheduled commitments when phase 4 supports keeping them through a move. Look for duplicate and stale entries. Make refresh limitations clear at signup. Direct provider synchronization and guest subscriptions have no committed scope.

## Opt-in Web Push for significant changes

Calendar apps handle routine reminders. RallyBoro sends no scheduled shift reminders or organizer-written broadcasts. Defer SMS and email event alerts indefinitely. Existing verification, guest access and recovery emails remain separate.

| Change | Web Push behavior |
| --- | --- |
| Event or assigned shift cancelled, rescheduled or moved | Alert affected volunteers |
| Assignment added or removed, approval decided, or waitlist place offered | Alert the affected participant |
| Shift approaching, description edited or unrelated shift changed | Send nothing |

Ask for permission on mobile and desktop only when a volunteer opts in. Allow opt-out and remove expired subscriptions. Check recipient access and preferences before delivery, protect subscription details and keep private information off the lock screen. Link back to current status in RallyBoro. Track delivery volume, failures and operating costs.

### Acceptance checks

- A qualifying change alerts only affected, opted-in volunteers. Repeated processing of the same change does not enqueue a second alert. Bound retries and rate-limit delivery.
- Routine reminders, unrelated edits and organizer-authored messages never trigger push.
- Declined permission, unsupported devices and delivery failures leave signup and current status accessible. A guest or account holder can check changes without relying on an alert.

## Operational outputs

Organizers can already review assignments and open places in Coverage. The proposed first output is a printable roster for one event date, grouped by job and shift, with space for manual check-in. Verify the roster against current assignments, including guest bookings, cancellations and overnight shifts. Restrict it to authorized event managers.

Use pilot feedback to prioritize CSV and hours reports. Define permitted fields before export. Contact-sharing consent does not automatically authorize export. Report scheduled time separately from actual attendance. A confirmed booking alone cannot establish hours worked.

## Dependencies

Use phase 3 access controls and revisit calendar behavior as phases 4–5 ship. Neither push delivery nor additional calendar integrations block [prepaid billing](07-prepaid-billing.md).
