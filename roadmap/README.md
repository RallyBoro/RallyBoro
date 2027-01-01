---
title: "RallyBoro implementation roadmap"
---

# RallyBoro implementation roadmap

Updated December 31, 2026 · Includes [shift queues](https://github.com/RallyBoro/RallyBoro/pull/64), [evaluation mode](https://github.com/RallyBoro/RallyBoro/pull/65), [organizer cancellations](https://github.com/RallyBoro/RallyBoro/pull/66) and schedule reconfirmation.

**The hosted application is live.** The deployment uses the intended feature settings without payment processors. The public website is maintained in a separate repository. Next, deliver [opt-in event emails](#organization-links-and-event-emails) before the abuse prevention and security audit. Accessibility work and feedback from real events can proceed alongside these changes.

## Implementation status

“Delivered” means merged into the application. The running version and enabled features can differ from the latest merge. Phase numbers group related work and do not dictate release order.

| Phase | Delivered on main | Remaining work |
| --- | --- | --- |
| [1 · Foundation](01-runnable-foundation.md) | Containerized application, PostgreSQL migrations, health checks and pilot recovery exercises | Rehearse upgrades and recovery on an isolated copy of the hosted configuration |
| [2 · First staffing workflow](02-first-staffing-workflow.md) | Events, jobs, shifts, signup, cancellation, organizer assignments and coverage | Retain the pilot workflow as a regression check |
| [3 · Participation](03-broader-participation.md) | [Shared ownership and transfer](03-broader-participation.md#organization-ownership), scoped permissions, local and social accounts, individual invitations and [reusable organization links](03-broader-participation.md#reusable-organization-invitation-links), [organizer-managed guests](03-broader-participation.md#organizer-managed-guests), guest access and [account import](03-broader-participation.md#import-guest-commitments), optional email recovery, consent-based contact sharing, optional discovery, [guest retention](03-broader-participation.md#data-retention) and [self-service account deletion](03-broader-participation.md#self-service-account-deletion) | [Member event emails](03-broader-participation.md#member-event-invitations). Dependent registration deferred pending pilot feedback |
| [4 · Staffing controls](04-staffing-controls.md) | Capacity and overlap checks, approvals, waitlists, manual and automatic promotion, cancellation of shifts and selected event dates, reconfirmation of shifts and supplies, private notices, opt-in schedule email, reassignment, explicit shift and supply reductions and [answer retention](../docs/running.md#data-retention) | [Deployment procedure documented](04-staffing-controls.md#deployment-settings). No further work planned |
| [5 · Event lifecycle and reuse](05-templates-and-series.md) | Publication history, event intervals, independent series dates, optional templates, supply signups and informational questions | Keep automatic recurrence and batch signup outside the current scope |
| [6 · Calendars and outputs](06-notifications-calendars-outputs.md) | Calendar downloads, account feeds, calendar links, live coverage, printable check-in rosters, supply checklists, PWA installation and opt-in Web Push | [Member event email delivery](06-notifications-calendars-outputs.md#planned-invitation-delivery), real-device verification and deferred reporting |
| [7 · Optional billing](07-prepaid-billing.md) | Administration, grants, accounting, Stripe and PayPal adapters, organizer checkout, evaluation notices, publication enforcement and eligible credit returns | Sandbox verification and commercial launch work deferred |
| [8 · Deployment and portability](08-deployment-and-portability.md) | Hosted-site operating instructions | Independent operator support and data migration deferred until after billing |
| [9 · Optional extensions](09-optional-extensions.md) | No scheduled release | Revisit committee planning and integrations when user feedback warrants them |

## Live service priorities

These workstreams can proceed alongside real events. Record findings, existing safeguards, proposed changes and verification results. Use synthetic data for controlled checks. Keep personal data, private links and deployment secrets out of reports.

### Organization links and event emails

1. [x] **[Reusable organization invitation links](03-broader-participation.md#reusable-organization-invitation-links).** Managers can share one volunteer membership link through an existing mailing list or QR code. RallyBoro does not need to send email.
2. [ ] **[Member event emails](03-broader-participation.md#member-event-invitations).** Let any organization invite consenting members to published events using the [delivery safeguards](06-notifications-calendars-outputs.md#planned-invitation-delivery).

### Abuse prevention and security

Start the audit after member event emails are in place.

- [ ] Check that group links grant only volunteer membership, respect expiry and revocation, and cannot restore removed memberships. Review event email authorization, recipient privacy, sending limits, duplicate suppression and consent at delivery.
- [ ] Inventory request limits and quotas for registration, sign-in, recovery, invitations, guest access, organization and event creation, and GraphQL. Check ordinary peak usage such as many volunteers signing up from the same venue.
- [ ] Review authorization and privacy coverage across organizations, event managers, volunteers, guests and API keys. Include revoked access, contact consent, private calendar links and account deletion.
- [ ] Review the [hosted configuration](../docs/running.md#https-and-optional-sign-in-links) with the operator. Confirm HTTPS, cookie settings, proxy handling, private response caching, log exclusions and diagnostics. Distinguish repository defaults from verified deployment settings.

### Accessibility

- [ ] Follow an invitation, sign up for a shift, commit supplies, reconfirm and withdraw using only a keyboard. Check focus order, visible focus, dialogs, errors and status announcements. Include organizer setup and coverage.
- [ ] Check screen reader labels, contrast, zoom, text reflow and touch targets in light and dark modes. Add browser regression coverage for issues found.

### Real events and ongoing operations

- [ ] Collect feedback from organizers, volunteers and guests during real events. Track signup friction, schedule changes, coverage and printable rosters. Prioritize issues that prevent participation or interrupt an event.
- [ ] Check [calendar compatibility](06-notifications-calendars-outputs.md#remaining-calendar-work) in Apple Calendar, Google Calendar and Outlook. Distinguish one-time imports from feed refreshes.
- [ ] Verify installation and enabled [Web Push](06-notifications-calendars-outputs.md#opt-in-web-push-for-significant-changes) on desktop, Android and iOS. Check delivery, notification taps, denied permission, sign-out and device revocation.
- [ ] Rehearse upgrades, [backup restoration](../docs/running.md#backup-and-restore) and rollback on an isolated copy. Confirm health checks and access to restored records.

## Deferred work

[Organization verification and direct membership emails](03-broader-participation.md#deferred-organization-verification-and-direct-membership-emails) have no scheduled milestone. Neither is a prerequisite for the audit.

Resume [payment processor verification](07-prepaid-billing.md#acceptance-checks) after the business arrangements are in place. Keep independent hosting and migration [separate](08-deployment-and-portability.md#completion-evidence). Revisit dependent registration, dedicated CSV exports, scheduled hours and attendance tracking based on user feedback.

## How to execute an initiative

Resolve the decisions blocking the next slice, record them in the product documents or a focused architecture decision, and deliver the API, persistence and responsive interface together. Test authorization, retries and concurrent changes. Update the roadmap, phase status and remaining checks in the same pull request as each feature.

## Source coverage

Use the [design brief](../docs/design-brief.md), [signup requirements](../docs/volunteer-signup.md) and [product direction](../docs/product-direction.md) for intent. The [API reference](../docs/api.md) and [running guide](../docs/running.md) describe current operations and feature flags. The [historical planning design](../docs/event-planning.md) informs phase 9.
