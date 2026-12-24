# Reusable event links and QR codes

December 15, 2026

An organizer can post one link in BAND or print one QR code for a group. Existing organization membership and seven-day individual invitations continue to work. Sharing does not change event visibility, public search eligibility, signup state, or organization membership.

## Organizer workflow

**Invite volunteers** opens on **Group link**. Choose a lifetime and optionally allow guests. **Individual invites** manages single-use links separately. **Attendees** shows accepted event access from either kind of invitation. The form defaults to seven days and requires an account. A manager can choose 24 hours, seven days, 30 days or no expiry.

Before creating or replacing a link, review the event, sign-in requirement and shift availability. Availability reflects the last event load and may change. Replacement settings apply only after confirmation. Closed events can still be shared.

Save the URL or download its PNG QR code immediately. The browser encodes the URL locally using the current origin. Create links from the address recipients can reach. Keep invitation paths out of proxy and analytics logs. The server stores only the token hash. Managers who lose the URL can replace the link and distribute a new code.

An event has at most one current group link. Replacement invalidates the previous URL and printed codes atomically. Revoking or expiring a link stops new joins through that link. Existing attendees retain access and bookings. Hiding an event suspends access through its link while hidden. Revoke the link before making an event visible again if it should stay invalid. Removing the issuer’s management rights invalidates the link permanently.

## Participation and limits

Anyone with a forwarded link can join under the selected policy. Account-only links require sign-in to preview. Guest-enabled links permit anonymous preview. Accepting gives event access only. Volunteers still need to choose an available shift. Each guest saves a separate private return link as described in [decision 008](008-guest-return-links.md).

Use individual invitations for a restricted roster. An organizer can remove a specific attendee while preserving bookings and self-cancellation. A removed account cannot reclaim access through the current group link. Someone with a different account, a fresh guest key or a replacement link may join separately. A shared link cannot establish a person’s identity. Revoke it if redistributed beyond the intended audience.

## Implementation

Migration V8 preserves individual invitations and adds a partial unique index for one unrevoked group link per event. Expired links are replaceable. Link claims record each participating identity independently of the attendee grant. Removing an account also consumes its right to use the current link. Retrying the same guest key on the same invitation never creates another identity or restores access.

Issuance, replacement, acceptance and revocation serialize on organization and event locks. Acceptance refreshes the invitation under lock. Replacement checks the expected link ID and flushes revocation before inserting the successor in the same transaction. Existing event staffing rules still determine signup eligibility, capacity and conflicts.
