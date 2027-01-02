---
title: "Phase 7 — Event credits, prepaid passes and payment processing"
---

# Phase 7 — Event credits, prepaid passes and payment processing

## Outcome

Implement the [event credit and prepaid pass design](../docs/billing.md) so occasional and frequent organizers can pay for the same full set of features. Defer recurring billing and automatic replenishment.

## Current release decision

**Further transaction processor work is deferred** pending the sole proprietorship and DBA arrangements. Keep payment collection disabled in production. Continue staffing development independently. The remaining processor work includes sandbox validation, reconciliation against processor records and recovery rehearsals.

[PR #61](https://github.com/RallyBoro/RallyBoro/pull/61) delivered organizer checkout. [PR #62](https://github.com/RallyBoro/RallyBoro/pull/62) added publication enforcement. [PR #65](https://github.com/RallyBoro/RallyBoro/pull/65) added evaluation notices. Hosts can select `EVALUATION` to explain future pricing while publication stays free. Production payment collection remains disabled.

## Dependencies and release boundary

The [staffing safeguards](04-staffing-controls.md#existing-safeguards) and [event lifecycle](05-templates-and-series.md#delivered-event-lifecycle) provide the scheduling and publication prerequisites. Waitlists, approvals, reusable templates, phase 6 notifications and reports, and full data portability do not block implementation.

Before taking payments, verify configuration, backup, restore, upgrades and recovery of payment records on the hosted site. [Independent deployment and portability](08-deployment-and-portability.md) follow billing. Billing remains optional for every core release.

## Implementation status

The administrator and [billing foundation](../docs/running.md#billing-foundation) steps are in place. The common provider interface and test adapter support hosted checkout, webhook verification, per-attempt reconciliation and duplicate charge corrections against disposable data. Stripe and PayPal have local HTTP fixture coverage. Verify both in their sandboxes. Organizers can review offers, start hosted checkout and resume a pending purchase with another method. Publication and published interval changes enforce coverage in the event save transaction. Keep production billing off until sandbox verification and the launch rehearsals below are complete.

## Delivery sequence

1. **System administration and audit history.** Read immutable user IDs from `RALLYBORO_SYSTEM_ADMINISTRATORS`. Default to no administrators. Limit this authority to organization lookup, billing history and audited grants. Keep organization and event permissions independent.
2. **Billing foundation and grants.** Implement [operational billing state](../docs/billing.md#operational-billing-state), the configurable USD catalog, a unified purchase table, payment attempts and separate append-only credit and pass ledgers. Centralize updates in `BillingService` with pessimistic locking, explicit audit writes and Flyway constraints. Support complimentary credits and pass extensions only for configured administrators. Default billing off.
3. **Payment providers.** Define the [common interface](../docs/billing.md#provider-responsibilities), a test-only adapter and both Stripe and PayPal adapters. Support hosted checkout, status lookup, authenticated webhooks, exceptional reversals and reconciliation. Require at least one active provider when enabled. Support retirement without losing access to earlier transactions.
4. **Organizer checkout.** Show the receiving organization, final tax-inclusive price, credit quantity or pass days and resulting balance or expiration. Disclose final purchases and redemptions. Offer card, PayPal or both and allow switching methods on one purchase. Preserve purchase history and apply each purchase exactly once.
5. **Publication and schedule changes.** Apply [occurrence funding rules](../docs/billing.md#from-draft-to-published-event) on publication and changes to a published interval. Preserve existing redemptions and use pass coverage before spending a new credit. Retain the start-time lock and commitment safeguards. Keep participation checks independent of billing.

Before launch, rehearse payment recovery, disputes, duplicate-charge correction and provider replacement. Verify tax-inclusive reporting and reconciliation against processor exports. Exercise abuse protections without introducing feature tiers or commercial staffing limits. Defer cross-deployment transfers to phase 8.

## Personal balances and transfers

Personal checkout uses the existing providers and catalog. Exercise it with disposable fixtures while provider onboarding is deferred. The [personal transfer policy](../docs/billing.md#personal-workspace-transfers) applies to the next implementation.

- [x] Show **Purchasing for** and the resulting balance or expiry. Keep personal and organization balances and purchase history separate. Route provider returns to the purchasing workspace.
- [x] Allow only the personal owner to buy and review purchases. Create the workspace once on first checkout or draft, never on a price lookup.
- [x] Review credits, active pass expiry, pending purchases and cancellation returns before deletion. Require explicit acknowledgment and a fresh review after changes.
- [ ] Verify only the personal owner can transfer to an organization they can organize for.
- [ ] Move a positive quantity of available credits once. Reject overdrafts and duplicate effects on retry. Preserve the original purchase and record paired ledger entries. Verify a qualifying cancellation after event transfer returns one credit to the destination, even after rescheduling.
- [ ] Require existing or simultaneous destination pass coverage for each active non-credit occurrence, including an event underway. Accept an end exactly at expiry and reject one beyond it even with available credits. Never spend a credit during transfer.
- [ ] Extend active destination coverage or start from now using the exact remaining duration. Reject an expired source pass. Require prior cancellation or transfer of all active non-credit dates. Move any remaining required series with the pass, including their credit-funded dates. Leave unrelated events and credits in place.
- [ ] Race confirmation against publication, cancellation and permission changes. Force an audit write failure. Verify no partial move, duplicated time, changed purchase history or processor activity. In disabled and evaluation modes, move events without checking or changing balances.

## Acceptance checks

### Permissions and operational state

- With no administrator IDs configured, deny all complimentary grants. Verify that even an organization owner cannot grant credits or pass days without administrator authority. Require an actor, organization, time and reason. Verify that a grant creates no sale and that administrator status alone exposes no private event or volunteer data.
- Let an event-only manager authorized to publish spend one credit on that event. Deny purchases and access to organization purchase history. Verify organization isolation, including concurrent purchases by different organizers and retention after a purchaser leaves.
- Verify coverage and current balance reads issue no queries against either ledger and make no provider calls. Check that the application cannot update or delete ledger entries. Verify database constraints against negative balances, invalid organization references, duplicate fulfillment and duplicate redemption.
- Race two uncovered publications against one credit. Exactly one succeeds and records a redemption. Retry the winning action without spending again. Force an audit insert failure and verify the organization, event and purchase state roll back together for the relevant operation.
- Exercise 32-, 92- and 366-day passes across month ends, leap days and daylight saving transitions. Start missing or expired coverage at the current UTC instant. Concurrent extensions must add both durations once to the active expiration.

### Checkout and reconciliation

- Verify the same USD purchase history includes credits and passes at their original price and quantity after catalog changes. A $1 sale including tax charges exactly 100 cents. Verify period boundaries, final-sale terms and separate reporting for grants and payment reversals.
- In evaluation, verify organizers see future prices before publication, volunteers see no billing prompts, and no credit or payment records change. Verify existing events stay published when paid billing begins.
- With billing off, publish public and private events without checkout, billing UI, credit accounting or processor calls, even if a processor is configured. Reject billing with no active provider, including a retiring-only configuration. A test adapter cannot satisfy production configuration.
- Exercise Stripe alone, PayPal alone and both together on desktop and mobile. Verify that each method offers the same purchase terms and that card checkout requires no PayPal account.
- Run the same adapter tests against the test implementation and both provider sandboxes. Reject invalid notifications and mismatched amounts or currencies. Verify abandoned checkouts, retries, delayed callbacks and recovery through status lookup.
- Start one purchase with Stripe and retry through PayPal. Settle both attempts in either order and concurrently. Record both payments, grant the credits or pass once and flag the extra charge. Distinguish this from two separate purchases by different organizers.
- Retire one provider while the other stays active. Block new attempts through the retiring provider, reconcile late payments and route refunds and disputes to the original provider. After disabling it, verify no calls occur and existing balances, coverage and payment history remain intact.

### Publication and edits

- Enable billing with existing events and repeat after disabling it. Leave unchanged events and prior redemptions intact. Check a previously free event on a published interval change. Editing a description, job, shift, question or supply request and toggling signup must never spend a credit.
- Keep a draft indefinitely, move it and copy it. Reject new account and guest signups and organizer assignments against every unpublished occurrence, including through invitations, QR codes and direct API requests. Verify that publication alone cannot override closed signup or access restrictions.
- Start each organization with zero credits and no pass. Cover private and unlisted events with no shifts as well as public events.
- Publish separate dates in one series, including a three-day festival. Verify 24 elapsed hours across midnight and clock changes. Reject longer intervals. Concurrent publication and retries must never double-charge. Failed publication spends nothing. Verify a single credit return per cancelled credit-funded occurrence at least 24 hours before both scheduled starts. Test rescheduling in either direction, mixed series coverage, replay and the exact cutoff.
- Exercise an event ending exactly at pass expiration and one crossing it. Verify pass precedence, preserved credits, advance extensions, expiration without renewal and continued access to commitments.
- Postpone a credit-funded event just before it begins. Move a pass-funded event outside coverage with and without replacement funding. Reject changes into the past or changes to the interval once the event starts.
