---
title: "Phase 5 — Templates, series and event lifecycle"
---

# Phase 5 — Templates, series and event lifecycle

## Outcome

An organizer can reuse staffing structure, add dates to a series, and adjust each occurrence independently.

## Delivered event lifecycle

[PR #49](https://github.com/RallyBoro/RallyBoro/pull/49) added explicit UTC intervals, publication history and supply signups. Events can span midnight and last up to 24 elapsed hours. All shifts must fit. Publishing a private or public event and opening signup are separate actions. Publication is permanent. Close signup to pause participation. Cancel an event to end it. The server rejects new signups and assignments on drafts.

The [12-month window](../docs/volunteer-signup.md#planned-series-duration-limit) runs from the earliest local start date, including drafts and past occurrences. Adding or moving dates cannot extend the series beyond that window. Manual additions copy structure from the selected event. Each date starts hidden with signup closed and can be edited independently. See [phase 4](04-staffing-controls.md) for restrictions on changing booked schedules.

## Templates and series

[PR #50](https://github.com/RallyBoro/RallyBoro/pull/50) added [event and series templates](../docs/running.md#event-and-series-templates) and signup questions. Templates default off. `RALLYBORO_TEMPLATES_ENABLED` controls both the interface and API. Manual series additions and questions remain available independently.

Organization organizers save a past or upcoming event or series as a snapshot. They can rename, replace or delete it. Applying a template preserves local times and date offsets. Organizers review the projected dates and can omit dates before creation. Each retained date becomes a new hidden occurrence. Existing events never change. Copies carry no participants, invitations, answers, commitments, publication history or credit redemptions.

## Supply signups and qualification questions

- **[Supply signups](../docs/volunteer-signup.md#supply-signups).** Volunteers and guests can commit quantities independently of shifts. Consumables apply to one date. Durable items default to one date and can cover selected or all remaining eligible dates. Commitments cannot exceed the remaining quantity on any selected date. Volunteers can withdraw from future dates. New dates require new consent. Requirements belong in the item description.
- **[Qualification questions](../docs/api.md#templates-and-signup-questions).** Shifts inherit job questions and can add their own. Participants can review and reuse previous answers for unchanged questions in the series. Answers are optional and informational. [Approval review](04-staffing-controls.md) remains separate.

## Personal event transfers

Planned under [decision 011](../docs/decisions/011-personal-hosting.md) and the [transfer funding rules](../docs/billing.md#personal-workspace-transfers).

- [ ] Exercise a supply-only gathering, a standalone event and a mixed-funding series. Support independent personal template copies. Verify changes to a copy do not alter the source or existing events.
- [ ] Preview the destination, complete series and eligibility before irreversible confirmation. Require the personal owner to have organization-wide event creation permission at confirmation. Reject a revoked grant, an event-only grant, reverse moves and organization-to-organization moves.
- [ ] Preserve event IDs, URLs, original publication and funding information, invitations, guest access, bookings, pending requests, waitlists and supply commitments. Verify destination management access without membership enrollment, new contact consent, transfer notices or reconfirmation.
- [ ] Reject the entire move on one uncovered active date. Verify draft, cancelled and completed dates do not block it. Exercise both free modes and the [combined pass transfer](07-prepaid-billing.md#personal-balances-and-transfers).

## Remaining scope

Automatic recurrence and batch signup require separate decisions. Revisit copying approval settings when phase 4 defines those settings.

## Completion evidence

- Accept September 1 through the following August 31, including across a leap day. Reject the next September 1 in the same series. Cover earlier additions, multiple batches, rescheduling and attempts to extend from the latest date.
- Add a later occurrence, change its shift count/capacity, and demonstrate that the initial event and siblings are unchanged.
- Unpublished occurrences reject volunteer and guest signups and organizer assignments, even via direct links or API requests. Published occurrences still enforce signup and access checks.
- Replacing a template affects only future applications. Copies contain no participant data.
- Two contributors can split a supply request without taking shifts. Verify concurrent commitments and edits cannot exceed the requested quantity. When two dates need four and two more chairs, accept two for both and reject three for both without changing either date. Confirm withdrawals release only the quantities withdrawn. Verify all three durable-item choices. Withdraw from two later dates and check that only those totals change. Adding dates never extends consent. Consumables never carry over.
- On mobile and desktop, create an ordinary job and shift without configuring questions. Request chairs or bottled water without opening a question editor.
- Verify inherited and shift-specific questions appear together. Exercise all seven answer formats, confirmed reuse and changed questions. Answers must never trigger approval or disqualify a volunteer. Verify privacy and that copies carry no answers or commitments.
- Tests cover snapshot isolation, permissions, time conversion, and concurrent publication/signup boundaries.

## Dependency

Builds on phase 3 and reuses the phase-2 event model. Keep calendar feeds consistent with schedule changes and provide migration fixtures for phase 8.
