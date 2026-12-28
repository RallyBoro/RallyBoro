---
title: "Phase 7 — Event credits, prepaid passes and payment processing"
---

# Phase 7 — Event credits, prepaid passes and payment processing

## Outcome

Implement the [event credit and prepaid pass design](../docs/billing.md) so occasional and frequent organizers can pay for the same full set of features. Defer recurring billing and automatic replenishment.

## Dependencies and release boundary

Start once [phase 4](04-staffing-controls.md) supports safe rescheduling and the start-time lock, and [phase 5](05-templates-and-series.md) provides explicit event intervals, publication history and independent occurrences. Waitlists, approvals, reusable templates, phase 6 notifications and reports, and full data portability do not block implementation.

Before taking payments, verify configuration, backup, restore, upgrades and recovery of payment records on the hosted site. [Independent deployment and portability](08-deployment-and-portability.md) follow billing and public launch. Billing remains optional for every core release.

## Delivery sequence

1. **Deployment and processor.** Default billing off. Reject enabled configurations without a processor. Define the application interface and implement one adapter. Keep host rates configurable. Authenticate callbacks, reconcile delayed or duplicate payments and resolve failures, disputes and refunds before accepting purchases.
2. **Organization purchases.** Provide separate one-time checkouts for credits and passes. Show price, organization and resulting balance or coverage. Let organization-level organizers buy and extend passes, buy credits and review balances and purchase history without sensitive payment details. Record purchases exactly once and retain them after the payer leaves.
3. **Publication.** Enforce publication before participation on every deployment. Use the phase 5 occurrence as the billing unit. When enabled, apply full-interval pass coverage first or spend one credit atomically with successful publication. Explain uncovered dates and offer credit purchase or pass extension. Preserve funding history across edits and unpublishing.
4. **Schedule changes.** Integrate phase 4 rescheduling with coverage checks. Preserve credit-funded events and require coverage for the new interval on pass-funded events. Enforce the start-time lock across all edit paths, including shift changes.
5. **Operations.** Define pass calendar arithmetic and payment recovery procedures. Preserve purchase and balance history for phase 8. Verify rate limits and abuse controls without feature tiers or commercial staffing limits.

## Acceptance checks

- With billing off, publish public and private events without checkout, billing UI, credit accounting or processor calls, even if a processor is configured. Verify the configuration error when billing is enabled without one.
- Keep a draft indefinitely, move it and copy it. Reject new account and guest signups and organizer assignments against every unpublished occurrence, including through invitations, QR codes and direct API requests. Verify that publication alone cannot override closed signup or access restrictions.
- Verify organization isolation, denial for event-only managers, concurrent pass extensions by different organizers and duplicate payment callbacks. No organization receives free credits on creation.
- Publish separate dates in one series, including a three-day festival. Verify 24 elapsed hours across midnight and clock changes. Reject longer intervals. Concurrent publication, retry and republication must never double-charge. Failed publication spends nothing. Deletion restores nothing.
- Exercise an event ending exactly at pass expiration and one crossing it. Verify pass precedence, preserved credits, advance extensions, expiration without renewal and continued access to commitments.
- Postpone a credit-funded event just before it begins. Move a pass-funded event outside coverage with and without replacement funding. Reject changes into the past or changes to the interval once the event starts.
