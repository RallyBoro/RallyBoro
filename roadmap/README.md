---
title: "RallyBoro implementation roadmap"
---

# RallyBoro implementation roadmap

Updated January 1, 2027 · Personal hosting includes one-way transfers to organizations.

**The hosted application is live.** The deployment uses the intended feature settings without payment processors. The public website is maintained in a separate repository. Evaluate [personal hosting](#personal-hosting) alongside [manual accessibility checks](#accessibility) and feedback from real events. Revisit deployment safeguards as traffic grows.

## Implementation status

“Delivered” means merged into the application. The running version and enabled features can differ from the latest merge. Phase numbers group related work and do not dictate release order.

| Phase | Delivered on main | Remaining work |
| --- | --- | --- |
| [1 · Foundation](01-runnable-foundation.md) | Containerized application, PostgreSQL migrations, health checks and pilot recovery exercises | Rehearse upgrades and recovery on an isolated copy of the hosted configuration |
| [2 · First staffing workflow](02-first-staffing-workflow.md) | Events, jobs, shifts, signup, cancellation, organizer assignments and coverage | Retain the pilot workflow as a regression check |
| [3 · Participation](03-broader-participation.md) | [Shared ownership and transfer](03-broader-participation.md#organization-ownership), scoped permissions, local and social accounts, individual invitations and [reusable organization links](03-broader-participation.md#reusable-organization-invitation-links), [organizer-managed guests](03-broader-participation.md#organizer-managed-guests), guest access and [account import](03-broader-participation.md#import-guest-commitments), optional email recovery, consent-based contact sharing, optional discovery, [guest retention](03-broader-participation.md#data-retention), [self-service account deletion](03-broader-participation.md#self-service-account-deletion) and [member event emails](03-broader-participation.md#member-event-invitations), [personal workspaces](03-broader-participation.md#personal-workspaces) | Dependent registration deferred pending pilot feedback |
| [4 · Staffing controls](04-staffing-controls.md) | Capacity and overlap checks, approvals, waitlists, manual and automatic promotion, cancellation of shifts and selected event dates, reconfirmation of shifts and supplies, private notices, opt-in schedule email, reassignment, explicit shift and supply reductions and [answer retention](../docs/running.md#data-retention) | [Deployment procedure documented](04-staffing-controls.md#deployment-settings). No further work planned |
| [5 · Event lifecycle and reuse](05-templates-and-series.md) | Publication history, event intervals, independent series dates, optional templates, supply signups and informational questions, [personal event and series transfers](05-templates-and-series.md#personal-event-transfers) | Automatic recurrence and batch signup remain separate |
| [6 · Calendars and outputs](06-notifications-calendars-outputs.md) | Calendar downloads, account feeds, calendar links, live coverage, printable check-in rosters, supply checklists, PWA installation, opt-in Web Push and [member event email delivery](06-notifications-calendars-outputs.md#invitation-delivery) | Real-device verification and deferred reporting |
| [7 · Optional billing](07-prepaid-billing.md) | Administration, grants, accounting, Stripe and PayPal adapters, organization and personal checkout, evaluation notices, publication enforcement and eligible credit returns, [credit and pass transfers](07-prepaid-billing.md#personal-balances-and-transfers) | Sandbox verification and commercial launch work deferred |
| [8 · Deployment and portability](08-deployment-and-portability.md) | Hosted-site operating instructions | Independent operator support and data migration deferred until after billing |
| [9 · Optional extensions](09-optional-extensions.md) | No scheduled release | Revisit committee planning and integrations when user feedback warrants them |

## Live service priorities

These workstreams can proceed alongside real events. Record findings, existing safeguards, proposed changes and verification results. Use synthetic data for controlled checks. Keep personal data, private links and deployment secrets out of reports.

### Personal hosting

The [accepted design](../docs/decisions/011-personal-hosting.md) reuses the existing organization infrastructure. [Enable personal hosting](../docs/running.md#personal-hosting) independently of billing. The hosted deployment still defers payment processing. Event moves and template copies work without payment providers.

1. [x] [Personal workspaces](03-broader-participation.md#personal-workspaces) — let a registered host create a private event, invite participants and collect supplies without organization setup or shifts.
2. [x] [Personal billing](07-prepaid-billing.md#personal-balances-and-transfers) — show the purchase destination and support separate credits and passes at the same prices. Use disposable billing fixtures while live payment collection is deferred.
3. [x] [One-way transfers](05-templates-and-series.md#personal-event-transfers) — move complete events or series, available credits and remaining pass time to eligible organizations. Move all required series with a pass in one transaction.
4. [x] [Optional event RSVPs](03-broader-participation.md#event-rsvps) — collect a headcount for personal and organization events, including gatherings without shifts. Confirming a shift sets the volunteer’s answer to Yes.

### Organization links and event emails

1. [x] **[Reusable organization invitation links](03-broader-participation.md#reusable-organization-invitation-links).** Managers can share one volunteer membership link through an existing mailing list or QR code. RallyBoro does not need to send email.
2. [x] **[Member event emails](03-broader-participation.md#member-event-invitations).** Organization-wide organizers can email consenting members about upcoming published events using the [delivery safeguards](06-notifications-calendars-outputs.md#invitation-delivery).

### Abuse prevention and security

- [x] Review volunteer-only group links, expiry, revocation and removal. Cover member email authorization, duplicate suppression and per-recipient limits. Recheck pending invitations after address changes, opt-out, membership removal, sender demotion and cancellation, including consent withdrawal between delivery attempts.
- [x] Document [application request limits](../docs/running.md#application-request-limits). Separate authenticated GraphQL traffic by account on shared networks, separate registration and guest steps, and count new occurrences across direct creation, series additions and templates.
- [x] Review existing authorization and privacy tests across organizations, event grants, guest access, contact sharing, revoked API keys, private calendar links and account deletion.
- [ ] Check shared-network traffic at real events for unnecessary throttling, particularly anonymous signups and guest recovery. Tune limits based on observed usage.
- [ ] Review the [hosted configuration](../docs/running.md#https-and-optional-sign-in-links) with the operator. Confirm HTTPS, cookie settings, proxy handling, private response caching, log exclusions and diagnostics. Distinguish repository defaults from verified deployment settings.

### Accessibility

- [x] Match the organization picker and management link to their visible names. Require an explicit **Switch** action so exploring available organizations leaves the current workspace in place.
- [x] Move focus into supply forms, return it to the trigger after cancellation and focus action results after commitment changes. Include item, shift, event or participant details in the accessible names of repeated actions.
- [x] Restore organization context, management sections, list pages and public search dates with browser Back and Forward. Return through the originating history entry when available and keep direct links usable. Keep nearby coordinates out of browser history.
- [x] Add [browser regression checks](../docs/running.md#browser-workflows) for keyboard focus, dialog dismissal, accessible names, WCAG rules and navigation.
- [ ] Complete a keyboard-only walkthrough from invitation through signup, supply changes, reconfirmation and withdrawal. Check organizer setup and coverage. Verify focus visibility, reading order, errors and announcements with screen readers.
- [ ] Check actual browser zoom, text reflow, forced colors and touch targets on devices in light and dark modes. Verify account menu contrast and date announcements on event cards.

### Real events and ongoing operations

- [ ] Collect feedback from organizers, volunteers and guests during real events. Track signup friction, schedule changes, coverage and printable rosters. Prioritize issues that prevent participation or interrupt an event.
- [ ] Check [calendar compatibility](06-notifications-calendars-outputs.md#remaining-calendar-work) in Apple Calendar, Google Calendar and Outlook. Distinguish one-time imports from feed refreshes.
- [ ] Verify installation and enabled [Web Push](06-notifications-calendars-outputs.md#opt-in-web-push-for-significant-changes) on desktop, Android and iOS. Check delivery, notification taps, denied permission, sign-out and device revocation.
- [ ] Rehearse upgrades, [backup restoration](../docs/running.md#backup-and-restore) and rollback on an isolated copy. Confirm health checks and access to restored records.

## Deferred work

[Organization verification and direct membership emails](03-broader-participation.md#deferred-organization-verification-and-direct-membership-emails) have no scheduled milestone. Neither is required for member event invitations.

Resume [payment processor verification](07-prepaid-billing.md#acceptance-checks) after the business arrangements are in place. Keep independent hosting and migration [separate](08-deployment-and-portability.md#completion-evidence). Revisit dependent registration, dedicated CSV exports, scheduled hours and attendance tracking based on user feedback.

## How to execute an initiative

Resolve the decisions blocking the next slice, record them in the product documents or a focused architecture decision, and deliver the API, persistence and responsive interface together. Test authorization, retries and concurrent changes. Update the roadmap, phase status and remaining checks in the same pull request as each feature.

## Source coverage

Use the [design brief](../docs/design-brief.md), [signup requirements](../docs/volunteer-signup.md) and [product direction](../docs/product-direction.md) for intent. The [API reference](../docs/api.md) and [running guide](../docs/running.md) describe current operations and feature flags. The [historical planning design](../docs/event-planning.md) informs phase 9.
