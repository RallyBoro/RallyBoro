---
title: "Personal hosting and one-way transfers"
---

# Personal hosting and one-way transfers

**Accepted design · January 1, 2027 · Personal hosting, billing and one-way transfers implemented**

## Hosting without creating an organization

A registered user can host a birthday party, potluck or recurring gathering on their own behalf. A potluck can open supply signup without a single job or shift. Keep empty staffing controls out of the participant view. Accepting an invitation grants access. Hosts can separately [collect RSVPs](../volunteer-signup.md#responding-to-an-event).

Gate personal hosting behind a deployment feature flag. When enabled, offer **Personal** alongside organizations in the workspace selector. Show **My events** and **Create event** even to someone with no organization memberships. Keep organization setup optional. Show **Hosting as** before creation and publication and **Purchasing for** before checkout. Participants see the host's display name. Start personal events as hidden drafts with signup closed. Default to private publication and require an explicit choice for public visibility and discovery under the deployment's existing rules.

## Reuse one hosting model

Represent a personal workspace with the existing organization infrastructure, a unique, permanent binding to one account. The presence of a personal owner distinguishes personal workspaces from shared organizations. Create it once on first personal event creation or purchase, including concurrent first use. Browsing, joining and volunteering alone create no workspace. Exclude it from the managed organization count and organization discovery.

Use the same event IDs, services, templates, series, publication, signup, invitation links, guest access, schedules, supplies and billing rules in both workspace types. Keep one owner. Hide and reject membership management, organization invitations, member email campaigns, additional owners and ownership transfer. Allow event-specific co-hosts without granting workspace management or billing access. Enforce the distinction on the server and preserve the volunteer-only scope of existing personal API keys.

Ordinary organizations retain their last-owner protection. Account deletion must retire the personal workspace without requiring a successor. Include upcoming personal event cancellations in the deletion review, preserve anonymized history and required financial records, and distinguish these events from ones already transferred. Require explicit acknowledgment when personal balances, cancellation credits or pending purchases are at stake. The retired workspace retains financial records. Any remaining or subsequently settled benefits become inaccessible.

## Moving personal work to an organization

Only the personal owner with organization-wide permission to create events in the destination can initiate a transfer. An event-only grant is insufficient. Show the destination, affected dates, funding and any balance changes before irreversible confirmation. Recheck authority and eligibility at confirmation. Audit the actor, source, destination, affected records and time. Never offer the reverse direction or a move between organizations.

- Move a standalone event or an entire series, including all historical, cancelled, draft and future dates. Never split a series between workspaces. Apply the [funding checks](../billing.md#personal-workspace-transfers) to every occurrence before moving anything.
- Change the host in place. Preserve IDs, URLs, publication state, original start times, credit history, event invitations and links, attendee access, registrations, pending requests, waitlists and supply commitments. Destination management takes responsibility. No transfer-specific notification, reconfirmation or participant action is required. Ordinary schedule changes and cancellations retain their own rules.
- Keep event access distinct from organization membership. Preserve event-specific participation without enrolling attendees, copying organization-wide contact consent or subscribing anyone to member mail. Re-evaluate management access under the destination's permissions.
- Transfer unused credits independently, or transfer all remaining pass time with any required events. Keep the original purchase history with the buyer's workspace. A personal template can be copied as an independent blueprint. Moving an event never moves its template or changes other events created from it.

The purpose is to correct mistakes or let an individual hand an event to a group without rebuilding it. A transfer does not create a new purchase, change the purchaser or convert one funding method into another.
