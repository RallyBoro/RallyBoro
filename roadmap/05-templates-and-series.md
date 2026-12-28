---
title: "Phase 5 — Templates, series and event lifecycle"
---

# Phase 5 — Templates, series and event lifecycle

## Outcome

An organizer can reuse staffing structure, add dates to a series, and adjust each occurrence independently.

Manual additions to a series already exist. See [current series behavior](../docs/volunteer-signup.md#event-templates-series-and-individual-events).

## Event lifecycle required for [phase 7](07-prepaid-billing.md)

- Store explicit start and end instants in UTC alongside the event time zone. Require every shift to fit inside the event, including overnight shifts. Validate edits to both events and shifts.
- Distinguish drafts, published occurrences and previously published occurrences. Preserve publication history across unpublishing and republishing. Keep discovery, participant access and signup availability separate.
- Check publication on the server before accepting any signup or assignment. Cover direct API requests, private invitations, guest links and copies. Each occurrence has its own lifecycle.
- Coordinate with [phase 4](04-staffing-controls.md) on safe date changes and the permanent start-time lock. Standalone templates can follow independently.

## Templates and series

Apply the [12-month series window](../docs/volunteer-signup.md#planned-series-duration-limit) across all occurrences, including drafts and past dates. Validate the earliest and latest local start dates together on creation, batch additions and rescheduling. Use a new series for the next period, with template reuse when available.

1. Introduce reusable event templates and series as distinct concepts from dated events. Create a series from a template or first event with an explicit starting baseline.
2. Add occurrences manually with their own jobs, shifts, capacities, and settings. Each new occurrence defaults to hidden with signups disabled; enforce this in the API as well as the UI.
3. Permit occurrence-specific adjustments without changing siblings. Template edits must not silently change existing events. Limit each event to 24 elapsed hours using UTC instants, including overnight shifts. Split longer schedules into separate occurrences. Never copy publication or funding history.
4. Support creating a template from an event while excluding volunteers, registrations, private contacts, and execution history. Apply the agreed template-management permissions.

## Supply signups and qualification questions

These two features can ship independently of each other and do not block phase 7 billing.

- **[Supply signups](../docs/volunteer-signup.md#supply-signups).** Let organizers specify item, quantity, durable or consumable type and an optional description for requirements. Keep questions off supply requests. Track quantities independently of shifts. Consumables require per-event commitments. For durable items, offer this event only by default, all remaining eligible events or selected dates. Support later withdrawals from any subset of future dates. Check participation and enforce the remaining quantity for each item and date on the server. See [#26](https://github.com/RallyBoro/RallyBoro/issues/26) for the original request. Monetary donations are outside this feature.
- **[Custom qualification questions](../docs/volunteer-signup.md#custom-qualification-questions).** Offer an optional editor for informational questions on jobs and shifts. Inherit job questions and allow shift additions. Support volunteer-confirmed answer reuse within an event or series. Keep [phase 4 approvals](04-staffing-controls.md) independent.

## Decisions before implementation

Define baseline snapshots/versioning, who can promote improvements into a baseline, whether future additions may use an explicitly updated baseline, date/time adjustment across daylight-saving changes, and publication authority. Resolve historical administrator/owner template permissions against the new organization roles. Manual additions are sufficient initially; automatic recurrence and batch signup need separate scope.

## Completion evidence

- Accept September 1 through the following August 31, including across a leap day. Reject the next September 1 in the same series. Cover earlier additions, multiple batches, rescheduling and attempts to extend from the latest date.
- Add a later occurrence, change its shift count/capacity, and demonstrate that the initial event and siblings are unchanged.
- Unpublished occurrences reject volunteer and guest signups and organizer assignments, even via direct links or API requests. Published occurrences still enforce signup and access checks.
- Template updates affect only their defined future scope; copies contain no participant data.
- Two contributors can split a supply request without taking shifts. Verify concurrent commitments and edits cannot exceed the requested quantity. When two dates need four and two more chairs, accept two for both and reject three for both without changing either date. Confirm withdrawals release only the quantities withdrawn. Verify all three durable-item choices. Withdraw from two later dates and check that only those totals change. Adding dates never extends consent. Consumables never carry over.
- On mobile and desktop, create an ordinary job and shift without configuring questions. Request chairs or bottled water without opening a question editor.
- Verify inherited and shift-specific questions appear together. Exercise all seven answer formats, confirmed reuse and changed questions. Answers must never trigger approval or disqualify a volunteer. Verify privacy and that copies carry no answers or commitments.
- Tests cover baseline isolation, permissions, time conversion, and concurrent publication/signup boundaries.

## Dependency

Builds on phase 3 and reuses the phase-2 event model. Preserve phase-4 approval settings if that initiative has shipped. Keep calendar feeds consistent with schedule changes and provide migration fixtures for phase 8.
