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

1. **Billing foundation.** Model organization purchases separately from payment attempts. Keep products, configurable prices, transaction history, balances, pass periods and publication decisions in RallyBoro. Define the [shared provider interface](../docs/billing.md#provider-responsibilities) and a test-only implementation for automated checks. Default billing off. Require at least one configured active provider when enabled.
2. **Stripe and PayPal.** Deliver both adapters in phase 7. Support checkout, status lookup, authenticated webhooks, refunds and reconciliation through the same interface. Implement independent active, retiring and disabled states. Record the provider and transaction reference for every payment. Apply each purchase exactly once and flag additional successful charges for resolution.
3. **Organization checkout.** Keep credit packs and passes separate. Show the organization, one-time total and resulting balance or coverage before offering **Pay with card**, **Pay with PayPal** or both. Let the organizer switch methods on the same purchase without linking an account. Restrict buying and purchase history to organization-level organizers, protect payment details and preserve organization purchases after the payer leaves.
4. **Publication.** Enforce publication before participation on every deployment. Use the phase 5 occurrence as the billing unit. When enabled, apply full-interval pass coverage first or spend one credit atomically with successful publication. Explain uncovered dates and offer credit purchase or pass extension. Preserve funding history across edits and unpublishing.
5. **Schedule changes.** Integrate phase 4 rescheduling with coverage checks. Preserve credit-funded events and require coverage for the new interval on pass-funded events. Enforce the start-time lock across all edit paths, including shift changes.
6. **Operations.** Define pass calendar arithmetic and procedures for failed payments, duplicate charges, refunds, disputes and provider replacement before taking payments. Preserve purchase and balance history for phase 8. Verify rate limits and abuse controls without feature tiers or commercial staffing limits.

## Acceptance checks

- With billing off, publish public and private events without checkout, billing UI, credit accounting or processor calls, even if a processor is configured. Reject billing with no active provider, including a retiring-only configuration. A test adapter cannot satisfy production configuration.
- Exercise Stripe alone, PayPal alone and both together on desktop and mobile. Verify that each method offers the same purchase terms and that card checkout requires no PayPal account.
- Run the same adapter tests against the test implementation and both provider sandboxes. Reject invalid notifications and mismatched amounts or currencies. Verify abandoned checkouts, retries, delayed callbacks and recovery through status lookup.
- Start one purchase with Stripe and retry through PayPal. Settle both attempts in either order and concurrently. Record both payments, grant the credits or pass once and flag the extra charge. Distinguish this from two separate purchases by different organizers.
- Retire one provider while the other stays active. Block new attempts through the retiring provider, reconcile late payments and route refunds and disputes to the original provider. After disabling it, verify no calls occur and existing balances, coverage and payment history remain intact.
- Keep a draft indefinitely, move it and copy it. Reject new account and guest signups and organizer assignments against every unpublished occurrence, including through invitations, QR codes and direct API requests. Verify that publication alone cannot override closed signup or access restrictions.
- Verify organization isolation, denial for event-only managers, concurrent pass extensions by different organizers and duplicate payment callbacks. No organization receives free credits on creation.
- Publish separate dates in one series, including a three-day festival. Verify 24 elapsed hours across midnight and clock changes. Reject longer intervals. Concurrent publication, retry and republication must never double-charge. Failed publication spends nothing. Deletion restores nothing.
- Exercise an event ending exactly at pass expiration and one crossing it. Verify pass precedence, preserved credits, advance extensions, expiration without renewal and continued access to commitments.
- Postpone a credit-funded event just before it begins. Move a pass-funded event outside coverage with and without replacement funding. Reject changes into the past or changes to the interval once the event starts.
