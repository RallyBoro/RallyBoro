---
title: "Phase 2 \u2014 First staffing workflow"
---

# Phase 2 — First staffing workflow

## Delivered pilot

The [initiative 2 verification record](../docs/initiative-2-verification.md) documents the controlled synthetic-data pilot delivered in PR #16. The [pilot decisions](../docs/decisions/003-staffing-pilot.md) describe its original limits. [Phase 3](03-broader-participation.md) now supports self-service accounts, organizations, invitations, guest access and optional contact sharing.

## Pilot workflows

| Screen | What a tester can do | Delivery issue |
| --- | --- | --- |
| Organizer events | See the organization’s events, dates, and open/closed state; create or return to an event. | #11 |
| Event and staffing editor | Set event details/timezone, add jobs and shifts with capacity, save changes, and deliberately open or close signup. | #11 |
| Volunteer event page | Follow an event link, understand available shifts and remaining places, and receive a clear confirmed or rejected signup result. | #12 |
| My registrations | Review current commitments and cancel an authorized registration. | #13 |
| Organizer coverage | See filled/unfilled places, inspect authorized assignments, and assign or remove a volunteer. | #14 |

The responsive React/TypeScript interface uses generated operation types and the [GraphQL API](../docs/decisions/002-graphql-and-interactive-ui.md). PostgreSQL persists staffing records. Browser and agent requests share server-side permission and scheduling checks.

## Regression walkthrough

Starting with an empty organization, an organizer creates a dated event with two jobs and several shifts, saves it, reloads it, and opens signup. A second account with access to the event follows the link and takes an available shift. The organizer sees coverage update; the volunteer finds the commitment under My registrations and cancels it; both views show the freed capacity. Repeat representative interactions at mobile and desktop widths. Use synthetic identities and an isolated deployment. See the [browser verification guide](../docs/running.md#frontend-and-browser-verification).

## Completion evidence

- Two concurrent requests for the last slot yield at most one assignment; repeated submissions do not create duplicates.
- A volunteer can review/cancel only authorized registrations; an organizer cannot access another organization's data.
- Cancellation frees capacity, and organizer assignment follows the same capacity/conflict rules.
- Closed or inaccessible events reject signup server-side. Public-facing views expose no private contacts or participant roster by default.
- The full workflow is usable on mobile and desktop, survives restart, and can be exercised through the documented API.

## Implementation issues

[Initiative #2](https://github.com/RallyBoro/RallyBoro/issues/2) built on the runnable foundation.

- [#9: docs: define controlled-pilot access, identity, and privacy rules](https://github.com/RallyBoro/RallyBoro/issues/9)
- [#10: feat: integrate authentication and organization permissions](https://github.com/RallyBoro/RallyBoro/issues/10)
- [#11: feat: create dated events with jobs and shifts](https://github.com/RallyBoro/RallyBoro/issues/11)
- [#12: feat: browse pilot events and register for shifts](https://github.com/RallyBoro/RallyBoro/issues/12)
- [#13: feat: review and cancel personal registrations](https://github.com/RallyBoro/RallyBoro/issues/13)
- [#14: feat: manage coverage and organizer assignments](https://github.com/RallyBoro/RallyBoro/issues/14)
- [#15: test: verify and release the controlled staffing pilot](https://github.com/RallyBoro/RallyBoro/issues/15)

## Added prerequisite issues

- [#17: Select interactive typed frontend and GraphQL client](https://github.com/RallyBoro/RallyBoro/issues/17)
- [#18: Establish shared GraphQL API and schema contract](https://github.com/RallyBoro/RallyBoro/issues/18)
