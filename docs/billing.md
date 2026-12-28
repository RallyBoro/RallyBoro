---
title: "Event credits and prepaid passes"
---

# Event credits and prepaid passes

RallyBoro's planned hosted service charges organizations to publish events. Volunteers always participate for free. Every paid event includes the same features, whether public or private. The goal is a profitable side business at a price community organizers can afford. Covering operating costs is an acceptable outcome.

This is the agreed design for [phase 7](../roadmap/07-prepaid-billing.md). Billing has not shipped.

## Deployment policy

Billing is off by default. Hosts set their own prices and can offer Stripe, PayPal or both. The prices below apply to the planned hosted service.

| Billing | Active providers | Result |
| --- | --- | --- |
| Off | Any or none | Free operation without billing UI, accounting, payment checks or provider calls |
| On | None | Configuration error, including when all providers are retiring |
| On | Stripe only | **Pay with card** |
| On | PayPal only | **Pay with PayPal** |
| On | Stripe and PayPal | Offer both methods for the same purchase |

The planned deployment switches are `RALLYBORO_BILLING_ENABLED`, `RALLYBORO_STRIPE_ENABLED` and `RALLYBORO_PAYPAL_ENABLED`. Supply provider credentials separately through secrets or environment variables. An active provider needs valid configuration. The provider switches control new checkouts. A separate [retirement setting](#provider-lifecycle) must distinguish servicing existing payments from disabling all interaction.

There is no processor-free credit mode. Event visibility, access permissions, signup availability and notification eligibility remain independent of payment. Privacy safeguards, API rate limits and protections against automated creation and publication apply on every deployment. Keep notification volume restricted independently of purchases. No plan imposes commercial limits on volunteers, organizers, jobs or shifts. Organizers can still set staffing capacities.

## What organizers can buy

Show **Buy event credits** and **Buy a prepaid pass** separately. Identify the receiving organization, total one-time price and resulting balance or coverage dates before checkout. Neither product renews automatically. There is nothing to cancel and no automatic credit replenishment.

### Event credits

One credit publishes one occurrence. Unused credits never expire.

| Credits | One-time price (USD) | Per event |
| ---: | ---: | ---: |
| 1 | $1.00 | $1.00 |
| 5 | $5.00 | $1.00 |
| 10 | $9.00 | $0.90 |
| 25 | $20.00 | $0.80 |

### Prepaid passes

A pass covers unlimited events within its paid period, subject to abuse protections.

| Pass | Coverage | One-time price (USD) |
| --- | --- | ---: |
| Monthly | 1 calendar month | $4.99 |
| Quarterly | 3 calendar months | $12.99 |
| Annual | 12 calendar months | $39.99 |

A first pass or a pass purchased after expiration starts at purchase. Additional purchases extend current coverage consecutively, even when different organizers pay. For example, a monthly extension to coverage through August 31 covers September. A further quarterly extension covers October through December.

### Ownership and access

Any organization-level organizer can buy credits, purchase or extend a pass with their own funds, and view the organization's balance, coverage expiration and purchase history. Keep sensitive payment details private. An event-only management grant does not confer organization purchasing rights. The organization retains its purchases when the payer leaves.

Recurring billing is deferred. Revisit explicit opt-in and separate billing management permissions if customers request automatic renewal. Prepaid purchases need no dedicated billing role.

## Checkout and payment processing

After choosing a credit pack or pass, the organizer reviews the purchase and selects an available payment method. Card checkout through Stripe requires no PayPal account. PayPal customers can use their account directly. RallyBoro never requires linking a payment account to a volunteer or organization. Keep the price, recipient and benefits identical across methods.

### Provider responsibilities

RallyBoro owns the catalog, host prices, purchases, payment attempts, transaction history, organization credit and pass ledger, and publication decisions. Staffing checks coverage against that ledger without contacting a processor.

Each provider has a small adapter behind a common interface. It creates hosted checkout sessions, looks up payment status, authenticates and translates webhooks, issues refunds and reconciles transactions. Keep SDKs, credentials, provider-specific identifiers and error handling inside the adapter boundary. Store external references as opaque values alongside the originating provider. Adding a processor must leave credit, pass and publication rules unchanged.

### Purchases and attempts

A **purchase** records the organization, purchasing organizer, product, quantity or pass term, total and currency. A **payment attempt** records one checkout for that purchase. Changing payment methods starts another attempt on the same purchase. Retain the originating provider and external transaction ID permanently for each payment, even after the provider is disabled.

1. Confirm payment through an authenticated provider notification or status lookup. A browser redirect alone cannot grant credits or coverage. Match the payment to its attempt and verify the expected amount and currency.
2. Record the successful payment and grant the purchase in one transaction. Enforce one grant per purchase and deduplicate external transactions within each provider. Repeated, delayed or concurrent notifications must never grant a second credit pack or pass extension.
3. If a different attempt also succeeds, record the additional charge and flag it for resolution through its originating provider. Keep both payments visible to reconciliation. An abandoned or failed attempt grants nothing and cannot undo another attempt's success.

For example, an organizer starts a $9 card checkout for ten credits, then pays through PayPal. If the card charge also settles later, the organization receives ten credits in total. The additional charge needs review even though the ledger balance is correct.

### Provider lifecycle

| State | New checkouts | Existing transactions |
| --- | --- | --- |
| Active | Allowed | Process confirmations, refunds, disputes and reconciliation |
| Retiring | Hidden in checkout and rejected by the server | Continue servicing transactions through the original adapter, including late confirmations |
| Disabled | Unavailable | No provider interaction. Retain local history. |

When replacing a provider, activate its replacement before retiring the old one. Keep the retiring adapter's credentials and webhook handling available until outstanding transactions and refund and dispute obligations have been resolved. Switching providers leaves balances, pass dates and funded events intact. Turning all billing off stops all provider calls, so it cannot serve as a retirement period.

## From draft to published event

**Only published events with signup open can accept new registrations or assignments.** Enforce this on the server for every deployment. Drafts may remain unpublished indefinitely. Creating, copying, previewing or moving a draft never enables participation. Invitations, guest links, QR codes and direct API requests cannot bypass publication. A private event can be published without appearing in public search. Unpublishing closes signup.

On a billing-enabled deployment, apply these rules to each occurrence.

1. **Prepare for free.** Create accounts and organizations, draft events for any date, configure jobs and shifts, preview signup and reuse templates without payment. Creating an organization grants no free credits.
2. **Check the occurrence.** Each event lasts at most 24 elapsed hours. Each date added to a series starts as an independent draft with no inherited payment or publication history.
3. **Use pass coverage first.** The entire event must fit within paid coverage. An event may end exactly at the coverage boundary. Publication during a pass alone is insufficient. There is no grace period or assumed renewal.
4. **Otherwise use one credit.** Show the cost before publishing. If the event falls outside coverage, the organizer can use or buy a credit, purchase or extend a pass, or leave the event in draft. Consume a credit only on successful publication. Preserve unused credits when a pass starts or expires.
5. **Preserve commitments.** Expiration leaves published events, signup records and volunteer access intact. Future publications without pass coverage use credits. Unpublishing and republishing the same occurrence preserves its funding history. Deletion does not restore a credit.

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

Before the scheduled start, an organizer may correct or postpone the event without a cutoff, including for last-minute weather changes. Never move it into the past. Keep its identity and history. A credit follows its occurrence without another charge. For a pass-funded event, recheck the entire replacement interval and require an extension or a credit if uncovered. Leave the original schedule intact if coverage cannot be secured.

At the scheduled start, lock the published event's time interval permanently. Neither changing shifts nor unpublishing can extend or reset it. This lock concerns the event interval only. Keep staffing changes and cancellations visible to affected volunteers even without outbound notifications.

## Remaining decisions

- Specify how hosts configure retirement alongside the provider switches and how startup validation handles conflicting settings.
- Settle refund and dispute policies, duplicate-charge resolution, failed payment recovery and migration of purchased balances and coverage between deployments. Deletion alone never grants a refund.
- Specify the time zone and month-end arithmetic for pass expiration, including leap years and successive extensions.
- Map publication and the event interval to the staffing API, including private invitations and events with no shifts. Ensure a publishable event cannot bypass coverage by remaining unlisted.
