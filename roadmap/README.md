---
title: "RallyBoro implementation roadmap"
---

# RallyBoro implementation roadmap

Updated December 29, 2026 · Based on `main` through [PR #62](https://github.com/RallyBoro/RallyBoro/pull/62).

**Proposed next feature — approval-required shifts.** Keep immediate signup as the default. Agree on the review rules in [phase 4](04-staffing-controls.md) before implementation. Further transaction processor work is deferred pending the sole proprietorship and DBA arrangements. Core staffing works with billing disabled.

## Implementation status

“Delivered” means merged into the application. Deployment flags, pilot verification and public availability are separate. Phase numbers group related work and do not dictate release order.

| Phase | Delivered on main | Remaining work |
| --- | --- | --- |
| [1 · Foundation](01-runnable-foundation.md) | Containerized application, PostgreSQL migrations, health checks and pilot recovery exercises | Rehearse upgrades and recovery on the hosted configuration before launch |
| [2 · First staffing workflow](02-first-staffing-workflow.md) | Events, jobs, shifts, signup, cancellation, organizer assignments and coverage | Retain the pilot workflow as a regression check |
| [3 · Participation](03-broader-participation.md) | Scoped permissions, local and social accounts, invitations, guest access, optional email recovery, consent-based contact sharing and optional discovery | Dependent registration and guest-to-account booking transfers |
| [4 · Staffing controls](04-staffing-controls.md) | Capacity and overlap checks, revision checks and safeguards for booked schedules | Approval workflows, waitlists, cancellation and changes involving existing commitments |
| [5 · Event lifecycle and reuse](05-templates-and-series.md) | Publication history, event intervals, independent series dates, optional templates, supply signups and informational questions | Keep automatic recurrence and batch signup outside the current scope |
| [6 · Calendars and outputs](06-notifications-calendars-outputs.md) | Calendar downloads, account feeds, calendar links and live coverage views | Client compatibility checks, printable rosters, reporting and significant-change Web Push |
| [7 · Optional billing](07-prepaid-billing.md) | Administration, grants, accounting, Stripe and PayPal adapters, organizer checkout and publication enforcement | Sandbox verification and commercial launch work deferred |
| [8 · Deployment and portability](08-deployment-and-portability.md) | Hosted-site operating instructions | Independent operator support and data migration after billing and public launch |
| [9 · Optional extensions](09-optional-extensions.md) | No scheduled release | Revisit committee planning and integrations when user feedback warrants them |

## Initiative sequence

The following order is a proposal for review with pilot users.

1. **Approval-required shifts.** Cover application, review, withdrawal and the applicant’s status together. Pending requests reserve no places. Approval must enforce capacity and conflicts atomically.
2. **Waitlists.** Decide how to order offers, handle expiry and distinguish a full shift from a pending qualification review. Avoid depending on delivery of an alert until that channel is available.
3. **Changes after signup.** Define cancellation, reassignment and reconfirmation for shifts and supply commitments. Keep current timing protections until the replacement workflow is ready.
4. **Event-day tools.** Start with printable rosters and check-in sheets. Decide which fields may be exported and how scheduled hours differ from attendance before adding CSV and hours reports.
5. **Significant changes.** Make the current commitment status visible even without permission to send Web Push. Keep reminders in calendar apps. SMS and email event alerts remain deferred.
6. **Broader participation.** Address dependents, authority to act for others and partial capacity. Evaluate guest booking transfers separately from linking sign-in providers.

Calendar compatibility checks and hosted-site recovery rehearsals can proceed alongside these slices. Review the proposed order against pilot feedback.

## Release boundaries

### Hosted volunteer release

- [ ] Review the core organizer, volunteer and guest flows on mobile and desktop, including denied access and revoked invitations.
- [ ] Decide which remaining staffing controls and participation features are required for the first public release. Record explicit deferrals here.
- [ ] Check calendar refresh, cancellation and time zone behavior in Apple Calendar, Google Calendar and Outlook.
- [ ] Review privacy, contact consent, request limits and recovery behavior for each enabled feature.
- [ ] Rehearse an upgrade, backup restoration and rollback using the intended hosted configuration. Confirm health checks and diagnostics.
- [ ] Verify the core workflows with billing disabled. A volunteer release can proceed independently of payment processing.

### Commercial and independent-host releases

Keep production billing disabled. Resume [processor verification and payment recovery](07-prepaid-billing.md#acceptance-checks) after the business arrangements are in place. Local fixtures establish application behavior only. Independent hosting and migration remain a later release with separate [acceptance criteria](08-deployment-and-portability.md#completion-evidence).

## How to execute an initiative

Resolve the decisions blocking the next slice, record them in the product documents or a focused architecture decision, and deliver the API, persistence and responsive interface together. Test authorization, retries and concurrent changes. Update the phase status and remaining checks when work merges.

## Source coverage

Use the [design brief](../docs/design-brief.md), [signup requirements](../docs/volunteer-signup.md) and [product direction](../docs/product-direction.md) for intent. The [API reference](../docs/api.md) and [running guide](../docs/running.md) describe current operations and feature flags. The [historical planning design](../docs/event-planning.md) informs phase 9.
