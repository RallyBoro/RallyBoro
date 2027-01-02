---
title: "Product direction and working thoughts"
---

# Product direction and working thoughts

The project was named RallyBoro on 2026-11-20 and is hosted in the RallyBoro GitHub organization. EventManager is the earlier working name retained in historical notes.

Recorded 2026-11-07 from the user's stream-of-consciousness notes. These capture intent for further design; they are not a finalized MVP specification or authorization to implement every feature.

Updated 2026-11-08 with mobile priority and event template/series requirements.

Updated 2026-11-09 with calendar integration and data portability requirements.

Clarified 2026-11-09: mobile and desktop experiences have equal importance; mobile is not the primary target at desktop's expense.

Updated 2026-11-19 with stakeholder proposals for consent-based phone disclosure and approval-required shifts, and a tentative preference for app-only notifications rather than direct texting.

Updated 2026-11-25 with the Java/Spring Boot prototype direction and near-term self-hosting through Tailscale.

Updated 2026-12-07 with the initial public discovery boundary in [decision 006](decisions/006-public-event-discovery.md). Previously updated 2026-11-28 with self-service organization creation, scoped permissions, and proximity-based discovery of local public events.

Updated 2026-12-27 to document encrypted contact storage and optional sharing by organization and event.

Updated 2026-12-28 to record shipped calendar support and reserve Web Push for significant changes.

Updated 2026-12-29 to combine approvals and waitlisting in one queue and define transactional email for automatic promotion.

The [shareable design brief](design-brief.md) consolidates these notes into principles, goals, requested feature support, a proposed delivery sequence, and broad architecture. The earlier 2026-11-09 position that no implementation technology was selected is superseded by the prototype direction below.

## Personal hosting — January 1, 2027

A registered user should be able to host a single potluck or birthday party without setting up a group. Reuse the event and billing model through a [personal workspace](decisions/011-personal-hosting.md). Make it easy to correct the hosting or purchase destination through one-way transfers to an organization. Treat attendance responses as a separate future capability for either kind of host.

## Prototype technology and hosting direction — 2026-11-25

