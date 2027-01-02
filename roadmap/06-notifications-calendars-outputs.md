---
title: "Phase 6 — Calendars, Web Push and operational outputs"
---

# Phase 6 — Calendars, Web Push and operational outputs

## Outcome

Volunteers can track commitments and see changes on mobile and desktop without granting notification permission. Organizers can use accurate staffing information during an event.

## Current status

Calendar tools, the organizer coverage view and [event printing](../docs/volunteer-signup.md#printing-an-event) are available. The installable web app supports optional Web Push. CSV exports, hours reports and digital attendance are deferred. The existing mail options for identity and recovery are independent of staffing alerts.

## Calendar support already delivered

- A confirmed Yes RSVP adds a whole-event entry to the upcoming calendar alongside any shifts. Reconfirmation restores the same entry after a reschedule. Organizers can include an attendance sheet in the same print job as shifts and supplies.

- Account holders can download one confirmed shift or all upcoming bookings as iCalendar files. They can also subscribe to one private, replaceable and revocable feed covering upcoming bookings across organizations and invited events.
- Guests can download individual bookings, their upcoming bookings or a full authorized date's schedule. Guest bookings are outside the account feed.
- Shift links open Google Calendar and Outlook. Apple Calendar can import the file. See the [calendar API](../docs/api.md#personal-calendars) and [hosting requirements](../docs/running.md#personal-calendar-subscriptions).

One-time imports and provider links create snapshots. Subscriptions depend on client refresh timing and a reachable feed. RallyBoro exports no preset alarms. Volunteers control reminders in their calendar apps. Calendar edits do not change RallyBoro registrations.

## Remaining calendar work

Verify Apple Calendar, Google Calendar and Outlook behavior for time zones, overnight shifts, feed replacement and revocation. Check whether canceled bookings disappear after refresh. Verify that a moved shift leaves the personal feed while awaiting reconfirmation and returns under its original UID once confirmed. Look for duplicate and stale entries. Make refresh limitations clear at signup. Direct provider synchronization and guest subscriptions have no committed scope.

## Opt-in Web Push for significant changes

Calendar apps handle routine reminders. [Phase 4](04-staffing-controls.md) delivers automatic promotion confirmations and independently opted-in cancellation and schedule change mail. Private notice history is available without SMTP. [Web Push](../docs/running.md#web-push-and-installation) uses a separate transactional queue and device preferences. The app manifest and notification worker support installation without offline storage of private data. Push permission never substitutes for a verified mailbox. Member event invitations have separate consent. Other staffing emails and SMS remain deferred. Identity and guest access messages remain independent.

| Change | Web Push behavior |
| --- | --- |
| Event or assigned shift cancelled, rescheduled or moved | Alert affected volunteers |
| Assignment added or removed, approval decided, or waitlisted volunteer promoted | Alert the affected participant once, even if the same action also confirms a registration |
| Supply commitment reduced, released or moved by an organizer | Alert affected contributors |
| Self-signup or withdrawal, waitlist joined, shift approaching, description edited or unrelated shift changed | Send nothing |

Ask for permission on mobile and desktop only when a volunteer opts in. Allow opt-out and remove expired subscriptions. Check recipient access and preferences before delivery, protect subscription details and keep private information off the lock screen. Link back to current status in RallyBoro. Track delivery volume, failures and operating costs.

### Acceptance checks

- A qualifying change alerts only affected, opted-in volunteers. Repeated processing of the same change does not enqueue a second alert. Bound retries and rate-limit delivery.
- An automatic promotion sends one transactional email and, only with separate permission, one push. A review decision alone or a manual promotion sends no email.
- Verify actual delivery and notification clicks on desktop, Android and an iOS Home Screen installation. Confirm that logout and device revocation stop delivery. Keep private guest links out of notifications.
- Declined permission, unsupported devices and delivery failures leave signup and current status accessible. A guest or account holder can check changes without relying on an alert.

## Invitation delivery

For [member event invitations](03-broader-participation.md#member-event-invitations), check sender authority, membership, consent and event eligibility when scheduling and again before sending. Reusable organization links work independently of email delivery.

- Send one standardized message per member per operation. Include only upcoming published occurrences without an existing shift, supply commitment or invitation for that member. Changes can remove dates before delivery.
- Record the sender, event or series, timestamp and recipient count in organization access history. Keep recipient lists private and respect each member’s contact sharing preferences.
- Allow one invitation per member per event occurrence. Suppress duplicates across repeated requests and retries, with no manual resend.
- By default, each member can receive up to five event invitation emails from the same organization in any rolling 24 hours. A series email counts once regardless of how many dates it includes. Transactional emails do not count. There is no organization-wide sending cap.
- Skip queued event invitations after withdrawal of consent, departure from the organization or event cancellation. Unsubscribing affects only that organization’s event invitations.

## Operational outputs

Organizers and authorized event managers can print a complete occurrence from Coverage. One browser print job includes a check-in roster and, when requested, a supply checklist on a new page. Both are selected by default when available. Optional start time, job and shift filters affect only the roster.

The roster groups arrivals by shift start, then job and volunteer name. It distinguishes guests and places awaiting reconfirmation and omits cancellations and queue entries. The checklist tracks expected and received quantities, plus returns for durable items. Both sheets omit contact details and signup answers. Check-in, check-out and supply receipts stay on paper.

Use pilot feedback to prioritize CSV and hours reports. Define permitted fields before export. Contact-sharing consent does not automatically authorize export. Report scheduled time separately from actual attendance. A confirmed booking alone cannot establish hours worked.

## Dependencies

Use phase 3 access controls and revisit calendar behavior as phases 4–5 ship. Neither push delivery nor additional calendar integrations block [prepaid billing](07-prepaid-billing.md).
