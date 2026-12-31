---
title: "RallyBoro implementation roadmap"
---

# RallyBoro implementation roadmap

Updated December 30, 2026 · Includes [shift queues](https://github.com/RallyBoro/RallyBoro/pull/64), [evaluation mode](https://github.com/RallyBoro/RallyBoro/pull/65), [organizer cancellations](https://github.com/RallyBoro/RallyBoro/pull/66) and schedule reconfirmation.

**Next up — pilot verification.** Check installation and opt-in [Web Push](06-notifications-calendars-outputs.md#opt-in-web-push-for-significant-changes) on real devices alongside calendar compatibility. Dedicated exports and hours reporting are deferred until organizers need them. The GraphQL API supports custom exports today. Further payment processor work remains deferred pending the sole proprietorship and DBA arrangements. Core staffing works with billing disabled.

## Implementation status

“Delivered” means merged into the application. Deployment flags, pilot verification and public availability are separate. Phase numbers group related work and do not dictate release order.

| Phase | Delivered on main | Remaining work |
| --- | --- | --- |
| [1 · Foundation](01-runnable-foundation.md) | Containerized application, PostgreSQL migrations, health checks and pilot recovery exercises | Rehearse upgrades and recovery on the hosted configuration before launch |
| [2 · First staffing workflow](02-first-staffing-workflow.md) | Events, jobs, shifts, signup, cancellation, organizer assignments and coverage | Retain the pilot workflow as a regression check |
| [3 · Participation](03-broader-participation.md) | [Shared ownership and transfer](03-broader-participation.md#organization-ownership), scoped permissions, local and social accounts, invitations, [organizer-managed guests](03-broader-participation.md#organizer-managed-guests), guest access and [account import](03-broader-participation.md#import-guest-commitments), optional email recovery, consent-based contact sharing, optional discovery and [guest retention](03-broader-participation.md#data-retention) | Self-service account deletion. Dependent registration deferred pending pilot feedback |
| [4 · Staffing controls](04-staffing-controls.md) | Capacity and overlap checks, approvals, waitlists, manual and automatic promotion, cancellation of shifts and selected event dates, reconfirmation of shifts and supplies, private notices, opt-in schedule email, reassignment, explicit shift and supply reductions and [answer retention](../docs/running.md#data-retention) | Review handling of queues when features are disabled |
| [5 · Event lifecycle and reuse](05-templates-and-series.md) | Publication history, event intervals, independent series dates, optional templates, supply signups and informational questions | Keep automatic recurrence and batch signup outside the current scope |
| [6 · Calendars and outputs](06-notifications-calendars-outputs.md) | Calendar downloads, account feeds, calendar links, live coverage, printable check-in rosters, supply checklists, PWA installation and opt-in Web Push | Real-device verification and deferred reporting |
| [7 · Optional billing](07-prepaid-billing.md) | Administration, grants, accounting, Stripe and PayPal adapters, organizer checkout, evaluation notices, publication enforcement and eligible credit returns | Sandbox verification and commercial launch work deferred |
| [8 · Deployment and portability](08-deployment-and-portability.md) | Hosted-site operating instructions | Independent operator support and data migration after billing and public launch |
| [9 · Optional extensions](09-optional-extensions.md) | No scheduled release | Revisit committee planning and integrations when user feedback warrants them |

## Initiative sequence

The following order is a proposal for review with pilot users.

1. **Delivery and compatibility.** Verify the installable app and private change alerts across browsers and devices. Check calendar behavior separately. Leave reminders to calendar apps.
2. **Staffing and privacy.** Add self-service account deletion with a safeguard for sole owners. Preserve historical participation while removing personal information. Review queue behavior when features are disabled. Defer volunteer registration of other people unless pilot users need it.
3. **Deferred reporting.** Revisit CSV exports, scheduled hours and actual attendance with pilot feedback. Keep the paper check-in workflow available.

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

Resolve the decisions blocking the next slice, record them in the product documents or a focused architecture decision, and deliver the API, persistence and responsive interface together. Test authorization, retries and concurrent changes. Update the roadmap, phase status and remaining checks in the same pull request as each feature.

## Source coverage

Use the [design brief](../docs/design-brief.md), [signup requirements](../docs/volunteer-signup.md) and [product direction](../docs/product-direction.md) for intent. The [API reference](../docs/api.md) and [running guide](../docs/running.md) describe current operations and feature flags. The [historical planning design](../docs/event-planning.md) informs phase 9.
