---
title: "Phase 4 \u2014 Staffing controls"
---

# Phase 4 — Staffing controls

## Outcome

Organizers can handle restricted roles, excess demand, and changes without misleading volunteers or overfilling shifts.

## Existing safeguards

Signup and assignment already enforce access, capacity and overlap rules. Authorized cancellation releases a place. Organizers can edit live schedules within limits. A shift cannot move with confirmed registrations or shrink below its confirmed count. Resolve confirmed shifts and supply commitments before moving an event. Once a published event starts, its interval stays locked.

[Informational questions](05-templates-and-series.md#supply-signups-and-qualification-questions) collect optional answers. They do not decide eligibility or reserve capacity. Keep ordinary signup unchanged for shifts without review.

## Delivered

[PR #64](https://github.com/RallyBoro/RallyBoro/pull/64) delivered the [unified queue](../docs/volunteer-signup.md#shift-approvals-and-waitlists), independent deployment switches, job defaults, shift overrides, application review, withdrawal and manual promotion with agreement. Automatic promotion requires per-shift consent, a verified mailbox and the configured notice period. It queues a confirmation in the registration transaction.

[Organizer cancellation](../docs/volunteer-signup.md#organizer-cancellations) covers one shift or selected occurrences, impact preview, permanent history, opt-in email and [eligible credit returns](../docs/billing.md#from-draft-to-published-event). Publication is one-way. Draft deletion and temporary signup closure remain separate actions.

## Next decisions

Define how volunteers reconfirm rescheduled shifts and supply commitments. Then address reassignment and reductions below confirmed capacity. Keep existing safeguards until the replacement workflow is ready.

## Completion evidence

- Exercise all four combinations with available and full shifts. With both features off, existing immediate signup still works and unavailable controls are absent. Direct API calls cannot bypass disabled features.
- Test job inheritance, overrides and review policy changes. Enabling approval preserves existing assignments. Removing the requirement leaves outstanding applications for manual resolution. Block deletion while applications remain pending and stop review when the event begins.
- Race approvals, direct assignment and promotions for the last place. Verify one confirmed registration, accurate counts and no duplicate entries after retries. Approval at capacity results in a waitlisted participant when enabled, otherwise a pending request.
- Allow overlapping requests. Skip conflicting, unapproved and opted-out entries during automatic promotion without resetting their priority. Verify that an earlier applicant approved later retains their original timestamp. Exercise withdrawal and reapplication after decline.
- Verify reviewer scope, self-approval and direct assignment. Deny an unrelated manager or administrator. Check privacy, guest access and status on mobile and desktop. Only confirmed bookings enter personal calendars.
- Check the exact cutoff and either side, including overnight shifts. Test preference changes, missing or unverified addresses and disabled mail. Manual promotion always requires confirmation of agreement.
- Force a transaction rollback and verify no email is queued. Replay the same promotion and verify one request. Exercise transient retries and permanent failure reporting without losing the confirmed assignment or exposing contact information.

- Verify cancellation across a mixed series, stale previews and retries. Preserve completed work and unselected dates. Check that no promotion is queued and only opted-in committed participants qualify for email.

## Remaining design work

Define retention for decisions and answers, handling of existing entries when a deployment disables a feature, and how schedule changes affect prior consent. Keep these separate from the agreed review and promotion rules.

## Dependency

Use [phase 3](03-broader-participation.md) identities and guest access, [phase 5](05-templates-and-series.md) questions and the existing staffing checks. [Phase 6](06-notifications-calendars-outputs.md) can add independent Web Push delivery later. No processor configuration is required.
