---
title: "Phase 3 \u2014 Broader participation and access"
---

# Phase 3 — Broader participation and access

## Outcome

Any signed-in user can create an organization, invite others with scoped permissions, and share events. Volunteers can participate through the intended public/private access paths, including account-free signup and registering others. Optional public browsing and proximity search are included in the current implementation, disabled by default; see decision 006.

## First implementation slice — local accounts and scoped access

Issue [#20](https://github.com/WhitesboroBandBoosters/RallyBoro/issues/20) delivers local accounts and offline recovery, self-service organization creation, scoped organization/event grants, member management, manually shared expiring invitations, and access history. See [decision 004](../docs/decisions/004-local-accounts-and-scoped-access.md). It requires no OAuth/email provider. Existing pilot IDs/history are preserved; operator enrollment becomes a one-time compatibility import.

This starts phase 3; it does not complete it. Guest participation through private return keys follows below; email recovery/provider selection, account linking, dependents, and phone-sharing policy remain follow-ups. The optional public browsing/discovery slice is described below. Self-service provider linking will use the stable account/identity separation; no automatic linking by email/name is allowed. Further issue breakdown follows the unresolved decisions rather than silently implementing them.

## Private-event participation — current implementation

December 7, 2026 steering: private-event hosting takes precedence over public discovery. Discovery is optional and disabled by default through `RALLYBORO_PUBLIC_DISCOVERY`; see decision 006.

The existing membership-based private-event flow works: create a private event, add jobs/shifts, invite people into the organization, open signup, and review coverage. Issue [#24](https://github.com/WhitesboroBandBoosters/RallyBoro/issues/24) delivers invitations to **one private event without enrolling the volunteer into the organization**, signed-in preview/acceptance, returning through Invited events, and signup/cancel/history with capacity/conflict rules. See [decision 007](../docs/decisions/007-private-event-attendee-invitations.md). Event participation must grant neither organization membership nor event-management permissions; today's event-manager invitations are not attendee invitations. A participant must not gain access to other private events, members, or contacts.

This slice uses existing account login/recovery and manually shared expiring/revocable invitations. [Decision 009](../docs/decisions/009-event-group-links.md) adds a reusable group link and downloadable QR code per event, with optional guest access and expiry. Verify cross-event isolation and the complete invite → sign in → select shift → view/cancel registration flow on desktop/mobile. Guest signup through private return links is now delivered in #25 and decision 008; email-based recovery follows provider selection in #27. Account-based invitations remain available alongside guest participation. Keep templates/series and approval-required shifts as subsequent usability/role enhancements rather than expanding discovery now.

## Guest participation — private return links

Issue [#25](https://github.com/WhitesboroBandBoosters/RallyBoro/issues/25) and [decision 008](../docs/decisions/008-guest-return-links.md) add explicitly guest-enabled invitations, anonymous bearer preview, saved private return links, account-free signup, returning, and cancellation. No contact addresses or login credentials are collected. Keys are event-scoped and hashed; identity is never merged by display name. Removing signup access preserves existing history/cancellation. Same-key bookings enforce conflicts, while different guest keys/accounts are not verified identity matches.

The user selected key-based access for no-provider deployments and requires email-based guest access/recovery when a provider is configured. [Issue #27](https://github.com/WhitesboroBandBoosters/RallyBoro/issues/27) tracks delivery/verification/contact privacy and transition of existing keys; no provider is selected/configured in the current slice. Optional account linking and dependents remain follow-ups. The separately requested supply/donation commitment module is tracked in [#26](https://github.com/WhitesboroBandBoosters/RallyBoro/issues/26), not implemented here.

## Organization creation and permissions

Direction clarified November 28, 2026. Organization creation is a normal signed-in user action. The creator receives permission to manage that organization and invite others; no operator-created organization, administrator allowlist, or organization bootstrap command is required.

Authorization belongs to the relevant organization or event, not a global user category. The same account can manage one organization, organize a specific event elsewhere, and volunteer at another event. Grants distinguish organization management, invitation/permission management, and event management. Exact grant names, inheritance, delegation limits, and ownership-transfer behavior still need a small implementation design; this direction does not require a general-purpose permissions framework.

Authentication alone grants no access to existing organizations. Invitations confer only their specified scope, and users cannot delegate authority they do not hold. Public/guest event participation remains a separate access path. Evaluate permissions consistently in the GraphQL API and UI.

Use the normal account and organization-creation flows for a new deployment. Infrastructure configuration and emergency recovery remain operator concerns; an installation-wide administrator account is not a prerequisite for organization workflows. The pilot's file-based enrollment and ORGANIZER/VOLUNTEER membership values describe the earlier phase-2 model; the first phase-3 slice retains legacy fields/import for compatibility and uses scoped permissions for authorization.

## Scope and sequence

1. Resolve public, private, hidden, and closed semantics independently of payment. Add signed-in organization creation, organization/event permission grants, invitations/membership management, event ownership, share links and QR codes, and organization-context sharing.
2. Implement account-free registration with secure return access, cancellation, recovery, and optional account linking. Define duplicate/overlap identity handling without exposing contact matches. Do not assume emailed links are permitted under the current notification direction.
3. Add guardian/dependent and registering-others flows, including partial-capacity behavior and authority to manage participants. Never publish minor names.
4. Resolve the phone-sharing proposal before implementing it: optional versus required disclosure, recipient scope, remembered permissions, changed managers, revocation, minors, and export implications. If adopted, show requirements before signup, record explicit consent, and apply it consistently to API and UI access. Email remains private.
5. Research notification choices for mobile and desktop, verification, invitations, and recovery. Select the minimum channels needed for the participation flows; implement any required identity/recovery delivery here. Broader app notifications follow in phase 6. Retain the preference against built-in SMS.

## Local public-event discovery

Requested November 28, 2026. Issue [#23](https://github.com/WhitesboroBandBoosters/RallyBoro/issues/23) implements the optional phase-3 discovery slice. [Decision 006](../docs/decisions/006-public-event-discovery.md) resolves the initial release boundary: anonymous browsing, explicit listing, manual venue coordinates, optional device/manual search location, bounded dates/radius, current-deployment scope, and no persisted search location. Signup permissions are unchanged. The bullets below retain the original design considerations.

- Provide a GraphQL search and responsive results so people can find public events without prior organization membership or a known event link.
- Decide location input, radius/units, date filters, distance ordering, venue coordinates/geocoding, and handling of events without a usable location. A map is not required by this request.
- Resolve whether every public event is discoverable or whether public-but-unlisted links need separate treatment. Keep publication, discoverability, and signup-open state distinct.
- Exclude private/hidden events from results, counts, and location metadata at the server. Discovery must not expose participant details or change event permissions. Pilot fixtures must remain private/hidden.
- Define user-location handling and published venue precision before choosing a location/geocoding provider. Device location is only one candidate input; persistent location tracking is not selected.
- Decide anonymous browsing and current-deployment versus cross-deployment scope. Do not assume a federated directory.

When this slice ships, verify radius/date boundaries, unusable locations, private/hidden exclusion, and consistent API/UI behavior on mobile and desktop. These are covered by isolated integration/browser verification for the selected scope; city/address lookup remains future work.

## Decisions and safeguards

Define invitation authority and expiration, anonymous recovery, consent retention, account linking, and behavior when notification permission is absent. Decide application authorization independently of Tailscale membership. Introduce rate limits and appropriate abuse controls before unrestricted signup or recovery endpoints are exposed.

Phone disclosure remains conditional on a product decision; unresolved policy must not produce implicit organizer access. If deferred, retain private contacts and mark disclosure as an outstanding proposal.

## Completion evidence

- A signed-in user can create an organization and manage/invite within it without operator setup; doing so grants no access to another organization.
- The same account can hold different permissions across organizations and events. Invitation and permission changes cannot escalate beyond the grantor's authority.
- Invitations and private links grant only their intended scope and handle expiry/revocation.
- Account-free participants can securely return and cancel without an unauthorized notification channel.
- Account linking, duplicate detection, and dependent management do not grant access to another person's records.
- Public and organizer responses enforce the chosen contact policy, including remembered-consent changes if implemented.
- Tests cover organization isolation, link misuse, signup retries, and unauthorized participant management; mobile and desktop walkthroughs pass.

## Dependency

Builds on phase 2. Complete the relevant identity and privacy decisions before inviting a broader audience. Provides the participation model used by phases 4–7.

## First-slice evidence

See [initiative 3 verification](../docs/initiative-3-verification.md) for delivered account/organization behavior, isolated integration/browser coverage, migration checks, and remaining scope. Issue #20 stays open until its implementation PR merges. Phase 2 is merged; the phase-3 PR now targets main.
