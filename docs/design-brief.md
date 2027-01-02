---
title: "RallyBoro \u2014 Product and Architecture Design Brief"
---

# RallyBoro — Product and Architecture Design Brief

**Working draft 0.9 · January 1, 2027 · For discussion**

RallyBoro helps organizers staff community events and helps volunteers find and manage shifts, with equal importance given to mobile and desktop experiences. It is designed for occasional use, low operating cost, private contact information, and deployment in infrastructure chosen by the operator.

The first product focus is **volunteer staffing and signup**. Committee planning and task management are a later expansion. This brief consolidates the current direction into a standalone review document. Requested capabilities are distinguished from proposed delivery scope and unresolved decisions. Java and Spring Boot are the prototype direction; the remaining stack choices and first-release feature boundary are open.

## 1. Purpose and audience

Small nonprofits and community groups need to organize staffing without expensive per-user subscriptions or complex project-management tools. Organizers need a clear picture of available shifts and remaining capacity. Volunteers need a simple way to participate, cancel, and return to their commitments.

The intended experience is useful on its own for one event, supports organizations running related events, and retains reusable structure and history over time. The source will be open, and people must be able to move their data between independently operated deployments.

Primary participants are volunteers, people registering on behalf of others, event organizers, organization managers/members, and deployment operators. Automated clients and agents are also supported clients, subject to the same permissions and privacy rules as people. Any signed-in user can create an organization; permissions then apply to each organization/event rather than to a global user role. Organization creation does not require operator bootstrap. Exact permission grants and delegation rules remain to be defined for the signup product.

## 2. Project principles

1. **Mobile and desktop are equally important.** Signup and organizer workflows must work well on both. Adapt layouts and interactions to each device without treating either experience as secondary.
2. **API first and agent friendly.** Core actions should be available through a documented GraphQL application API. The interface and automated clients use the same business rules and authorization boundaries.
3. **Contacts are private by default.** All contact information is encrypted at rest. Stakeholders propose a scoped exception for volunteer-authorized phone sharing, including an event-required disclosure option and remembered permission for the same organizer. This policy is under discussion; it does not grant unrestricted access or permission to disclose email addresses. APIs, reports, integrations, and migration tools must enforce the eventual consent boundaries.
4. **Communication is controlled and accountable.** Volunteers can inspect commitments without granting notification permission. Contact disclosure and notification permission are separate, and abuse controls remain necessary.
5. **Simple, economical operation.** Minimize administration and ongoing infrastructure cost. Core event functionality must work without a payment system. Hosts may opt into prepaid billing with their own rates and at least one active payment provider. Delivery and abuse controls remain necessary regardless of pricing.
6. **Open source and portable data.** Support independent deployment and practical migration of personal and organization data, including history and templates. Apache-2.0 and MIT are candidates; the license remains undecided.
7. **Reuse without surprising changes.** New occurrences can start from a common baseline. Editing one occurrence must not silently change its siblings, and template edits must not silently change existing events.
8. **Build in small slices.** Begin with staffing/signup. Preserve room for committee planning without building a general project-management suite or speculative infrastructure.

## 3. Design goals and evidence of success

| Goal | Evidence to seek in early evaluation |
| --- | --- |
| Simple volunteer participation | A person can open a shared event on mobile or desktop, understand the available shifts, and complete an authorized signup without organizer assistance. |
| Useful organizer control | An organizer can create staffing needs, inspect coverage, manage assignments, and extend a series on both mobile and desktop. |
| Reliable staffing records | Concurrent requests or approvals cannot overfill a shift; pending approval requests do not reserve places; retries do not duplicate registrations; overlap rules are enforced consistently. |
| Contact privacy and consent | Contacts are private by default. If phone sharing is adopted, only authorized recipients within the volunteer's consent scope can access the number; notification permission does not implicitly permit disclosure. |
| Safe event preparation | Newly created series occurrences remain hidden and reject signups until explicitly enabled through authorized controls. |
| Practical reuse | An occurrence can vary its shifts and capacity while retaining its relationship to the series and original baseline. |
| Independent hosting | Another operator can deploy the application with documented configuration and replace external providers through defined interfaces. |
| Meaningful portability | A representative organization and personal history can be exported and imported into another deployment without losing relationships or exposing protected contacts. |

