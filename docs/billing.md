---
title: "Event credits and prepaid passes"
---

# Event credits and prepaid passes

RallyBoro's planned hosted service charges hosts to publish events, whether they organize personally or for an organization. Volunteers always participate for free. Every paid event includes the same features, whether public or private. The goal is a profitable side business at a price community organizers can afford. Covering operating costs is an acceptable outcome.

This is the design for [phase 7](../roadmap/07-prepaid-billing.md). The [billing foundation](running.md#billing-foundation) implements accounting and administration. Organizer checkout supports Stripe and PayPal. The event save transaction enforces occurrence funding when billing is enabled. Keep payment collection disabled until launch checks pass.

## Deployment policy

Billing is off by default. Hosts set their own prices and can offer Stripe, PayPal or both. The prices below apply to the planned hosted service.

| Billing | Active providers | Result |
| --- | --- | --- |
| `DISABLED` | Any or none | Free operation without billing UI, accounting, payment checks or provider calls |
| `EVALUATION` | Any or none | Free publication with an organizer notice and a read-only pricing page. No provider calls or billing transactions. |
| `ENABLED` | None | Configuration error, including when all providers are retiring |
| `ENABLED` | Stripe only | **Pay with card** |
| `ENABLED` | PayPal only | **Pay with PayPal** |
| `ENABLED` | Stripe and PayPal | Offer both methods for the same purchase |

The following settings control deployment access and provider availability.

| Setting | Default | Purpose |
| --- | --- | --- |
| `RALLYBORO_BILLING_MODE` | `DISABLED` | Choose free operation, evaluation or paid publishing |
| `RALLYBORO_STRIPE_STATUS` | `DISABLED` | Stripe [provider state](#provider-lifecycle) |
| `RALLYBORO_PAYPAL_STATUS` | `DISABLED` | PayPal [provider state](#provider-lifecycle) |
| `RALLYBORO_SYSTEM_ADMINISTRATORS` | Empty | Comma-separated immutable user UUIDs authorized for [administrative grants](#system-administration) |

The [catalog settings](running.md#billing-foundation) configure credit packs and pass durations with tax-inclusive USD prices. Each provider accepts `ACTIVE`, `RETIRING` or `DISABLED`. Supply credentials separately through secrets or environment variables. When billing is enabled, validate credentials and configuration for active and retiring providers. A retiring provider cannot satisfy the active-provider requirement.

Evaluation is a deliberate deployment choice. Missing credentials or retiring the last active provider in paid mode must never silently start an evaluation. During evaluation, show a nonblocking notice when creating or publishing an event. Organization organizers can preview planned prices. Volunteers see no billing prompts. Unchanged published events remain valid after evaluation ends. The next publication or change to a published interval follows the current funding rules.

There is no processor-free credit mode. Event visibility, access permissions, signup availability and notification eligibility remain independent of payment. Privacy safeguards, API rate limits and protections against automated creation and publication apply on every deployment. Keep notification volume restricted independently of purchases. No plan imposes commercial limits on volunteers, organizers, jobs or shifts. Organizers can still set staffing capacities.

## What organizers can buy

Show **Buy event credits** and **Buy a prepaid pass** separately. Identify the receiving workspace, total one-time price and resulting balance or coverage dates before checkout. All prices are in USD and include any applicable sales tax. A $1 purchase costs the organizer exactly $1. Price changes apply only to new purchases. Neither product renews automatically.

Show the following terms before payment.

> Purchases are final. Cancel a credit-funded event at least 24 hours before both its original and current start to get the credit back. Event credits never expire. Prepaid passes do not automatically renew.

There is no customer refund workflow. Correct duplicate or erroneous charges and handle required reversals and chargebacks through the originating provider. Preserve the original payment and its correction in the audit history.

### Event credits

One credit publishes one occurrence. Unused credits never expire.

| Credits | One-time price (USD) | Per event | Extra credits per dollar |
| ---: | ---: | ---: | ---: |
| 1 | $1.00 | $1.00 | Baseline |
| 5 | $4.75 | $0.95 | 5.3% |
| 10 | $9.00 | $0.90 | 11.1% |
| 25 | $20.00 | $0.80 | 25% |

Compare credits per dollar against the single-credit offer. For example, $20 buys 25 credits in a pack or 20 individually. Hide the comparison when a host omits the single-credit offer.

### Prepaid passes

A pass covers unlimited events within its paid period, subject to abuse protections.

| Pass | Coverage | One-time price (USD) |
| --- | --- | ---: |
| Monthly | 32 days | $4.99 |
| Quarterly | 92 days | $13.99 |
| Annual | 366 days | $39.99 |

Display the duration alongside each pass name. Hosts configure durations as whole days. Each day is exactly 86,400 seconds. Use UTC instants for all calculations. Display local times for convenience.

On successful payment or an authorized grant, read the current expiration under the organization lock. Use the current instant if coverage is absent or expired. Otherwise extend the existing expiration. Add the purchased or granted duration once.

```text
base = max(now, pass_expires_at or now)
pass_expires_at = base + duration_days × 86,400 seconds
```

For example, a 32-day pass starting January 31, 2027 at 15:00 UTC expires March 4 at 15:00 UTC. An additional 92 days purchased before expiration extends coverage through June 4 at 15:00 UTC. The same rule applies across leap days, clock changes and purchases by different organizers.

### Ownership and access

In a personal workspace the owner controls purchases and billing history. In a shared organization, any organization-level organizer can buy credits, purchase or extend a pass with their own funds, and view the organization's balance, coverage expiration and purchase history. Keep sensitive payment details private. Permission to publish includes permission to spend an available organization credit on that occurrence. An event-only manager can redeem a credit when authorized to publish, but cannot buy products or inspect organization purchase history. The organization retains its purchases when the payer leaves.

Recurring billing is deferred. Revisit explicit opt-in and separate billing management permissions if customers request automatic renewal. Prepaid purchases need no dedicated billing role.

## Personal checkout

[Personal hosting](decisions/011-personal-hosting.md) uses the same catalog, pricing, pass durations and publication rules. **Purchasing for** identifies the receiving workspace before payment. A first checkout creates the personal workspace in the same transaction as the purchase and attempt. Only the personal owner can view its history or resume a pending purchase. Shared organizations keep their own balances.

Deleting the host account retires its personal workspace. Review unused credits, credits due back from cancellation, active pass expiry and pending purchases. Require explicit acknowledgment of loss without refund, including payments confirmed later. Deletion cannot stop a checkout already with a processor. A verified late settlement is recorded against the retired workspace and grants no usable benefit to another account. A change in balances or pending purchases invalidates the review.

## Personal workspace transfers

**Planned.** Only the personal owner may transfer resources to an organization where they can create events. Transfers are permanent, one-way and confined to the same deployment.

### Event eligibility

In paid mode, apply this table to each occurrence. An active occurrence is published, uncancelled and ends after the confirmation instant. This includes events already underway. Use the stored redemption flag, including for events originally published free. No change to an untouched event triggers a retroactive charge.

| Occurrence | Requirement for transfer |
| --- | --- |
| Draft, completed or cancelled | No destination funding check. Preserve status and any prior restoration. |
| Active with a redeemed credit | The redemption follows the occurrence. No new debit. |
| Active without a redeemed credit | The destination pass must cover the full interval under the ordinary coverage rule. Use its existing expiry or the resulting expiry in a simultaneous pass transfer. Ending exactly at expiry qualifies. |

Move the complete series or none of it. If any required date lacks coverage, explain which date is uncovered and leave ownership and balances unchanged. Do not offer a credit conversion, automatically debit credits or move a subset. The organizer may recreate the event separately under normal publication rules.

In `DISABLED` and `EVALUATION`, bypass transfer funding eligibility entirely. Keep permission and whole-series checks. Moving an event in either mode leaves financial balances and existing funding flags intact. No checkout or pass is required.

### Credits and remaining pass time

- **Available credits.** Move any positive whole quantity up to the personal balance. Debit the personal counter and credit the destination counter equally. Unused credits stay personal unless explicitly transferred. A qualifying later cancellation restores the redeemed credit once to the organization now hosting the event. Preserve the original and current start checks.
- **Active pass.** Transfer all unexpired time. At one UTC instant, calculate `remaining = personalExpiry - now`. Require a positive duration. Set the destination expiry to `max(now, destinationExpiry) + remaining`, treating a missing expiry as now, and clear the personal expiry. Preserve fractional days. No splitting, rounding, new purchase or renewal.
- **Outstanding events.** Before moving a pass, the owner can cancel blocking occurrences through the usual cancellation flow or move them to the destination. Include every still-active personal occurrence without a redeemed credit in the same transaction as the pass, expanding each to its entire series. Check the resulting expiry before committing. Independent credit-funded events can stay personal. Credit-funded dates in mixed series move with their series.

For example, 32 days of destination coverage plus 287 days and six hours remaining on a personal pass gives 319 days and six hours. A series with a credit-funded date and an active non-credit date ending one minute beyond that expiry cannot move. No pass time or event changes hands.

### Atomic confirmation

Use the billing service and existing transactional locking conventions. Lock both workspaces in stable order and recheck permissions, balances, all affected dates and the confirmed scope. Reject stale previews and prevent duplicate effects on retry. Commit ownership changes, balance updates and audit entries together or roll them all back. Record paired transfer entries in the appropriate credit or pass ledgers with a common transfer reference. Keep the counters and expiry authoritative. Preserve original purchase, payer, processor and sales records. A transfer produces no revenue, refund or processor call.

## System administration

Only deployment-configured system administrators may grant credits or add pass days without payment. A missing or empty administrator list grants nobody this authority. Creating an account or owning an organization never grants system administration. Database-managed administrator roles can wait.

Allow administrators to find an organization, inspect its billing history and grant a positive number of credits or pass days. Require a reason and record the administrator, organization, timestamp, action and change in immutable audit history. A grant creates no purchase, payment attempt or sales revenue. Administrator status alone grants no access to private events, volunteer details, publication or organization management.

## Checkout and payment processing

After choosing a credit pack or pass, the organizer reviews the purchase and selects an available payment method. Card checkout through Stripe requires no PayPal account. PayPal customers can use their account directly. RallyBoro never requires linking a payment account to a volunteer or organization. Keep the price, recipient and benefits identical across methods.

### Provider responsibilities

RallyBoro owns the catalog, prices, purchases, attempts and publication decisions. A [coverage check](#operational-billing-state) reads the organization and occurrence directly. It never calls a processor or queries either activity ledger.

Each provider has a small adapter behind a common interface. It creates hosted checkout sessions, looks up payment status, authenticates and translates webhooks, issues refunds and reconciles transactions. Keep SDKs, credentials, provider-specific identifiers and error handling inside the adapter boundary. Store external references as opaque values alongside the originating provider. Adding a processor must leave credit, pass and publication rules unchanged.

### Processor calls and recovery

The internal `Payments` service commits a new attempt before requesting hosted checkout. The adapter uses its UUID as a processor idempotency key and includes it in the checkout metadata. It returns an opaque checkout reference and an HTTPS redirect. A timeout can leave a pending attempt without a checkout reference. No processor call holds a database transaction open.

A verified checkout notification can attach a missing checkout reference. A conflicting reference is rejected. Stripe can also find a successful PaymentIntent using the attempt UUID in its metadata. PayPal requires an order ID for lookup. If the creation response is lost, the attempt stays pending until an authenticated order notification supplies the reference and the attempt UUID from the purchase unit. Never create a replacement order during reconciliation.

For PayPal, check the approved order's ID, intent, attempt UUID, amount and currency before capture. Use a distinct stable request ID for capture and for refunds. Only a completed capture or paid Stripe payment is eligible for fulfillment. Browser returns and buyer approval alone grant nothing.

Adapters authenticate the original webhook bytes and headers before returning a normalized result. Ignore unrelated authenticated events. Reject invalid signatures. Lookups must identify the requested attempt. Both paths use the same settlement transaction and can run concurrently. Reconciliation currently runs on demand for one attempt at a time.

For a duplicate charge, the internal correction operation requests a full reversal from the original processor with a stable idempotency key. Store the confirmed reversal ID and time alongside the original charge. Replays preserve the first confirmation. A reversal received before settlement must be retried. Reversals do not automatically claw back benefits. Partial corrections, dispute handling and operator workflows remain open.

### Purchases and attempts

Use one `purchase` table for both products and one `payment_attempt` table for their checkouts. Store reporting fields in typed columns. Money belongs to purchase and payment records. Organizations hold credits and time, with no cash balance.

| Record | Columns and meaning |
| --- | --- |
| `purchase` | ID, organization ID, purchaser ID, product type (`EVENT_CREDITS` or `PASS`), positive quantity (credits or days), `amount_cents` (integer), `currency` (USD), nullable `tax_cents` included in the total, status, creation and completion timestamps |
| `payment_attempt` | ID, purchase ID, provider, external transaction reference, expected and collected amounts in integer cents, currency, status, creation and settlement timestamps, failure or reversal details |

Snapshot the agreed quantity and price at checkout. Retain them after rates or durations change. Changing payment methods creates a new attempt for the same purchase. Permanently retain the originating provider and external transaction ID for every payment.

1. Confirm payment through an authenticated provider notification or status lookup. A browser redirect alone cannot grant credits or coverage. Match the payment to its attempt and verify the expected amount and currency.
2. Record the successful payment and grant the purchase in one transaction. Enforce one grant per purchase and deduplicate external transactions within each provider. Repeated, delayed or concurrent notifications must never grant a second credit pack or pass extension.
3. If a different attempt also succeeds, record the additional charge and flag it for resolution through its originating provider. Keep both payments visible to reconciliation. An abandoned or failed attempt grants nothing and cannot undo another attempt's success.

For example, an organizer starts a $9 card checkout for ten credits, then pays through PayPal. If the card charge also settles later, the organization receives ten credits in total. Flag the additional charge for reversal. Replaying a notification for the same charge requires no reversal.

### Provider lifecycle

| State | New checkouts | Existing transactions |
| --- | --- | --- |
| Active | Allowed | Process confirmations, refunds, disputes and reconciliation |
| Retiring | Hidden in checkout and rejected by the server | Continue servicing transactions through the original adapter, including late confirmations |
| Disabled | Unavailable | No provider interaction. Retain local history. |

When replacing a provider, activate its replacement before retiring the old one. Keep the retiring adapter's credentials and webhook handling available until outstanding transactions and refund and dispute obligations have been resolved. Switching providers leaves balances, pass dates and funded events intact. Turning all billing off stops all provider calls, so it cannot serve as a retirement period.

## Operational billing state

| Field | Type and initial value | Purpose |
| --- | --- | --- |
| `organization.event_credits` | Integer, zero | Available event credits |
| `organization.pass_expires_at` | Nullable timestamp with time zone, null | Single UTC expiration instant |
| `event.credit_redeemed` | Boolean, false | Records whether this occurrence redeemed a credit |
| `event.credit_restored` | Boolean, false | Records the one-time return on cancellation |

These fields are authoritative. Do not sum ledger entries, search for the last extension or rebuild balances during normal operation. Reading coverage costs the same regardless of history length.

### Transactional writes

Only the application’s `BillingService` changes these fields. It owns credit redemption and restoration, paid credit and pass fulfillment, and administrator grants. Use [typed JPA transactions and pessimistic locking](decisions/005-jpa-persistence.md#transactions-and-locking). Application code writes the audit records explicitly, without database triggers.

| Operation | State change | Append-only audit record |
| --- | --- | --- |
| Apply credit purchase | Increment the organization counter by the purchased quantity | Credit ledger entry with positive delta and purchase ID |
| Redeem a credit | Decrement once and set the occurrence flag | Credit ledger entry with delta −1 and event ID |
| Cancel an eligible event | Increment once and set the restoration flag | Credit ledger entry with delta +1 and event ID |
| Apply pass purchase | Extend the single expiration using the purchased days | Pass ledger entry with purchase ID, days, previous and new expiration |
| Grant credits or pass days | Apply the corresponding increment or extension | Matching ledger entry linked to the administrator and required reason |

Record the organization, action, actor, UTC timestamp and source reference on each ledger entry.

Lock the organization first, then the affected events in stable ID order for publication, rescheduling or cancellation. Refresh locked rows before checking permissions, revisions, funding and available credits. Before redeeming, verify that the occurrence has no prior redemption and the counter is positive. For a purchase, serialize fulfillment against the purchase record as well. Commit the state change, any publication or schedule change, purchase fulfillment and corresponding audit writes in the same database transaction. If any write fails, roll back all local changes. Reconcile an external payment that already settled by retrying the same purchase safely.

Flyway migrations enforce nonnegative credit balances, valid organization references, one fulfillment per purchase across both products and at most one debit and one restoration per event. Preserve both entries. Use database permissions to allow the runtime role to append and read ledger entries while denying updates and deletes. Corrections append a new entry with its reason.

### Reporting and reconciliation

Use `credit_ledger` and `pass_ledger` only for audit, reporting and reconciliation. Report completed purchases by completion time from the start of the requested period up to, but excluding, the start of the next period. Count each purchase once and separate included tax where recorded. Compare provider transaction IDs and settled amounts with processor exports to identify fees, duplicate charges, reversals and timing differences. Report complimentary grants separately from sales.

## From draft to published event

**Only published events with signup open can accept new registrations or assignments.** Enforce this on the server for every deployment. Drafts may remain unpublished indefinitely. Creating, copying, previewing or moving a draft never enables participation. Invitations, guest links, QR codes and direct API requests cannot bypass publication. A private event can be published without appearing in public search. Publication is permanent. Closing signup preserves existing commitments.

Drafting, copying and previewing remain free. A new organization has zero credits. Each series occurrence is independent and copies inherit no funding or publication history.

For publication and scheduling, check funding only on **first publication or a change to a published event's start or end instant**. The planned [transfer check](#personal-workspace-transfers) only validates eligibility and cannot redeem a credit. Apply the same publication rule to private, public and unlisted events, including events with no shifts. Editing a draft defers the check until publication. Closing or reopening signup and editing descriptions, jobs, shifts, supplies or questions never trigger a billing check by themselves.

1. In `DISABLED` or `EVALUATION`, skip funding entirely. If `credit_redeemed` is true, the occurrence is already covered, including after rescheduling.
2. Otherwise use an active pass if it covers the entire event interval. An event may end exactly at expiration. There is no grace period or assumed renewal. Leave the credit counter and redemption flag unchanged.
3. Otherwise show the cost before committing the action. Redeem one available credit atomically with successful publication or the interval change. If uncovered, leave the draft or original published schedule intact. An organization organizer can buy credits or extend the pass.
4. Capture the original scheduled start in UTC at first publication. Rescheduling never changes that value.

Cancelling a credit-funded occurrence at least 24 elapsed hours before **both** its original and current start returns one credit. Exactly 24 hours qualifies. Moving a date later cannot reopen the window. Moving it earlier can shorten the window. Evaluate each date at confirmation. In the cancellation transaction, increment the organization balance, mark the credit restored and append a +1 ledger entry alongside the original debit. Cancelling a shift, withdrawing a booking or deleting a draft returns nothing. Free and pass-funded events return nothing. Cancellation never extends a pass or issues a monetary refund.

Enabling or re-enabling billing never charges existing events retroactively. Treat events published while billing was off as valid at publication with `credit_redeemed = false`, unless they already redeemed a credit. Preserve existing counters, expirations and redemption flags across configuration changes. Pass expiration leaves unchanged events, signup access and commitments intact. Apply the normal rules at the next published interval change.

If coverage ends at midnight starting July 1, a June 30 event ending at midnight is covered. A June 30 event ending at 2 AM on July 1 requires a credit or extended coverage.

## Scheduling and rescheduling

Default to the organizer's local time zone and retain the event's named time zone for display and future overrides. Store timestamps as UTC instants. Measure the interval from event start to end in UTC, including gaps between shifts. All shifts must fit inside it. A local midnight-to-midnight interval can span 23 or 25 hours at a daylight saving transition. The 86,400-second maximum still applies.

| Schedule without pass coverage | Credits at standard price |
| --- | ---: |
| One event from 4 AM to 4 AM the next day, exactly 24 elapsed hours | 1 ($1) |
| Five separate events on the same Saturday | 5 ($5) |
| Three-day festival with three daily occurrences | 3 ($3) |
| Twelve weekly occurrences in one series | 12 ($12) |

Split longer schedules into separate occurrences in a series. Crossing midnight alone incurs no extra charge.

Before the scheduled start, an organizer may correct or postpone the event without a cutoff, including for last-minute weather changes. Request [reconfirmation](volunteer-signup.md#schedule-changes) for affected bookings and supplies in the same transaction. A failed funding check leaves the schedule, queues and notices unchanged. Never move it into the past. Keep its identity and history. A credit follows its occurrence without another charge. For a pass-funded event, recheck the entire replacement interval and require an extension or a credit if uncovered. Leave the original schedule intact if coverage cannot be secured.

At the scheduled start, lock the published event's time interval permanently. Changing shifts cannot extend or reset it. This lock concerns the event interval only. Keep staffing changes and cancellations visible to affected volunteers even without outbound notifications.

## Remaining decisions

- Define operational procedures for duplicate charges, failed payments, disputes and required reversals, including cases where benefits have already been used.
- Verify tax treatment and reporting requirements before accepting payments. Keep advertised prices tax-inclusive.
- Settle cross-deployment transfer of purchased balances, history and coverage during [phase 8](../roadmap/08-deployment-and-portability.md).
