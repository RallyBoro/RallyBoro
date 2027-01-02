---
title: "Phase 3 — Broader participation and access"
---

# Phase 3 — Broader participation and access

## Accounts and organization access

A signed-in user can create an organization without operator setup. Membership, organization management, organizing across an organization, managing one event and attending it confer different permissions. Managers can issue scoped invitations, review access history and manage grants. Signing in alone gives no access to existing organizations. See [decision 004](../docs/decisions/004-local-accounts-and-scoped-access.md) and the [first-slice verification](../docs/initiative-3-verification.md).

- Local accounts and offline recovery keys work by default. With [SMTP configured](../docs/decisions/010-verified-email.md), hosts can offer verified registration and password resets or require verified email for local accounts.
- Hosts can enable [Google, Microsoft and Facebook sign-in](../docs/running.md#optional-google-microsoft-and-facebook-sign-in). Users can explicitly link providers to an account. Matching names or email addresses never merge identities. Browser sign-ins persist across idle periods and restarts.
- [Personal and organization API keys](../docs/running.md#api-keys) have scoped permissions and operator-configured lifetime choices. Non-expiring keys are available only when enabled. Browser-only operations such as contact lookup reject API keys.

## Personal workspaces

Implemented under [decision 011](../docs/decisions/011-personal-hosting.md). [Personal hosting](../docs/running.md#personal-hosting) defaults off.

- [x] Offer **Personal**, **My events** and **Hosting as** without requiring organization membership. Keep shared workspaces available in the same selector.
- [x] Create one account-bound workspace on the first personal draft or checkout, including concurrent first saves. Volunteering consumes no workspace or managed organization slot.
- [x] Start with closed drafts, publish privately by default and allow explicit public visibility. Support event invitations, event-only co-hosts and supply signups without shifts. Exclude membership controls, member email, ownership changes and API key hosting.
- [x] Review and cancel unfinished published personal events on account deletion. Keep anonymized history and shared organization last-owner protection.
- [x] Include [personal billing](07-prepaid-billing.md#personal-balances-and-transfers) in deletion review, including unused balances, pending purchases and credits due back from cancellations.
- [x] Keep [transferred events](05-templates-and-series.md#personal-event-transfers) with their destination. The former host’s personal cancellation review only covers dates they still host.

## Event RSVPs

- [x] Let either host type [enable responses](../docs/running.md#event-rsvps) per event. Support RSVP-only gatherings, optional party sizes, capacity and explicit selection of later series dates.
- [x] Count confirmed volunteers once, preserve their guests and require dropping all confirmed shifts before declining. Keep invitations, supply commitments and pending requests independent.
- [x] Give organizers a private response list, corrections, managed guests and printable attendance. Include responses in guest conversion, account deletion, calendar downloads, cancellations and schedule changes.

See [responding to an event](../docs/volunteer-signup.md#responding-to-an-event) for timing, privacy and headcount rules.

## Organization ownership

The creator starts as the sole owner. In **Organization → Members**, an owner can promote an existing manager to equal owner for backup coverage or transfer their own role in one step. Choose a trusted manager. Every owner can act independently, including removing the original creator’s ownership. No approval from another owner or system administrator is needed.

Owners confirm changes within ten minutes of signing in. A departing owner stays a manager. To end their access, remove the membership separately. The last owner cannot step down, and ordinary permission changes cannot remove or demote an owner. [Ownership changes](../docs/api.md#organization-ownership) appear in access history.

## Private-event participation

Organizers can invite a volunteer to [one event](../docs/decisions/007-private-event-attendee-invitations.md) without granting membership or management rights. Signed-in volunteers can accept an individual invitation, return through Invited events, sign up and cancel. [Reusable group links and QR codes](../docs/decisions/009-event-group-links.md) support wider sharing. Guest access requires an explicit choice on either kind of link.

Guests can review and cancel their own bookings. Removing attendee access stops new signups while preserving existing booking history and cancellation. Capacity, overlap and retry checks apply to the guest identity. Separate guest keys and accounts do not establish that two bookings belong to the same person.

| Configuration | How guests return |
| --- | --- |
| Guest email disabled | Save a [private return link](../docs/decisions/008-guest-return-links.md) when joining. A display name cannot recover a lost link. |
| Guest email enabled separately with SMTP | New guests verify their mailbox and receive a private link for a 24-hour session. They can verify again to select an existing guest and replace its session. Earlier non-email links keep working. |

[Guest access across dates](../docs/api.md#guest-invitations-and-private-return-keys) depends on the issuer. New guests invited by an organization-wide organizer can access visible series dates, including later additions. A single-event manager can grant only that date. Older return keys retain their original scope.

## Organizer-managed guests

With [organizer-managed guests](../docs/running.md#organizer-managed-guests) enabled, a staffing manager can record an agreed shift or supply quantity by name. Existing people remain selectable and duplicate names require an explicit choice. An organization organizer can reuse a guest across dates in one series. A manager responsible for one event can create guests only for that date.

The organizer handles communication and reconfirmation until the volunteer uses a private one-time claim link. Claiming preserves the guest’s commitments and enables regular guest access and optional account import. Nobody needs to create an account to appear on a roster.

## Import guest commitments

Volunteers can create an account or sign in from guest access, or use **Account → Import guest commitments** with a private return link. A recent browser sign-in and one valid guest key allow a [review and permanent import](../docs/api.md#import-guest-commitments). A matching name or email never starts a transfer.

The import moves bookings, history, requests, supply quantities and remaining attendee access together. It preserves waitlist order, reconfirmations and eligible future series dates. Resolve conflicts first. The guest link stops working and account preferences apply. No membership, management rights or additional notification consent are granted.

## Contact sharing

With [encrypted contact storage](../docs/running.md#optional-contact-sharing) enabled, participants can share phone and email independently by organization or by event. An organization manager sees only organization selections on the member list. An event manager sees a field for a confirmed assignment when either selection permits it. Event-specific consent also works for participants outside the organization.

Removing membership clears its selections. Canceling the last confirmed shift clears the event selections. Recovery email stays private. Sharing is optional and does not authorize export. See the [contact API](../docs/api.md#contact-preferences-and-event-management) and [PR #46](https://github.com/RallyBoro/RallyBoro/pull/46).

## Organization invitations

### Reusable organization invitation links

Organization managers can [create a reusable link or download a QR code](../docs/running.md#organization-group-links) for a mailing list or meeting. Choose an expiration or keep the link active until revoked or replaced. This works without SMTP or organization verification.

- Require a registered account and explicit acceptance after showing the organization and role. Each eligible person can use the same link.
- Grant volunteer membership only. Keep the existing seven-day, single-use links for individual invitations, including grants of organizer or manager permissions.
- Preserve existing membership and permissions on repeat acceptance. A removed member cannot use the same link to rejoin.
- Revoking or replacing a link stops new joins through the old link. People who already joined keep their membership.

### Member event invitations

Delivered behind the [member invitation email flag](../docs/running.md#member-event-invitation-emails). In a browser session, owners, managers and organization-wide organizers can choose all eligible members or search and select individuals. Single-event managers cannot send. The organizer reviews a standard message and recipient count before confirming. Publishing and adding dates never send invitations automatically.

Members opt in per organization under **Account → Event invitation emails**. Consent starts off, independent of contact sharing. Invitations use a verified recovery address without disclosing it to the sender. Leaving, changing the verified address, disabling the preference or using the unsubscribe link ends consent. Invitations link to existing signup pages without granting access or booking a place.

Organizers can include one occurrence, that occurrence and following dates, or all upcoming dates in a series. The [delivery safeguards](06-notifications-calendars-outputs.md#invitation-delivery) apply to each member. Organization verification is unnecessary.

## Data retention

Assignment contact access ends seven days after the event, even with organization consent. The member list still honors independent organization selections.

[Daily cleanup](../docs/running.md#data-retention) replaces guest names with “Former guest” and removes personal contact and access data 365 days after the last associated event ends. This includes organizer-managed guests and guests with verified email. A later booking, supply commitment, request or access grant protects the guest across dates. Historical participation remains visible. Inactivity alone never deletes a registered account.

## Self-service account deletion

In **Account settings → Delete account**, review the organizations you’ll leave and the number of shifts, pending requests and supply commitments you’ll release. Sole owners must [add another owner or transfer ownership](#organization-ownership) first. A configured system administrator must be removed from the deployment configuration first.

[Deletion](../docs/api.md#account-deletion) requires a browser sign-in within the last ten minutes and typing `DELETE`. It takes effect immediately and cannot be undone. It releases ongoing and upcoming commitments, including provisional reservations. Normal waitlist promotion rules apply. Organizers receive no additional notice.

Completed participation and audit records retain a stable ID under “Former volunteer”. The service removes account details, imported guest names and signup answers. A reused username or social sign-in starts a new account without previous access or history.

## Local public-event discovery

[Discovery](../docs/decisions/006-public-event-discovery.md) is off by default. When enabled, anyone can browse explicitly listed public events on this deployment by date or search nearby using device or manual coordinates. Nearby searches require venue coordinates. Search locations are not saved. Unlisted public links remain accessible even with discovery disabled. Private and hidden events and participant details stay out of public results. Listing never opens signup or grants participation rights.

City and address lookup remain future work. The current search uses coordinates without a geocoding provider.

## Remaining work and acceptance checks

- Defer dependent registration and volunteer-managed groups. Revisit authority, partial capacity and privacy only if pilots demonstrate a need. Keep minors’ names out of public results.
- Verify consent changes and revocation across organizations, events and changing managers. Test denied access alongside authorized reads.
- Keep significant-change alerts opt-in and preserve access without notifications in [phase 6](06-notifications-calendars-outputs.md). Identity and recovery mail already works independently.
- Continue mobile and desktop checks for invitation expiry, revocation, guest recovery, organization isolation and signup retries. Review abuse limits before wider exposure.

## Deferred organization verification and direct membership emails

If this work resumes, organizations start unverified. Only a system administrator can grant or revoke verification for an individual organization. Record the administrator, organization, action, time and reason. There is no verification request process in the initial release. Verification is independent of billing and organization ownership.

Only managers of verified organizations can send direct membership invitations to prospective members by email. Use the existing permission selection, seven-day single-use invitation and explicit acceptance flow. All organizations keep the ability to generate invitation links themselves.

If implemented, keep prospective members’ account status private. Recheck verification, sender authority and invitation validity before delivery.

## Related issues

The delivered slices cover [scoped access](https://github.com/RallyBoro/RallyBoro/issues/20), [discovery](https://github.com/RallyBoro/RallyBoro/issues/23), [attendee invitations](https://github.com/RallyBoro/RallyBoro/issues/24), [guest links](https://github.com/RallyBoro/RallyBoro/issues/25) and [email recovery](https://github.com/RallyBoro/RallyBoro/issues/27).

[Phase 5](05-templates-and-series.md#supply-signups-and-qualification-questions) delivers physical supply commitments from [#26](https://github.com/RallyBoro/RallyBoro/issues/26). Monetary donations remain outside that feature.