These are qualitative acceptance goals, not yet a complete test plan or quantified service-level targets.

## 4. Core concepts

[Personal hosting](decisions/011-personal-hosting.md) extends event coordination to individuals. A host can organize a potluck with supplies alone, staff an event with shifts or use both. The same event and billing services support personal and organization workspaces. The host can hand a whole event or series and eligible prepaid resources to an organization they organize for. These changes are planned.

| Concept | Meaning |
| --- | --- |
| Personal workspace | A single account’s hosting context, created on first use and backed by the organization infrastructure. |
| Organization | A context for membership, invitations, event management, and shared access. An organization is distinct from the deployment hosting it. |
| Event template | A reusable blueprint for event details and staffing structure; it is not a dated signup opportunity. |
| Event series | Related events whose local start dates fit in a [12-month window](volunteer-signup.md#planned-series-duration-limit) from the earliest occurrence. A new series can reuse a template. |
| Event / occurrence | One dated event in a series with its own settings, jobs, shifts, registrations and visibility/signup controls. A series may contain a single occurrence. |
| Job | A staffing role with a name, description, and eligibility information. |
| Shift | A job at a date and start/end time, with a staffing capacity. One job may have many shifts. |
| Volunteer profile and participant | The person managing their details and the person actually participating may differ, such as a parent registering children. |
| Registration | A confirmed shift assignment and its subsequent history. Only confirmed places consume capacity. |
| Shift queue entry | One participant’s application and review status, original request time and promotion preference. A participant awaiting review or capacity holds no place. |
| Contact information | Protected volunteer details, with a scoped phone-sharing exception under discussion. Collection, verification, organizer disclosure, and notification delivery are separate concerns. |

A series starts from an initial template or first event. Each occurrence receives its own starting structure and can then be adjusted independently, including the number of shifts and staffing capacity. Newly added occurrences default to **hidden with signup disabled**.

Visibility, authorization, signup availability, and optional credit requirements are separate concepts. A private event does not inherently require payment. Whether hidden events are inaccessible or merely unlisted, and how links authorize private access, remain design decisions.

For example, a group could establish a recurring food-distribution series from a first event. A later occurrence could need three shifts instead of two. That adjustment would affect the later occurrence alone. Whether future additions use the original baseline or an explicitly updated baseline must be settled before implementation.

## 5. Requested feature support

The following captures product direction. Delivery boundaries are still being negotiated.

The first phase-3 implementation slice adds local username/password accounts and offline recovery without an external provider, stable account IDs with separate identity mappings for later OIDC linking, self-service organizations, scoped permissions, and shareable invitations. See [decision 004](decisions/004-local-accounts-and-scoped-access.md). An optional phase-3 slice adds public browsing and proximity discovery, disabled by default; see [decision 006](decisions/006-public-event-discovery.md). Private-event attendee invitations now support account-based participation without organization membership or management grants; see [decision 007](decisions/007-private-event-attendee-invitations.md). Explicitly guest-enabled invitations now support account-free participation through private event-scoped return keys; see [decision 008](decisions/008-guest-return-links.md). Email-based access/recovery is required when a provider is configured, with implementation tracked separately in #27. Dependent management, contact disclosure, and delivery channels remain separate follow-ups.

| Area | Requested support | Decisions still needed |
| --- | --- | --- |
| Event creation and sharing | Public/private events; share links/QR codes and organization-context sharing, independent of payment. | Meaning of private access and sharing permissions. |
| Local public-event discovery | Search for public events by proximity to a location on mobile, desktop, and through the API. Private/hidden events remain excluded. | Initial boundary: anonymous/current-deployment browsing, explicit listing, optional device/manual search coordinates, manual venue coordinates, bounded dates/radius, no saved search location. City/address lookup remains future work; see decision 006. |
| [Optional billing](billing.md) | Organization-owned credits and passes, one-time purchases and coverage per published occurrence. | Dispute handling, payment recovery and cross-deployment transfers. |
| Organization access | Any signed-in user can create an organization and manage/invite within it; organization/event-scoped permissions, membership, and event creation. Owners can add equal co-owners or transfer ownership to managers. | Event ownership and personal versus organization ownership. |
| Staffing | Immediate signup by default. Independent approval and waitlist settings on jobs with shift overrides. One queue feeds confirmed registrations. | Policy changes with active requests, retention and changes after signup. |
| [Supply signups](volunteer-signup.md#supply-signups) | Request item, quantity, type and optional description. Commit consumables per event. Durable items can cover one, selected or all remaining dates, with later withdrawals by date. Commitments cannot exceed the unfilled quantity on any selected date. | — |
| [Qualification questions](volunteer-signup.md#custom-qualification-questions) | Optional informational questions on jobs and shifts only. Shifts inherit job questions. Volunteers can confirm prior answers within a series. | Response requirements, visibility and retention. |
| Volunteer access | Public-link participation without a required account, optional sign-in, and registering others. Proposed phone sharing can be voluntary or required by an event, with optional remembered organizer permission. | Verification, secure return access, group capacity, consent scope/revocation, recipient changes, and guardian/dependent contact handling. |
| Templates and series | Create related occurrences from a template or first event; add later occurrences and customize each independently. | Baseline/version updates, date/time adjustment, and series-wide controls. |
| Communication | Automatic promotion confirmations and opt-in cancellation and schedule change email. Optional Web Push for significant changes. Calendar reminders stay with calendar apps. | Device support, delivery limits and subscription lifecycle. |
| Calendars | [Implemented calendar tools](api.md#personal-calendars) include iCalendar downloads, private account feeds and Google Calendar and Outlook links. | Verify refresh and cancellation behavior as scheduling evolves. |
| Portability | Import/export personal and organization data between deployments, including history and templates. | Format/versioning, identity matching, conflict resolution, authority to migrate, and protected contact transfer. |
| Operational outputs | Retain the need for rosters, coverage reports, check-in sheets, hours, printable schedules, and CSV outputs. | Which outputs are essential first. No unauthorized contact disclosure; whether phone-sharing consent permits exports remains open. |

Slack, Discord, and BAND integrations for owners are exploratory possibilities, not release commitments. Calendar integration does not imply two-way synchronization or an in-app calendar interface.

### Stakeholder feedback: contact sharing and approval

**Phone-sharing proposal.** An event could offer phone disclosure to authorized managers or require it as a clearly stated condition of signup. A volunteer could separately choose to remember permission for the same organizer, rather than being prompted repeatedly. Declining required disclosure would mean not signing up for that event; storing a phone number must not silently authorize sharing it. Define whether the organizer is an individual or organization, who can see the number, what happens when managers change, withdrawal of permission, exports, and dependent/guardian details. The earlier blanket no-contact-sharing rule is the baseline being reconsidered, not an unconditional restriction alongside an already approved exception.

**Reminders and significant changes.** [Phase 4](../roadmap/04-staffing-controls.md) queues automatic promotion confirmations and separately opted-in cancellation and schedule notices in the same transaction as the staffing change. [Phase 6](../roadmap/06-notifications-calendars-outputs.md) can reuse it for separately opted-in Web Push. Keep status accessible without notifications. Verification, guest access and recovery mail remain separate.

**Approvals and waitlists.** The [unified shift queue](volunteer-signup.md#shift-approvals-and-waitlists) tracks review and capacity independently. Approval may confirm a place or leave the participant waiting. Automatic promotion requires opt-in, verified email, configured delivery and enough time before shift start. Manual promotion requires the organizer to confirm the volunteer agreed. Both paths enforce capacity and overlap rules atomically.

### Core product versus hosting policy

The open-source product is deployable independently of any particular commercial offering. Most internal-use deployments are expected to use no payment system. They must be able to operate public/private events without configuring a processor or maintaining a credit balance.

[Event credits and prepaid passes](billing.md) are planned for hosts that explicitly enable billing and configure at least one active payment provider. Enabling billing without an active provider is a configuration error. With billing off, omit billing controls, accounting and payment checks entirely.

Any organization-level organizer can make one-time purchases for the organization. Volunteers always participate free. Drafts are free and cannot accept signups or assignments. Anyone authorized to publish an occurrence may spend one organization credit if it has no prior redemption and a pass does not cover its full interval. Only configured system administrators may grant credits or pass days without payment. Public and private events have the same price and features. Recurring billing is deferred.

Offer Stripe card checkout and PayPal independently or together. Each [payment provider adapter](billing.md#provider-responsibilities) handles its own checkout and transaction lifecycle. RallyBoro tracks multiple payment attempts against one purchase and grants credits or extends a pass only once. Retiring a provider preserves existing transactions and organization balances.

Use [organization balances and event funding](billing.md#operational-billing-state) for coverage. The billing service updates these fields and appends audit records in one transaction. Keep processor calls and ledger queries out of staffing checks. Visibility, discovery and notification eligibility remain separate from billing. Privacy and abuse protections apply on every deployment.

## 6. Proposed initial delivery sequence

**Proposal for discussion, not an approved MVP checklist.** The smallest useful path is:

1. **Define access and privacy rules.** Resolve public/private event access, account-free management, organization permissions, notification eligibility, and the minimum verified-contact behavior.
2. **Deliver one staffing workflow.** Organizer creates an event and jobs/shifts; volunteer opens the event, signs up, reviews their registration, and cancels; organizer sees coverage and manages assignments. Validate usability on mobile and desktop, capacity, authorization, and contact protection through the same API used by clients.
3. **Add organizational reuse.** Support invitations and organization sharing, templates/series, adding hidden occurrences, and independent adjustments. Decide whether these are part of the first public release or the next slice.
4. **Prepare the hosted site.** Verify deployment and recovery for the hosted service. [Prepaid billing](../roadmap/07-prepaid-billing.md) can proceed alongside Web Push once event scheduling and publication are ready.
5. **Support independent hosts.** After billing and public launch, deliver [independent deployment and portability](../roadmap/08-deployment-and-portability.md).

An internal deployment must not depend on payment setup to validate the staffing workflow. A host that chooses to charge must enable billing and configure at least one active payment provider. Messaging requires privacy, verification, cost, and abuse controls regardless of payment status. Any host that disables public-event notifications must settle secure return access without assuming notification exceptions.

Committee tasks, comments, planning sections, and reviewed template improvements remain later planning work. Native apps, complex offline synchronization, advanced scheduling, and broad third-party integrations are not initial commitments.

## 7. Broad architecture

**Prototype direction: Java and Spring Boot, self-hosted on the maintainer's infrastructure with access through Tailscale.** This reflects the maintainer's strong familiarity with Java and Spring Boot. The build foundation targets Java 25 with Spring Boot 4.2.0 dependency management and Maven 3.10.1 through a checked-in Maven Wrapper. PostgreSQL, JDBC/Flyway, an interactive React/TypeScript client over Spring GraphQL, and Docker Compose application packaging are selected for the foundation. See the [foundation decisions](decisions/001-foundation.md) and [running guide](running.md). PostgreSQL deployment and credentials are independently managed infrastructure outside project commits. Tailscale specifies network access rather than the application runtime; public exposure and the host setup remain to be defined. Managed-cloud hosting and scale-to-zero are not prerequisites for learning from the prototype. Another implementation language can be considered afterward if warranted; a rewrite is not required or planned by this decision.

The following logical boundaries are proposed within one maintainable application. They do not require separate services.

| Boundary | Responsibility |
| --- | --- |
| Mobile and desktop interface | Event discovery/access, signup, personal registrations, and organizer management, with equal importance given to mobile and desktop usability. A responsive web experience is the current product direction; installation and notification details need validation. |
| Application API | GraphQL for browser users, agents, and integrations; a schema contract for the interface, agents, and integrations; input validation, consistent errors, authorization, and safe retry behavior. |
| Identity and authorization | Separate authentication from permissions; scope actions to the relevant person, event, or organization. Use established identity components rather than custom authentication protocols. |
| Event and staffing domain | Organizations, templates, series, occurrences, jobs, shifts, registrations, waitlists, visibility, and signup availability. Enforce capacity and business invariants at the server. |
| Deployment policy and optional billing | Check funding on publication and published interval changes. Keep provider calls and host pricing outside staffing logic. |
| Contact protection and notifications | Encrypt contacts, track verification and scoped disclosure consent, authorize manager access, and enforce preferences and abuse controls for any future alerts. |
| Persistence and background work | Durable domain records, migrations, historical attribution, and reliable deferred work where needed. Prefer a model that preserves relationships and supports atomic capacity changes; storage technology remains open. |
| External adapters | Replaceable interfaces for identity, app notifications, calendar outputs, optional payment processors, and later integrations. Built-in SMS is not part of the preferred initial scope; verification channels remain open. Authenticate applicable provider callbacks. |
| Portability and operations | Versioned import/export, backups and restore, deployment configuration, protected operational logging, and migration verification. |

The controlled staffing pilot implements an interactive React/TypeScript frontend using the shared GraphQL API, strict typing, and schema-derived operation types. It replaces the temporary initiative-1 Thymeleaf shell; see [decision 002](decisions/002-graphql-and-interactive-ui.md).

The principal request flow is: a client calls the API; the application authorizes the action and enforces domain rules; durable storage records the result; eligible follow-up work goes through controlled adapters. A client never receives privileged database access or decides authorization for itself.

A notification request refers to a volunteer or registration. Before delivery, the application checks sender scope, event eligibility, volunteer preferences, and abuse policy. Any proposed organizer access to a phone number needs its own scoped disclosure permission; it is not a side effect of notification delivery. Provider access to delivery identifiers is a separate trust relationship from organizer contact access.

## 8. Data protection and deployment portability

Organization boundaries must be enforced for people and agents. Being authenticated must not automatically grant organization access. Public pages should expose event details and appropriate capacity information; participant-name visibility remains open, and minor names must never be public.

At-rest encryption requires an explicit key-management design. Application-level protection, infrastructure encryption, logging, backups, operational access, and recovery must be evaluated together. The privacy promise is not a claim of end-to-end encryption. In independently operated clouds, the capabilities of infrastructure administrators require an explicit trust model; hiding contacts from event/organization roles alone does not establish protection against a host administrator.

Migration must preserve historical records and relationships, including template revisions where present. Personal-data export and organization migration require distinct permissions. A regular organizer download must not reveal contacts outside the applicable consent scope. Whether phone-sharing consent permits export remains open. Decide how a transfer moves protected records and re-encrypts them without exporting sessions or deployment secrets or automatically widening remembered permissions.

Preserve [account deletion](api.md#account-deletion) and [retention rules](running.md#data-retention) across migrations. Define volunteer consent for migration, archive compatibility and collision handling. Migration of data must not accidentally reopen signups, send messages, or create duplicate commitments; exact import activation rules remain to be specified.

## 9. Decisions for the next design round

1. **Release boundary:** Which requested features are necessary for the first useful release, and which can follow?
2. **Access:** What makes an event public, private, hidden, visible, open, or closed? Who controls each transition?
3. **Notification policy and identity.** How can guests and desktop users reliably learn about changes without depending on an alert?
4. **Optional billing.** Resolve the [remaining billing decisions](billing.md#remaining-decisions) before enabling purchases.
5. **Series behavior:** How are baselines versioned or updated, new dates generated, and shared changes proposed without surprising existing occurrences?
6. **Staffing changes.** How should existing queue entries be handled when a deployment disables a feature or an organizer reschedules a shift? How should group applications interact with limited capacity?
7. **Contact consent, trust, and portability:** Should phone disclosure be optional or event-required? Who is the remembered organizer, how is permission withdrawn, and does it cover exports or migration? Who handles keys and protected data, including guardian details and independent host access?
8. **Web Push.** How should we support guest devices, expire subscriptions and limit delivery costs?
9. **Remaining technology and license choices:** With Java/Spring Boot, the Maven build foundation, and near-term self-hosting through Tailscale as the prototype direction, review the selected PostgreSQL/React/GraphQL pilot stack, settle provider configuration and real-data policies, and select a permissive license before broader release.

## 10. Relationship to project notes

This brief is the shareable overview. The detailed working material is retained in [Product direction](product-direction.md), [Volunteer staffing and signup](volunteer-signup.md), and [Deferred committee planning](event-planning.md). Earlier research into existing products is inspiration only. Technology proposals predating the 2026-11-25 Java/Spring Boot prototype direction are historical candidates, not current selections.
