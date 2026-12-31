---
title: "Phase 4 \u2014 Staffing controls"
---

# Phase 4 — Staffing controls

## Outcome

Organizers can handle restricted roles, excess demand, and changes without misleading volunteers or overfilling shifts.

## Existing safeguards

Signup and assignment already enforce access, capacity and overlap rules. Authorized cancellation releases a place. Organizers can edit live schedules within limits. An ordinary shift edit cannot shrink capacity below the number of confirmed and provisionally held places. A shift that has started cannot move. Once a published event starts, its interval stays locked.

[Informational questions](05-templates-and-series.md#supply-signups-and-qualification-questions) collect optional answers. They do not decide eligibility or reserve capacity. Keep ordinary signup unchanged for shifts without review.

## Delivered

[PR #64](https://github.com/RallyBoro/RallyBoro/pull/64) delivered the [unified queue](../docs/volunteer-signup.md#shift-approvals-and-waitlists), independent deployment switches, job defaults, shift overrides, application review, withdrawal and manual promotion with agreement. Automatic promotion requires per-shift consent, a verified mailbox and the configured notice period. It queues a confirmation in the registration transaction.

[Organizer cancellation](../docs/volunteer-signup.md#organizer-cancellations) covers one shift or selected occurrences, impact preview, permanent history, opt-in email and [eligible credit returns](../docs/billing.md#from-draft-to-published-event). Publication is one-way. Draft deletion and temporary signup closure remain separate actions.

[Rescheduling and reconfirmation](../docs/volunteer-signup.md#schedule-changes) keeps affected places and quantities reserved, closes affected applications and waitlists, and lets account holders and guests respond individually or together for an event. Organizers handle follow-up, can confirm with explicit agreement and can release commitments. The existing cancellation preference also covers schedule changes. No automatic response deadline or reminders apply.

[Reassignment and capacity reductions](../docs/volunteer-signup.md#reassignment-and-capacity-reductions) let managers replace a volunteer or move them within one event after confirming agreement. Managers review each release, move or reduced contribution before lowering a limit below reserved totals. The change, history and private notices commit together.

Keep request decisions and participation history after [qualification answers expire](../docs/running.md#data-retention). Promotion transfers answers to the registration and clears the request copy.

## Completion evidence

- Exercise all four combinations with available and full shifts. With both features off, existing immediate signup still works and unavailable controls are absent. Direct API calls cannot bypass disabled features.
- Test job inheritance, overrides and review policy changes. Enabling approval preserves existing assignments. Removing the requirement leaves outstanding applications for manual resolution. Block deletion while applications remain pending and stop review when the event begins.
- Race approvals, direct assignment and promotions for the last place. Verify one confirmed registration, accurate counts and no duplicate entries after retries. Approval at capacity results in a waitlisted participant when enabled, otherwise a pending request.
- Allow overlapping requests. Skip conflicting, unapproved and opted-out entries during automatic promotion without resetting their priority. Verify that an earlier applicant approved later retains their original timestamp. Exercise withdrawal and reapplication after decline.
- Verify reviewer scope, self-approval and direct assignment. Deny an unrelated manager or administrator. Check privacy, guest access and status on mobile and desktop. Only confirmed bookings enter personal calendars.
- Check the exact cutoff and either side, including overnight shifts. Test preference changes, missing or unverified addresses and disabled mail. Manual promotion always requires confirmation of agreement.
- Force a transaction rollback and verify no email is queued. Replay the same promotion and verify one request. Exercise transient retries and permanent failure reporting without losing the confirmed assignment or exposing contact information.
- Verify cancellation across a mixed series, stale previews and retries. Preserve completed work and unselected dates. Check that no promotion is queued and only opted-in committed participants qualify for email.
- Move a booked shift into a conflict. Verify that both the organizer and the volunteer must resolve it before confirmation. Repeat the move to reject stale responses and confirm that declined places stay released.
- Check that one date change produces one private notice per volunteer across shifts and supplies. Verify guest isolation, approval retention, location-only edits and personal calendar updates.
- Race competing replacements against one held place. Verify that only one commits and that a conflict leaves the original assignment and waitlist intact.
- Reduce a shift with provisional reservations and a supply request with multiple contributors. Check stale totals, retained commitments and notices for only the people affected.

## Deployment settings

Approvals and waitlists are deployment preferences. Follow the [operator instructions](../docs/running.md#shift-approvals-and-waitlists) to resolve outstanding requests and remove affected job and shift rules before disabling either feature. Existing safeguards and this procedure cover the transition. No additional workflow is planned.

Disabling approvals preserves existing approval requirements and closes applications and review. Disabling waitlists stops new waitlist entries and promotions. Existing requests retain their status and order. Volunteers can still withdraw or opt out of automatic promotion. If both features are disabled, organizers cannot browse the queue. Outstanding requests can block shift or job deletion. Re-enable the affected feature to resolve them.

## Dependency

Use [phase 3](03-broader-participation.md) identities and guest access, [phase 5](05-templates-and-series.md) questions and the existing staffing checks. [Phase 6](06-notifications-calendars-outputs.md) provides independently configurable Web Push delivery. No processor configuration is required.
