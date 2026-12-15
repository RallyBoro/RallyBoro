# Private-event attendee invitations

December 7, 2026. Next phase-3 MVP slice. Private hosting takes precedence over discovery, which remains disabled by default.

Use existing local accounts and offline recovery. An event manager can invite someone to participate in one visible PRIVATE/PUBLIC event without granting organization membership or event-management authority. Existing organization invitations and event-manager invitations retain their meanings. Guest signup, reusable sharing links, QR generation, email delivery, and notifications are separate work.

## Invitation and access rules

- An event manager in a browser session creates a seven-day, single-use invitation. Return a random 256-bit token once and store its hash only. Lists/audit never contain the token. Bound outstanding invitations to 100 per event and paginate lists. Preview and explicit acceptance require sign-in; the signed-out route reveals no event/organization details. After acceptance, replace the invitation URL with the event URL.
- Preview includes title, description, venue, date/timezone, organization name, signup state, and invitation expiry. Only PRIVATE/PUBLIC events are usable; HIDDEN blocks invitation creation, preview, acceptance, invited-event listing, and signup. Existing personal registration/history access remains intact. Making a hidden event visible does not extend an invitation's expiry.
- Pending invitations depend on the issuer still managing that event. Permission/member/event-manager changes permanently revoke affected unused invitations, even if authority is later restored. Acceptance is serialized with those changes. Accepted participation is independent of the issuer's later permissions.
- Acceptance creates only a per-event attendee grant. If the account is already an organization member, no additional attendee grant is needed. Same-account retry is idempotent only while the account remains entitled; a consumed invitation cannot restore removed access. Another account cannot reuse the invitation. An invitation reserves no shift/capacity.
- Event managers can revoke unused invitations and remove attendee grants. Revoking an unused link does not undo an accepted grant; use explicit attendee removal for that. Removing attendee access blocks future signup and removes the event from the invited-events list. It preserves confirmed assignments/history and self-cancellation; managers can remove assignments separately. Ordinary organization membership remains an independent participation path.
- A paged own `invitedEvents` list supports returning before a shift is booked. `Event.canParticipate` reflects current participation entitlement and hidden visibility; historical registration access alone never grants signup rights. Private attendee access grants no other event, member list, organization administration, coverage, contacts, or agent-token issuance.
- Assignment candidates for an event include its organization members and accepted attendees, exposing display names/IDs only to event managers. Candidate lists and attendee/invitation administration are bounded. Scoped agents retain authorized staffing operations, but transferable invitations/access administration are browser-session-only; no new event-scoped agent credential system is introduced.

## Persistence and concurrency

Flyway adds separate event-invitation and event-attendee tables. Runtime uses typed JPA entities/repositories/metamodel Criteria only. Invitation/access mutations lock organization → event → invitation, refreshing after pessimistic locks. Organization permission changes hold the same organization lock and invalidate pending invitations before commit. Signup continues event → participant → shift and checks current attendee/membership entitlement after the event lock. Attendee removal takes the event lock, so it serializes with signup; removal after a completed signup preserves that booking. No mutation takes an organization lock while already holding an event lock.

## Verification

Use disposable PostgreSQL/applications for token hashing, anonymous metadata denial, cross-account/event/organization isolation, hidden/closed states, authority loss/regrant, expiry/revocation, consumed-token retries, pending capacity, accepted-access removal/history, permission-vs-acceptance and revoke-vs-signup races, and desktop/mobile invite → sign in → accept → signup → return/cancel. Shared pilot checks remain read-only and its existing private/hidden records are preserved.
