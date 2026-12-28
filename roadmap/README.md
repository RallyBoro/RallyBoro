---
title: "RallyBoro implementation roadmap"
---

# RallyBoro implementation roadmap

Delivery plan · Updated December 28, 2026

This roadmap translates the [design brief](../docs/design-brief.md) into ordered initiatives. It proposes release boundaries rather than declaring unresolved product choices settled. The first goal is a working application on the maintainer's infrastructure, accessible through Tailscale, followed by a small usable staffing workflow. Dates and effort estimates are intentionally omitted until each initiative is broken into implementation tasks.

Java 25, Spring Boot 4.2.0, and the Maven Wrapper are the current build foundation. Docker is available. Database, frontend, authentication, and application deployment details still need decisions. Keep one application with clear business boundaries, a documented API, and equally usable mobile and desktop workflows. A later language rewrite is possible, not a prerequisite or planned milestone.

## Implementation status

PR #16 implements phases 1–2 as a controlled synthetic-data pilot: React/TypeScript, GraphQL, event staffing, signup/cancellation, and organizer coverage. See [initiative 2 evidence](../docs/initiative-2-verification.md). Phase 3 begins in [#20](https://github.com/RallyBoro/RallyBoro/issues/20) with local accounts, self-service organizations, scoped permissions, and manually shared invitations; see [decision 004](../docs/decisions/004-local-accounts-and-scoped-access.md). Private-event attendee invitations are implemented in [#24](https://github.com/RallyBoro/RallyBoro/issues/24), without organization membership or management grants; see [decision 007](../docs/decisions/007-private-event-attendee-invitations.md). Guest signup via saved private return links is implemented in [#25](https://github.com/RallyBoro/RallyBoro/issues/25), with [optional guest email](../docs/decisions/010-verified-email.md) enabled separately from account recovery. [Reusable group links and QR codes](../docs/decisions/009-event-group-links.md) extend the individual invitation flow. Optional public browsing and proximity discovery, disabled by default, are included in [#23](https://github.com/RallyBoro/RallyBoro/issues/23); see [decision 006](../docs/decisions/006-public-event-discovery.md). Provider-based guest recovery/linking, dependents, waitlists, approvals, standalone templates and broader deployment remain later scope. Phase 5 includes in-kind supply signups from [#26](https://github.com/RallyBoro/RallyBoro/issues/26).

Manual series dates and [personal calendar tools](../docs/api.md#personal-calendars) have shipped ahead of their original phases. The phase numbers group related work and allow independent delivery.

## Initiative sequence

| Phase | Initiative | Deliverable |
| --- | --- | --- |
| 1 | [Runnable foundation](01-runnable-foundation.md) | Application and persistent storage running through Tailscale, with a minimal responsive page and health check. |
| 2 | [First staffing workflow](02-first-staffing-workflow.md) | An organizer creates an event; a pilot volunteer signs up, reviews, and cancels; the organizer manages coverage. |
| 3 | [Broader participation](03-broader-participation.md) | Invitations, private/public access, account-free participation, dependents, and a resolved contact/notification policy; public browsing/proximity search follows the boundary in decision 006. |
| 4 | [Staffing controls](04-staffing-controls.md) | Approval-required roles, waitlists, and safe management of changes after signup. |
| 5 | [Templates, series and event lifecycle](05-templates-and-series.md) | Independent occurrences within a 12-month window, event intervals and publication history, reusable templates, supply signups and custom qualification questions. |
| 6 | [Calendars, Web Push and outputs](06-notifications-calendars-outputs.md) | Leave reminders to calendar apps, deliver significant changes by opt-in Web Push and prioritize operational reports. |
| 7 | [Event credits, prepaid passes and payment processing](07-prepaid-billing.md) | Configured administrators, audited grants, one-time Stripe and PayPal purchases, and funding checks on publication, republication and published interval changes. |
| 8 | [Independent deployment and portability](08-deployment-and-portability.md) | After billing and public launch, support other operators and verify personal and organization migration. |
| 9 | [Optional extensions](09-optional-extensions.md) | Committee planning and other independently scoped additions. |

Phases 4 and 5 build on phase 3 and can proceed in either order. Phase 7 can begin alongside phase 6 once phases 4–5 provide scheduling, publication and independent occurrences. Start phase 8 after billing is implemented and the hosted site is public. Phase 9 extensions have their own dependencies.

## Release boundaries

- **Running prototype — phase 1:** demonstrate startup, deployment, persistence, and responsive access with synthetic data. This is an infrastructure milestone, not a usable staffing product.
- **Controlled pilot — phase 2:** one organization and invited, authenticated adult testers can complete the core staffing workflow. Account-free signup, dependents, waitlists, and approvals remain explicitly deferred. Use synthetic data until the phase-2 access and contact safeguards pass.
- **Broader volunteer release — phases 3–6:** proposed default scope includes the requested participation, staffing, reuse, existing calendar tools and visible commitment updates. Reassess the exact release checklist after the controlled pilot; any deferred requested capability stays visible in this roadmap. Verify the hosted site’s configuration, upgrades, backups and recovery before public launch.
- **Hosted billing — phase 7:** offer one-time purchases after verifying coverage checks, payment reconciliation and recovery. Independent hosting support can follow public launch.
- **Independent-host release — phase 8:** another operator can install, restore, and migrate representative personal and organization records. Public source availability alone does not mean these capabilities are finished.

Tailscale access does not replace application authorization and does not settle eventual public event access. Core releases require no payment system. Only deployments opting into [prepaid billing](../docs/billing.md) require at least one active payment provider. Privacy, capacity correctness, and organization isolation apply from their first relevant slice.

## How to execute an initiative

Before starting, resolve only the decisions blocking that initiative and record them in the product documents or a focused architecture decision record. Break the initiative into small, demonstrable API/UI/persistence slices. Add automated business-rule and authorization tests alongside those slices, then verify the user flow on mobile and desktop. Record feedback and update this roadmap before moving on. Do not implement every initiative as one change.

## Source coverage

The [design brief](../docs/design-brief.md), [signup requirements](../docs/volunteer-signup.md), and [product direction](../docs/product-direction.md) remain authoritative. Phone disclosure is still a proposal. Web Push is planned for significant changes only. Calendar apps handle routine reminders. Event alerts by SMS or email are deferred. Optional integrations and the [historical planning design](../docs/event-planning.md) remain future work. This roadmap preserves those distinctions.