- Use Java and Spring Boot for the prototype, reflecting the maintainer's strong familiarity with both and preference for code they can understand and maintain.
- Run on the maintainer's own infrastructure with access through Tailscale in the near term. Tailscale describes network access; the host machine, operating system, process/container setup, and exposure beyond the tailnet remain to be specified. This does not change the product's eventual public-event requirements.
- Prioritize learning and validating volunteer staffing/signup behavior over optimizing for a managed-cloud platform or scale-to-zero deployment. A straightforward self-hosted application is acceptable.
- The initial build foundation targets Java 25 with Spring Boot 4.2.0 dependency management and Maven 3.10.1 through a checked-in Maven Wrapper. See the [development setup](../README.md#development-setup) for build commands. Initiative 1 now provides a runnable application foundation; staffing follows in initiative 2.
- The foundation uses PostgreSQL with JDBC/Flyway, Spring MVC/Thymeleaf, and a non-root Docker app container through Tailscale Serve. The interactive pilot now uses React/TypeScript and Spring GraphQL in place of the original Thymeleaf shell. Spring Security OIDC is selected for phase-2 authentication integration. See the [foundation decisions](decisions/001-foundation.md); the database deployment and all credentials remain external infrastructure.
- The implementation can be rewritten in another language after prototyping if experience warrants it. A rewrite is an option, not a planned requirement; preserve clear API and data boundaries without speculative abstraction.

## API and frontend clarification — 2026-11-27

GraphQL is required for the user/agent application API. Build an interactive responsive frontend rather than carrying the temporary Thymeleaf shell forward as a form-post product UI. Use strict typing and schema-derived operation types; React/TypeScript with GraphQL Request is selected in [decision 003](decisions/003-staffing-pilot.md). See [decision 002](decisions/002-graphql-and-interactive-ui.md) and initiative-2 issues #17–#18. Initiative 2 implements these capabilities for a controlled synthetic-data pilot.

## Direction change

Focus on **volunteer staffing/signup first**, to reach an MVP before adding committee planning. Preserve the earlier planning design for later. Inscriva and OpenVolunteer can provide inspiration, but neither will be adopted as the actual solution. Their source review remains in [open-source-options.md](open-source-options.md).

## Product thoughts

- **API first and agent friendly.** Design the product so agents and other clients can work through its API. Agent access must respect ordinary authorization, contact privacy, and abuse controls. API authentication, documentation, and automation ergonomics remain to be designed; no specific agent protocol is selected.
- **Mobile and desktop are equally important.** Volunteer signup and organizer workflows must work well on both, with layouts and interactions suited to each. Neither experience is secondary. Notification eligibility remains deployment policy.
- **Local public-event discovery (requested 2026-11-28).** People should be able to search for public events by proximity to a location, rather than needing an organization invitation or an existing event link. Support this through the GraphQL API and responsive UI. Private and hidden events must not appear in discovery results or leak through counts, locations, or other search metadata. Decide location input (for example city/postal code, an entered address, or optional device location), radius/units, date filters, distance ordering, venue coordinates/geocoding, location precision/privacy, and whether public-but-unlisted links are distinct from discoverable public events. Public browsing authentication and cross-deployment discovery remain open; no map/geocoding vendor or federation is selected. The initial boundary is now defined in [decision 006](decisions/006-public-event-discovery.md); the questions above describe the original decision space.
- **Calendar integration.** [Current tools](api.md#personal-calendars) include iCalendar files, private account feeds and Google Calendar and Outlook links. Validate schedule changes in Apple Calendar, Google Calendar and Outlook.
- **Templates, series, and occurrences.** Distinguish a reusable event blueprint from a grouping of related dated events and from each individual event. A series can span up to 12 months from its earliest local event date, including across New Year’s Day. Use a new series for the next period. Each event starts from the initial template or first event, can be adjusted independently (including its shifts), and defaults to hidden with signups disabled. See [volunteer-signup.md](volunteer-signup.md) for the working model and remaining questions.
- **[Optional prepaid billing](billing.md).** The hosted service aims to be a profitable side business at community-friendly prices. Self-sustaining operation is acceptable. Deployments stay free by default. Billing requires explicit enablement and at least one active payment provider. Hosts can offer card payment through Stripe, PayPal or both. Switching methods preserves the purchase and changing providers preserves organization balances and coverage.
- **One price for all features.** Any organization-level organizer can purchase non-expiring credits or prepaid passes for 32, 92 or 366 days. Purchases are final. Cancelling an event at least 24 hours before both the original and current starts returns its redeemed credit. Advertised USD prices include applicable tax. Public and private events cost the same. Volunteers never pay. There are no complimentary credits for creating organizations, no automatic renewals and no feature tiers.
- **Organizations and scoped permissions (clarified 2026-11-28).** Any signed-in user can create an organization and receives permission to manage it and invite others. Permissions apply to the relevant organization/event rather than a global administrator, organizer, or volunteer user category; one account can have different permissions in different contexts. No organization bootstrap or pre-enrolled administrator is required for this product workflow. Exact grants, delegation/inheritance, and transfer rules remain to be designed. The phase-2 enrollment file and coarse membership roles are pilot implementation details, not the target model.
- **Data portability and self-hosting.** Support import and export so people can move their personal data and organization data between deployments, including deployments hosted in someone else's cloud. Include previous history and templates, preserving relationships among organizations, memberships, event series, events, jobs, shifts, registrations, and template revisions where present. Migration is a product capability, beyond reporting exports or provider-specific database backups. Preserve the contact-privacy promise: an organization migration must not disclose contacts outside authorized scope; permission to view a phone number or email in the app does not establish permission to export it. Authorized personal-data transfer and protected organization-data transfer need distinct permission boundaries. The archive format, compatibility/versioning, identity mapping, conflict behavior, and encryption/key transfer or re-encryption design remain open.
- **Volunteer contact privacy.** When a deployment enables [encrypted contact storage](running.md#optional-contact-sharing), account holders can save a phone number and email independently of their private recovery address. Both fields are optional, encrypted at rest and private by default. Users can grant and revoke access to each field separately in **Account → Contact information**. Signup does not require disclosure.
  - **Organization sharing** lets current organization managers view selected fields on the member list and managers of that organization's events view them on confirmed assignments. Removing membership clears these choices.
  - **Event sharing** lets current managers of one event view selected fields on confirmed assignments, even when the volunteer is not an organization member. It covers all shifts at that event. Canceling the last confirmed shift clears the event choices. Event consent never grants access through the member list or another event.
  - The two permissions are additive. To stop sharing a field for an event, clear it in both applicable scopes. Permissions follow management roles. Organization managers have equal authority to create events, and volunteers do not select individual managers. Public discovery and agent API keys cannot access contact details.
- **Event notifications.** Automatic promotion requires a verified email address and configured mail delivery. Send one transactional confirmation through the outbox. A separate opt-in covers [cancellations](volunteer-signup.md#organizer-cancellations) and [schedule changes](volunteer-signup.md#schedule-changes). Defer other event email and SMS. Use separate opt-in [Web Push](../roadmap/06-notifications-calendars-outputs.md) for significant changes. Calendar apps handle reminders. Keep verification and access email separate.
- **Hosted launch first.** Schedule support for independent operators and cross-deployment portability after billing and public launch.
- **Approvals and waitlists.** Keep immediate signup as the default. Independently enable review and waitlisting, with job defaults and shift overrides. [One queue](volunteer-signup.md#shift-approvals-and-waitlists) supports both. Only confirmed assignments consume capacity. Automatic promotion follows application order among eligible opt-ins until the deployment cutoff, initially 24 hours before shift start. An organizer may manually promote any eligible volunteer after confirming agreement.
- **Possible owner integrations.** Explore Slack and Discord bots for event owners. BAND support was also raised; findings are below. These are possibilities rather than committed MVP channels. Integrations must preserve volunteer contact privacy and deployment messaging policies.
- **Open source.** Publish the codebase under a permissive license, probably Apache-2.0 or MIT. The final license is not selected; no license file has been added.

## BAND integration research

Checked 2026-11-07 against NAVER BAND's official developer documentation (the group app at band.us).

BAND offers an [Open API](https://developers.band.us/develop/guide/api), including [creating group posts](https://developers.band.us/develop/guide/api/write_post) with an optional `do_push` flag for subscribed group members. Access uses an authorized user's token. This supports an automated group-posting integration, but the inspected documentation does not establish a Discord-style bot identity, individual direct-message delivery, or inbound bot commands. Those capabilities should not be assumed.

New OAuth client registrations require preliminary BAND review before client credentials are issued, under a [notice effective September 15, 2025](https://developers.band.us/develop/policy/notice). An owner-authorized BAND integration is therefore a possible exploration, subject to approval and capability checks.

## Questions to resolve before implementation

- What distinguishes public/private: discoverability, possession of a link, organization membership, invitations, or a combination?
- How should nearby public-event search accept a location, define distance/time filters, obtain venue coordinates, and protect search/venue location privacy? Are all public events discoverable, and is the initial scope one deployment or a cross-deployment directory?
- How should operators handle outstanding queue entries if an enabled staffing feature is later disabled?
- How should guests manage Web Push subscriptions across devices, and what delivery limits keep costs predictable?
- How should dependent registrations and group requests interact with capacity and the shift queue?
- Which scoped organization/event permissions cover creating/managing events, inviting others, delegating access, and any future messaging? How do they relate to later planning permissions? Organization creation by any signed-in user is already selected.
- Should events ever be allowed to require contact disclosure for signup? This remains undecided. What retention, safeguarding and export rules should apply to shared contact details?
- Which permissive license should be selected?
- How are series extended and scheduled, and which baseline is used for new occurrences after edits?
- How should operators resolve duplicate charges, disputes and failed payments for [prepaid purchases](billing.md#remaining-decisions)?
- Who may export/import personal data or an organization, and how are private contact records transferred without disclosing them to organizers? How are identities, memberships, historical attribution, template revisions, encryption, and existing destination data reconciled across deployments?

The earlier React/TypeScript PWA and Cloudflare proposal is historical technical context, not a selected stack or current default. Java and Spring Boot are the current prototype direction; evaluate the remaining technology choices against the signup MVP, privacy model, portability, notification needs, and optional payment behavior.

## December 7 guest and contribution follow-ups

Guest-enabled invitations use [saved private return links](decisions/008-guest-return-links.md) by default. Operators can enable [guest email verification](decisions/010-verified-email.md) separately from account recovery. Identity is not inferred from names or unverified contact matches.

[Phase 5](../roadmap/05-templates-and-series.md#supply-signups-and-qualification-questions) keeps ordinary signup simple. Organizers classify supplies as durable or consumable and describe requirements directly. Commitments are independent of shifts. Consumables require a commitment per event. Durable items can cover one, selected or all remaining eligible dates. Volunteers can withdraw from future dates individually or together. Commitments cannot exceed the remaining quantity on any date. This covers physical items from [#26](https://github.com/RallyBoro/RallyBoro/issues/26). Monetary donations remain a separate open question.

Only jobs and shifts offer custom questions. Keep the editor out of the way until requested. Questions are informational, with job-to-shift inheritance and volunteer-confirmed answer reuse within an event or series.
