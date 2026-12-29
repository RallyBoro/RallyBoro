---
title: "Phase 4 \u2014 Staffing controls"
---

# Phase 4 — Staffing controls

## Outcome

Organizers can handle restricted roles, excess demand, and changes without misleading volunteers or overfilling shifts.

## Existing safeguards

Signup and assignment already enforce access, capacity and overlap rules. Authorized cancellation releases a place. Organizers can edit live schedules within limits. A shift cannot move with confirmed registrations or shrink below its confirmed count. Resolve confirmed shifts and supply commitments before moving an event. Once a previously published event starts, its interval stays locked even if unpublished.

[Informational questions](05-templates-and-series.md#supply-signups-and-qualification-questions) collect optional answers. They do not decide eligibility or reserve capacity. Keep ordinary signup unchanged for shifts without review.

## Scope and sequence

1. Add approval-required shifts and review permissions. Pending applications consume no capacity; show pending counts separately from assignments and remaining slots. Applicants must see that a request is not a confirmed place.
2. Add approve, decline, and withdraw transitions with suitable review history. Approval atomically enforces capacity and overlap rules, including competing manager actions.
3. Add capacity waitlists distinct from qualification review. Resolve promotion ordering, manual versus automatic promotion, offers/expiry, and behavior when a pending applicant reaches a full shift. Any offer mechanism requiring delivery depends on the selected notification capability.
4. Define how to handle reductions below confirmed capacity, reconfirmation after rescheduling, approval-policy changes, event cancellation and organizer reassignment. Allow corrections and postponements before the event starts, preserve event identity and prevent moving into the past. Lock the event interval at its start. With phase 7 billing enabled, recheck [pass coverage](../docs/billing.md) only on publication, republication or a published interval change for an occurrence without a redeemed credit. Make affected status visible even when outbound notifications are unavailable.

## Decisions before implementation

For the [first approval slice](../docs/volunteer-signup.md#requested-capability-approval-required-shifts), decide who may review applications, how guest applicants return to see a decision, whether to accept requests at capacity and what happens if the last place fills during review. Specify how pending requests interact with overlapping bookings and how withdrawal or a policy change affects existing applicants.

Decide what evidence reviewers need, who can see it and how long to retain it. Keep applicant names and answers private. Resolve conflict overrides, back-to-back intervals and waitlist interaction separately. Do not assume automatic qualification verification or first-come approval.

## Completion evidence

- Competing approvals cannot exceed capacity; a pending application never blocks another eligible signup.
- Counts, statuses, and permissions agree in API and UI.
- Waitlist promotion is retry-safe and cannot bypass qualification or overlap checks.
- Cancellation and edits cannot silently leave impossible assignments; affected users can discover their current status.
- Automated transition/concurrency tests and mobile/desktop review flows pass.

## Dependency

Builds on phase 3's identity/participant model. Phase 5 supplies the event lifecycle and optional questions. Integrates with phase 6 for eligible notifications; do not introduce SMS or assumed email delivery to make waitlists work.
