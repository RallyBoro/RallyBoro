---
title: Application API conventions
---

# Application API

The staffing API is schema-first GraphQL at **POST `/graphql`**, shared by browser clients and agents. The authoritative SDL is [schema.graphqls](https://github.com/RallyBoro/RallyBoro/blob/main/src/main/resources/graphql/schema.graphqls); named typed frontend operations are in [operations.graphql](https://github.com/RallyBoro/RallyBoro/blob/main/frontend/src/operations.graphql). Maven regenerates operation types and validates frontend operations on every build.

## Request limits

Send a known content length of at most 65,536 bytes. GraphQL documents are limited to 32,000 characters, depth 12 and complexity 1,000. The default GraphQL allowance is 600 requests per minute per authenticated account across browser sessions and API keys, or per remote address for anonymous requests. On HTTP 429, wait for the `Retry-After` interval in seconds.

Creating events has a separate [per-organizer allowance](running.md#application-request-limits). Each selected occurrence counts, including drafts. If a batch returns `LIMIT_EXCEEDED`, no dates in that batch were created. Retry after a minute.

## Authentication

Browser clients sign in through Spring Security local username/password login or configured Google, Microsoft and Facebook sign-in. Local accounts and organization creation require no external provider or enrollment file. Fetch `GET /auth/csrf` with same-origin credentials, then send its returned header name/token on login, logout, and GraphQL POST requests. Refetch the token after login/logout; sessions rotate. Never copy browser session cookies into agents. `GET /auth/options` returns `local` and the enabled `providers` list (each with `id` and `name`).

Browser-only authentication endpoints accept CSRF-protected form posts. Start with `POST /auth/social/start/{provider}` using `link=false` and an optional invitation `path`, then navigate to the returned `url`. Spring handles the callback. For an unrecognized identity, `GET /auth/social/pending` returns the provider name and a session-bound nonce. Confirm with `POST /auth/social/enroll` using `name` and `nonce`, then navigate to the returned `path`. Signed-in users can list `GET /auth/social/methods`, start a connection with `link=true`, or remove a non-current link with `POST /auth/social/disconnect` using its `id`. Link changes require a sign-in within ten minutes. Provider tokens grant no API or organization permissions.

Under **Account → API keys & integrations**, create a named key. Use `Authorization: Bearer <key>` over HTTPS with POST /graphql. Omit browser cookies and CSRF tokens when using a key. Store the one-time secret in a credential manager.

- Personal keys work without membership. They can view the owner's volunteer events and shifts across organizations. Write access adds self-signup and cancellation. Personal keys never inherit management rights.
- Organization keys are restricted to one current membership. With write access an organizer can create events. An individual manager can edit only assigned events. When enabled, [template operations](#templates-and-signup-questions) require organizer access and writes also require write permission.
- Browser sessions alone can issue, list and revoke keys. An absent organization on a listed key denotes personal scope. Last use records successful authentication with minute precision. Password changes and resets revoke all keys.
- Query `appInfo { apiKeyLifetimes apiKeyNeverAllowed apiKeyDefaultDays }` for allowed day counts, whether Never is available and the default (null means Never). For both `createPersonalToken` and `createAgentToken`, omit `expiresInDays` to accept that default. Pass an allowed day count or explicitly pass null for Never. Disallowed choices return `INVALID_INPUT`.
- `AgentToken.expiresAt` is null for non-expiring keys. They report `expired: false` and can still be revoked.

## Operations

| Area | Operations |
| --- | --- |
| Verified email | `requestEmailVerification`, `recoveryEmail`, `changeRecoveryEmail`, `requestPasswordReset`, `resetPassword` |
| Local accounts | `registerAccount`, `recoverAccount` (signed out), `changePassword`, `rotateRecoveryKey` (browser session) |
| Organizations | `createOrganization`, `setMembershipPermissions`, `removeMember` (browser session) |
| Invitations | `createInvitation`, `createOrganizationShareLink`, `organizationShareLink`, `invitation`, `acceptInvitation`, `organizationInvitations`, `revokeInvitation` (browser session) |
| Scoped event access | `eventAccessOverview`, `eventManagers`, `setEventManager`, `organizationAudit` (organization manager browser session) |
| Public discovery | `publicEvents`, `publicEvent`, `appInfo` (no account required) |
| Own identity | `viewer` (own identity and memberships) |
| Events | `events`, `event`, `saveEvent`, `addEventDates` |
| Staffing structure | `saveJob`, `saveShift`, `deleteJob`, `deleteShift` |
| Participation | `signupGuidance`, `signup`, `myRegistrations`, `cancelRegistration`, `invitedEvents` |
| Guest participation | `guestInvitation`, `beginGuestParticipation`, `guestPortal`, `guestSignup`, `guestCancel` (guest capabilities for authorized dates, without account login) |
| Event attendee invitations | `createEventInvitation`, `eventInvitation`, `acceptEventInvitation`, `eventInvitations`, `revokeEventInvitation`, `eventAttendees`, `removeEventAttendee` (browser sessions only) |
| Assignment candidates | `assignmentCandidates` (authorized event managers, including scoped agents) |
| Organizer management | `members`, `coverage`, `assignVolunteer`, `removeAssignment` |
| Agent credentials | `agentTokens`, `createPersonalToken`, `createAgentToken`, `revokeAgentToken` (browser session only) |

Check `appInfo.emailEnabled` for local email availability and `appInfo.guestEmailEnabled` for guest verification. Guest email defaults off even with account email enabled. `appInfo.externalMessagingRequired` reports the effective local policy. When true, `recoverAccount` and `rotateRecoveryKey` return `FEATURE_DISABLED`. Keys issued during signup and resets can only be used after the policy changes. With SMTP disabled, existing registration and offline recovery operations work unchanged. Email-only operations require the corresponding feature.

- Signed out, call `requestEmailVerification(email)`, then supply the same `email` and `verificationCode` to `registerAccount`. Supply both fields when `externalMessagingRequired` is true. Otherwise omit both for key-only signup. Any supplied email must be verified. Registration creates a separate identity even if another account uses that mailbox.
- In a local browser session, query `recoveryEmail` for your own address. Call `requestEmailVerification(email)` for the new mailbox and `changeRecoveryEmail(currentPassword, email, verificationCode)`. The code is bound to the account's credential state. The previous address receives a change notice.
- Signed out, call `requestPasswordReset(username)`. The result does not disclose whether a matching verified account exists. The UI removes the token from `/login#reset=...` and calls `resetPassword(token, newPassword)` to receive a replacement offline key. Password changes, key rotation and email changes invalidate earlier reset links. A successful password change or reset sends a security notice to the verified address.
- Codes, reset links and guest selection tickets are single use. They expire after 15 minutes or a restart. Never log them or include them in query strings.

Account creation returns a stable user ID and one-time recovery key; it does not create membership or sign the browser in. Password/recovery mutations use GraphQL variables over HTTPS with CSRF and must not be logged. Recovery/key replacement return a new one-time secret, never the stored hash. Password reset/change invalidate existing local-password sessions and revoke agent tokens. These operations are not an OAuth password grant.

`viewer.memberships` and `members` expose scoped `canManage` and `canOrganize` capabilities. Organization management implies all-event management; `Event.canManage` additionally reflects an individual event grant. A user can have different permissions in each context. Organization/member/invitation administration is browser-session-only in this slice. Scoped agent tokens continue to support authorized staffing operations and are bounded by their owner's current membership and event permissions; no permission comes from merely signing in. Account-free public participation is not yet enabled.

An invitation's `token` is returned once on creation, while listing returns metadata only. Signed-in preview shows the organization/scope before explicit acceptance. Individual invitations expire after seven days, are single-use, can be revoked, and depend on the issuer retaining management permission. Retrying acceptance as the same still-enrolled user is idempotent; another user or a removed member cannot reuse the link. List operations accept bounded `first`/`offset`. Access audit responses contain actions/actors/target IDs and no credential or invitation secret.

For example, an authenticated client can request its authorized organization identifiers:

```graphql
query MyWorkspace {
  viewer { id displayName memberships { organizationId organizationName canManage canOrganize } }
}
```

Events and list operations use `first` and `offset` (maximum first 100, offset 10000). Event lists return a total; other lists use page-length navigation. The pilot UI pages event lists, registrations, and coverage, and offers the first 100 organization members for assignment. Event nesting is also bounded to 20 jobs and 100 shifts per job.

`signupGuidance(eventId: ID!)` returns each shift's ID, the caller's current confirmed registration ID (if any), and a time-conflict flag based on the caller's confirmed bookings across events. It applies the same visibility and token organization boundaries as `event`; it exposes no other participant's identity or registration details. The result is bounded by the event's staffing limits and does not depend on a page of registration history. Cancelled bookings do not cause conflicts, and adjacent shifts are allowed. Guidance is a snapshot: refresh to see changes made elsewhere, and always handle authoritative signup rejection if availability or commitments change.

Write inputs have bounded strings and validated date/time, visibility, revision, and capacity fields. The UI uses event-zone local times; API shift inputs are ISO instants. Signup/assignment require a fresh UUID `requestId` for a new intent; retry the same ID after an uncertain response. Reusing it for another action fails. Cancellation/removal are idempotent. Metadata edits need the current event `revision`; a stale edit must reload before retrying. Creation is not automatically retried. Business checks are transactional, not guaranteed by GraphQL's field execution order.

## Event series

With [personal hosting](running.md#personal-hosting) enabled, a signed-in account sees `viewer.personalHostingEnabled`. Read `viewer.personalWorkspaceId` separately from `memberships`. It stays null until the first personal draft or checkout. Omit `EventInput.organizationId` on creation only to select Personal. Send `visibility: HIDDEN` with `signupOpen: false`. Use the returned organization ID for listing, editing and publishing. Provide a shared organization ID explicitly to create events there. Personal API keys cannot host.

Only the personal owner can call `setPersonalCohost(eventId, userId, enabled)` for a registered attendee. Read `eventAttendees.cohost` as the owner. Remove the grant before removing attendee access. The grant applies to that event alone. Review `accountDeletionPreview.personalEvents` before confirming deletion.

Every `saveEvent` creation starts a new series. Read `Event.seriesId` on each dated event. With `groupSeries: true`, `events` and `invitedEvents` count and page series after access and period filtering. Match each representative in `items` to `series { id title dates }` by ID. Open the event directly for one visible date. For multiple dates, repeat the query with `seriesId` and grouping off to list the individual schedules. The default remains one result per event. Use `seriesDates(eventId)` for chronological navigation within the caller’s memberships and invitations. Creation and date changes use the event timezone. Opening signup and new bookings check the event end instant, including overnight events. Retrying a completed request still returns its original result.

`addEventDates(sourceId, revision, dates)` requires organization organizer access via a browser or writable organization key. Check `Event.canAddDates`. Pass 1–12 distinct ISO dates and the source event revision. All local start dates in the series, including earlier additions and drafts, must fit in 12 months from the earliest date. Each new date copies the selected event interval, shifts, capacities and supply requests at local wall times with fresh IDs, hidden visibility and closed signup. No supply commitments carry over. A conflicting date or invalid clock transition rejects the batch. New titles include the date. Bookings, management grants and signed-in attendee invitations stay on the original event. Guests with series access receive individual attendee grants for new dates while their original grant remains active.

### Time and publication

Supply both `EventInput.startsAt` and `endsAt` as ISO instants. Omitting both on creation defaults to a local day capped at 24 elapsed hours. Omitting both on an unchanged date and timezone preserves the saved interval. The local start date must match `eventDate`. Each shift fits entirely within the event and can start after midnight. A date move preserves local shift times and requests reconfirmation for affected reservations. Once a previously published event starts, its interval is locked.

Saving as `PRIVATE` or `PUBLIC` publishes the event permanently. `HIDDEN` is only for closed drafts. Use `deleteDraft(id, revision)` for a never-published draft without manager invitations. Read `published`, `publishedAt`, `firstPublishedAt` and `cancelled` separately from signup availability.

### Schedule changes and responses

Use `saveEvent` and `saveShift` with the current revision. A schedule edit, affected reservations, queue closures and private notices commit together. The [schedule change rules](volunteer-signup.md#schedule-changes) describe which changes need a response.

- `Registration.status` and `GuestRegistration.status` expose `AWAITING_RECONFIRMATION`. The place still counts toward `filled`. Read `awaiting` on signup guidance, personal supply records, supply requests for the current participant and organizer contributor records.
- Query `reconfirmations` for personal requests or supply `managedEvent` for the organizer view. Guests use their private `returnKey`. A response ID identifies a particular reservation and schedule. Do not reuse it after a change.
- Call `respondToSchedule(eventId, ids, confirm)` with one ID to accept or decline, or submit multiple IDs in the same event for atomic confirmation. Managers confirming for someone else must pass `agreed: true` after obtaining agreement. Guest responses require `returnKey`. Agent tokens cannot respond. Refresh after a stale response or conflict.
- Personal feeds omit provisional registrations. Reconfirmation restores the existing UID with the new times.

### Schedule cancellation

1. Call `cancellationDates(eventId)` for manageable, unfinished published dates in a series. Select distinct `eventIds` in one series. For one shift supply its `shiftId` and just its owning event ID.
2. Show `cancellationPreview(selection)` and confirm its impact. Pass the same selection, returned `version` and optional shared `reason` to `cancelSchedule`. A stale impact requires review. Cancellation commits all selected dates together and cannot be undone.
3. Read `cancelled` on events and shifts and `cancelledBySchedule` on registrations. `cancellationInbox(page)` returns private cancellation and schedule change notices from the last 90 days in pages of 20. Use `setCancellationEmail` to change the independent opt-in. Guests supply their private `returnKey` and, when subscribing, `guestEmail`. Agent tokens cannot manage personal preferences or read the inbox.

## Supplies

Organizers and event managers use `saveSupply` with the event ID, item name, description, positive integer quantity and `durable` flag. Include the request ID and current revision for edits and deletion via `removeSupply`. While committed, only the requested quantity can change through `saveSupply`. Use [staffing adjustments](#staffing-adjustments) to go below the committed total.

Use `supplies(eventId)` for quantities, your own commitment and available dates. Only managers receive contributor names for the selected event. Guests pass their private `returnKey` on both reads and commitments. Do not log or put it in a URL.

Read `mySupplies` for your own unended commitments. If event access ends, personal withdrawal remains possible and the event link and title are omitted.

For `commitSupply`, pass each selected request’s `id`, `revision`, `eventDate` and `mine` as `previous`. The quantity is your new total on each date. Zero withdraws. Consumables require one date per operation. Matching durable requests copied within a series support multiple dates. Choose specific returned dates even for the entire series. If one date cannot accommodate the change, the whole operation fails. Refresh before trying again.

## Errors and limits

Staffing retry receipts expire during cleanup 90 days after event end. Clients should read the current schedule to reconcile older requests. Billing retries are independent.

Transport/authentication/CSRF failures can return HTTP 4xx. GraphQL validation, execution, and domain errors can accompany HTTP 200 and partial/null `data`. Check both HTTP status and `errors`; success requires the intended operation result. Safe domain codes currently include `UNAUTHENTICATED`, `FORBIDDEN`, `NOT_FOUND`, `INVALID_INPUT`, `CONFLICT`, `CLOSED`, `FULL`, `OVERLAP`, and `LIMIT_EXCEEDED`. Internal exceptions do not expose SQL, stack traces, contacts, or credentials. GraphQL's transport and validation errors may have their own classifications; not every failure is a domain error.

Requests must be JSON with Content-Length, at most 64 KiB, with documents at most 32,000 characters. HTTP batching is disabled, maximum depth is 12, complexity 1000, and responses time out after 10 seconds. Lists remain bounded. Per-address pilot request limits return 429 with Retry-After. Introspection is available within the limits; authorization remains at the application boundary. Keep schema changes additive where possible, use deprecation before removal, and validate checked-in client operations in CI.

See [pilot decisions](decisions/003-staffing-pilot.md) for event visibility, edit policies, consent boundaries, and agent permissions.

## HTTP diagnostics and UI

`GET /` and event/registration deep links serve the interactive React client. `GET /api/v1/status` returns non-sensitive application identification; it is not a REST staffing API. Aggregate `/actuator/health`, `/actuator/health/readiness`, and `/actuator/health/liveness` remain available without component details. Readiness includes database connectivity. Other Actuator endpoints are not exposed. No fixture HTTP endpoint exists.

## Public event browsing and proximity search

`publicEvents(input: PublicSearchInput!, first: Int = 12, offset: Int = 0)` returns only PUBLIC events explicitly opted into discovery. `publicEvent(id: ID!)` also permits PUBLIC unlisted links. Neither query requires login or exposes participant identities; missing/private/hidden detail returns the same `NOT_FOUND` response. Cookie clients still obtain CSRF from `/auth/csrf`. Existing staffing checks remain; signup now accepts organization membership or an accepted event-attendee grant.

```graphql
query Nearby($input: PublicSearchInput!, $offset: Int!) {
  publicEvents(input: $input, first: 12, offset: $offset) {
    total
    items { id title organizationName location eventDate timezone signupOpen distanceKm }
  }
}
```

For example, pass `input: {fromDate: "2026-12-07", throughDate: "2027-03-07", latitude: 33.65, longitude: -96.91, radiusKm: 40}` and `offset: 0` as GraphQL variables. Dates are inclusive event dates, not UTC shift instants. A date window can span at most 366 days; pages accept first 1–50 and offset 0–10000. Omit coordinates and radius together for chronological browsing, or supply both coordinates and radius 0.1–500 km for nearest-first results. Equal-distance matches sort by date and ID. Events without coordinates cannot match distance searches. Distances are approximate straight-line kilometers. Counts use the same filters as results.

`EventInput` adds optional paired `latitude`/`longitude` and `discoverable` (default false). Listing requires PUBLIC visibility, independent of `signupOpen`. Existing events migrate to unlisted. Public DTOs omit exact venue coordinates; authorized event views retain them for editing. Organizers must publish only suitable venue locations. Client search positions are not stored. See [decision 006](decisions/006-public-event-discovery.md) for privacy and deployment boundaries.

`/discover` and `/public/events/:id` are anonymous responsive UI routes. When discovery is enabled, the signed-out root opens discovery; `/login` and protected event links continue to support account login. There is no geocoding service, map, or cross-deployment directory.

The deployment flag `RALLYBORO_PUBLIC_DISCOVERY` defaults to false. `appInfo.publicDiscoveryEnabled` reports its effective value. Disabled `publicEvents` calls return `FEATURE_DISABLED` without querying results/counts; public link detail remains available independently of the discovery flag. Clients must hide/disable discovery controls according to this capability. This is not a switch that makes a PUBLIC event private.

## Private-event attendee invitations

[Decision 007](decisions/007-private-event-attendee-invitations.md) adds participation in one event without organization membership or management authority. An event manager calls `createEventInvitation(eventId)` in a browser session; it returns a one-time token and non-secret metadata. Share `/event-invite/:token` privately. No phone/email is required. Signed-out preview is denied; after sign-in, `eventInvitation(token)` previews the event and `acceptEventInvitation(token)` explicitly accepts. Acceptance reserves no shift. The original organization invitation API continues to grant membership/management; these APIs do not.

`invitedEvents(first, offset)` pages the caller's visible attendee-granted events; HIDDEN events and grants for other users are excluded from both results and total. `Event.organizationName` identifies the hosting organization across workspace contexts. `Event.canParticipate` reports current membership/attendee entitlement and visibility; clients should use it for signup controls. Authoritative checks still run after the event lock. An account with no memberships can use invited events, authorized event links, and personal registrations.

Managers page `eventInvitations` and `eventAttendees` and can `revokeEventInvitation(eventId,id)` for an unused link or `removeEventAttendee(eventId,userId)` for accepted event access. These are browser-session operations. Removing access preserves existing bookings/history and self-cancellation; remove assignments separately when needed. `assignmentCandidates(eventId,first,offset)` returns organization members plus event attendees, with IDs, display names, event references and guest status, without duplicate identities; only event managers can call it. Organizer assignment follows the same entitlement, capacity, and overlap rules as self-signup.

Individual invitations expire in seven days, are single-use, and store only token hashes. Only the current entitled accepting account can retry an accepted token; it cannot restore removed access. Unused invitations become permanently revoked when the issuing manager loses authority, even if later regranted. HIDDEN events block invitation creation/preview/acceptance and signup. Closed visible events may accept invitations for later signup. Existing organization membership is an independent access path; accepting an event invite as an organization member adds no redundant attendee grant. Previously accepted attendee grants remain independent if that person later joins/leaves the organization.

All lists use bounded first 1–100/offset 0–10000. Event invitations have a 100-outstanding limit; list/audit responses omit tokens. Current UI assignment candidates remain limited to the first 100 eligible people. Agent access to authorized staffing remains supported, but invitation/access administration requires a browser session; no new event-scoped token system is introduced. Never log invitation variables/URLs or publish them in screenshots/issues.

## Organizer-managed guests

`appInfo.managedGuestsEnabled` reflects [deployment configuration](running.md#organizer-managed-guests). Event staffing permissions apply. Use the following operations for commitments agreed offline.

- `managedGuestCandidates(eventId, name, managedOnly)` lists up to 100 eligible people, optionally matching the full name case-insensitively. Use `managedOnly: true` for supplies. Distinguish people by event reference and ask before creating another identity. Names never merge records.
- `assignManagedGuest(input)` returns the guest ID. Provide `eventId`, a fresh `requestId` for each intent, and exactly one of `name` or an existing managed `guestId`. For a shift send `shiftId` and optional `answers`. For a supply send one `supply` selection with request ID, revision, event date and previous quantity, plus the desired total `quantity`. Reuse the same request ID and inputs when retrying a lost response. Normal `assignVolunteer` also accepts optional answers.
- `eventAttendees` and `assignmentCandidates` expose `managed` and `canIssueClaim`. An authorized browser session calls `guestClaimLink(eventId, userId, revoke)`. The response contains the new token once, or null on revocation. Share as `/guest#claim=…`. Only the digest is stored. Replacement, revocation, expiry after seven days or consumption invalidates the link. The server checks issuer authority and the attendee grant again at redemption.
- Use `guestClaim(token)` to review the name, event, reference and series scope. Generate a fresh private return key as described below. When guest email is enabled, request a code with `requestGuestCode(email, invitation: "claim:<token>")`. Submit `claimGuest(token, returnKey, email, verificationCode)` only after the volunteer confirms. A successful claim issues regular guest access with the same participant ID and existing grants. Agent credentials cannot issue or redeem claim links.

## Guest invitations and private return keys

[Decision 008](decisions/008-guest-return-links.md) adds account-free participation through individual invitations created with `createEventInvitation(eventId, allowGuests: true)`. The default is false. Guest-enabled links use `/guest-invite/:token`; only these allow anonymous `guestInvitation(token)` preview. Existing account-only links retain signed-in preview. A guest-enabled link may still be accepted through the existing account flow. `EventInvitation.allowGuests` identifies the mode.

With guest email disabled, the UI creates a cryptographically random 32-byte, base64url-encoded return key (43 characters), shows `/guest#key=...`, and requires save acknowledgement before acceptance. API/agent clients must generate equally strong random keys. Call `beginGuestParticipation(token, displayName, returnKey)` while signed out. For single-use invitations it atomically consumes the invitation and creates a guest domain identity/participant, attendee access, and a hash-only return credential. The same invitation/key retry is idempotent, including simultaneous retries; another key cannot reuse a consumed invitation, and a key cannot be reused for another invitation. No login credentials, organization membership, or management grants are created. No automatic account linking by names/contacts occurs.

`guestPortal(returnKey, eventId, first, offset)` returns this guest's display name, event/availability, personal signup guidance, and event-filtered registrations. `GuestEvent` intentionally omits management capabilities, organization IDs, revision controls, and participant identities. `guestSignup(returnKey, shiftId, requestId)` and `guestCancel(returnKey, id)` enforce the key's event/identity boundaries before reusing staffing transactions. Use `GuestPortal.dates` to select an accessible date. Omitting `eventId` selects the invitation date when available. New guest joins through organization-wide organizers cover the series, including future additions. An event-only issuer can only grant their own date. Existing return keys retain their original scope. Each date has its own attendee grant. Removing it preserves that guest’s access to their own past and current bookings on that date. Signup still checks entitlement, open/visible status, capacity, overlap, and UUID retry receipts. Reuse the same request ID after an uncertain signup response.

Guests can be manager-assigned after accepting; assignment candidates and attendee lists expose a `guest` indicator to authorized managers. Removing attendee access blocks new signup but preserves own bookings/history and cancellation through the existing key. Consumed invitations do not restore removed grants. Guests without booking/history after removal cannot view the event. Same-key conflicts are enforced; matching names or separate keys/accounts are not verified identity matches.

Guest keys are independent capabilities, not account/agent credentials. They do not authenticate `viewer`, organization/member/invitation administration, or general staffing queries. Do not put them in `Authorization: Bearer`; send them as GraphQL variables with an anonymous CSRF cookie/token. Organization agent credentials are rejected on guest operations so read-only/scope restrictions cannot be bypassed by mixing credential types. A normal signed-in browser may open a saved guest return link, but must use its account or sign out before creating a new guest profile.

Keys belong in URL fragments, never paths/query strings. The UI removes the fragment and uses memory plus optional tab-scoped session storage; **Clear guest link from this tab** removes the local copy, and local storage is not used. No keys are returned by listing/audit responses or stored in plaintext. Do not log variables/storage or enable traces with real credentials. Invalid/lost keys have no name-based recovery; managers can cancel/reinvite, not retrieve keys or transfer identity based on display names. Guest starts default to 30 per address per minute (`rallyboro.guest-starts-per-minute`), in addition to request/query limits. Paging accepts first 1–100/offset 0–10000.

When guest email is enabled, call `requestGuestCode(email, invitation: token)` and include `email` and `verificationCode` in `beginGuestParticipation` with a fresh random return key. The code only works for that invitation. Keep the same key for an uncertain retry. After the transaction commits, the verified mailbox receives the private return link. The session lasts up to 24 hours. Existing private links retain their original behavior.

To recover a guest, call `requestGuestCode(email)` without an invitation and pass the code to `guestChoices(email, verificationCode)`. Choose the matching guest and event, then call `resumeGuest(ticket, returnKey)` with a fresh random key. This replaces that guest's previous session. Guest access never creates an account session or merges identities. The database stores a keyed address tag for guest lookup and encrypted addresses for local accounts. See [deployment and key backup](running.md#optional-verified-email).

## Import guest commitments

Use a browser signed into the destination account within the past ten minutes. A guest key alone or an agent token cannot authorize either operation. Use the active private key as a GraphQL variable. For expired email sessions, verify the mailbox and resume the selected guest first. Each link requires its own review.

1. Query `guestImportPreview(returnKey)` for `guestName`, `accountName`, visible `dates`, `futureDates`, `commitments`, `conflicts` and an opaque `version`. The preview makes no changes.
2. Show the destination, combined supply totals and consequences. Resolve duplicate places or active requests for the same shift and overlapping confirmed commitments before retrying. Ended bookings and cancellations remain history. Provisional places still require reconfirmation.
3. After explicit consent call `importGuestCommitments(returnKey, version, confirmed: true)`. A changed review or conflict rejects the entire operation. Refresh the preview before retrying. Success returns `true` and permanently disables guest access. If the response is lost, check the account schedule before retrying.

The account receives remaining event grants, registrations, answers, request history and supply commitments. Account contact and notification rules apply immediately. Automatic promotion requires renewed consent. The import sends no messages and does not grant membership or manager access. See [decision 008](decisions/008-guest-return-links.md#permanent-account-import).

## Group signup links

[Decision 009](decisions/009-event-group-links.md) extends the event invitation routes and acceptance operations to reusable group links. Browser-session managers use the following operations.

- `eventShareLink(eventId)` returns the current unrevoked link metadata, including an expired link, or null. `eventInvitations` continues to list individual invitations only.
- `createEventShareLink(eventId, allowGuests, expiresInDays, replaceId)` returns a token once and the invitation metadata. Guests default to disabled. Supply 1–365 days or null for no expiry. The UI sends seven days by default. Omit `replaceId` for the first link. Supply the current link ID to rotate it. A stale ID returns `CONFLICT`. After a lost creation response, check current metadata before replacing the link.
- `revokeEventInvitation(eventId, id)` revokes either kind of link. Previously accepted access is independent. Use `eventAttendees` and `removeEventAttendee` to manage access.

`EventInvitation.reusable` distinguishes group links. **Schema change** — `EventInvitation.expiresAt` is now nullable for non-expiring links. Individual invitations always have an expiry. Regenerate typed clients and handle null before formatting a date.

Use the same account or guest preview and acceptance operations described above. A reusable link stays available after acceptance. Each guest supplies a distinct private return key and reuses it on retries. Never distribute the guest return key as the group link.

## Event printing

The manager-only query `eventPrint(eventId)` reads one occurrence in a single consistent snapshot, independent of Coverage pagination. It returns event details, generation time, active shifts with confirmed and provisional volunteers, and supply requests with current contributions. A cancelled event is unavailable. Pending, waitlisted and cancelled entries are excluded. Each person exposes only a display name, event reference, guest flag and reconfirmation flag.

The client groups and filters shifts and prints the selected sheets together. Opening the dialog again refreshes the snapshot. The operation stores no document or attendance records.

## Staffing adjustments

Event managers can query `adjustmentRoster(target)` with an event ID and exactly one of `shiftId` or `supplyId`. It returns all held places for that target, including provisional ones, with event-scoped references, quantities, available destination shifts and a version for review. Display the proposed changes and [notice policy](volunteer-signup.md#reassignment-and-capacity-reductions) before submitting.

Call `adjustStaffing(plan)` with write access, the same target, version, positive capacity and a list of changes keyed by held place ID. Omitted places stay unchanged.

- For a single transfer keep capacity unchanged. Set `retain` to zero and specify either `replacement` from `assignmentCandidates` or a destination shift ID in `destination`. Set `agreed` only after confirming agreement with every receiving volunteer.
- For a shift reduction set `retain` to zero on each release. Include a destination only for a move. The remaining count must equal the new capacity.
- For supplies set `retain` to each changed contributor’s new quantity. The sum including unchanged contributions must equal the new request quantity.

The server rechecks the roster under the event lock. A failure rolls back all changes. After a stale version or uncertain response, reload the roster and review the result before submitting again. The audit records the actor, time, original commitment, old and new limits, quantities and any replacement registration.

## Staffing and account fields

- Read `Job.revision` or `Shift.revision` and include that value in the corresponding input when updating an existing row. Omit it when creating a row. Missing or stale revisions on updates return `CONFLICT`. Refetch and review conflicting edits before resubmitting. Event, job and shift revisions are independent. Use a regional IANA timezone such as `America/Chicago` or `UTC` for events.
- Organizers can add jobs and shifts after signup. Confirmed and provisional bookings protect the job details and set the minimum capacity for ordinary edits. Moving a shift requests reconfirmation.
- To remove an unbooked shift, call `deleteShift` with its ID and revision. For `deleteJob`, include the job ID, revision and a `shifts` list of every current `{id, revision}` pair (empty for a job without shifts). Removal fails if the list has changed or any shift has a confirmed or provisional booking. Cancelled registration history is retained.
- `Registration.booked` and `GuestRegistration.booked` contain the reserved job and interval, updated when the booking moves. A cancelled registration retains its last recorded schedule. Use `shift` for the live schedule.
- Organization member and viewer membership references match within an organization. Event, guest portal, assignment candidate and registration references match within an event for the same participant. These short labels help distinguish people with identical names. They are neither credentials nor proof of identity. Keep using IDs for mutations.
- `Member.canOrganize` includes organization management. `directOrganizer` reports the independent grant. Use it when editing permissions. `eventGrantCount` reports the number of independent event grants to organization managers.
- `appInfo.minimumPasswordLength` is the deployment minimum for new passwords, measured in Unicode code points. The 72-byte UTF-8 maximum still applies. Password login does not enforce new-password rules.
- `agentTokens(historyOffset: 0, historySize: 25)` returns all active tokens followed by the requested page of expired or revoked tokens, newest expiry first in each group. History is cleaned up 90 days after expiry or revocation. History size accepts 0–100 and offset accepts 0–10000. Each token includes its organization name, expiry and server-calculated expired and revoked flags. Issuance locks the organization and then the user, rechecks the local session version and membership, and enforces the ten-token quota across organizations.

## Deployment discovery

On the application origin, start with `/.well-known/api-catalog` (RFC 9727) or follow the HTML `service-doc` and `service-desc` links to `/api/docs` and `/api/schema.graphql`. The HTML reference lists the running GraphQL operations. Download `/llms.txt` for a credential-free setup guide and supply your deployment origin separately. Query `appInfo` for deployment flags. Discovery grants no access to private data.

## Contact preferences and event management

Browser sessions use `contactProfile` to read their own profile, revision and sharing settings. The `events` list includes each event with a confirmed assignment once until seven days after it ends, including events outside the user’s memberships. Its flags represent explicit event choices. A null profile means encrypted contact storage is disabled. `saveContact` replaces the phone, email and all four required ID lists at the current revision. `sharePhone` and `shareEmail` select member organizations. `eventPhone` and `eventEmail` select events with confirmed assignments. Canceling the last confirmed shift removes the event selection. An empty list clears that field for the corresponding scope. Removing a membership deletes its selections. These optional details are independent of the verified recovery address.

Organization managers can query `memberContact` for their members. Event managers can query `assignmentContact` by confirmed registration ID. A field is visible on an assignment if the participant selected the organization or that specific event for that field. Seven days after event end, `assignmentContact` returns no contact fields, including those shared through the organization. Only organization selections apply to `memberContact`. These operations reject API keys. The `Registration.guest` flag distinguishes guests without exposing contact information.

`eventAccessOverview` lists organization-wide managers and individual event grants by date. Use `eventManagers` for identities and paged grant editing. Every current owner has `Member.owner` set. Individual event grants cannot be added or revoked for owners.

## Organization group links

Organization managers use browser sessions for link management. `organizationShareLink(organizationId)` returns the current unrevoked link metadata, including expired links, or null. `organizationInvitations` lists individual invitations separately. The limit of 100 outstanding individual invitations is independent of the group link.

- Call `createOrganizationShareLink(organizationId, expiresInDays, replaceId)` without a replacement ID for the first link. Omit the duration for seven days, specify 1–365 days or pass null for no expiry. Save the returned token immediately. Share the resulting `/invite/{token}` URL or QR code privately.
- To replace the link, supply its current ID as `replaceId`. On `CONFLICT` or a lost response, refresh the metadata before deciding whether to replace the current link. Use `revokeInvitation(organizationId, id)` to revoke it without a replacement.
- Signed-in recipients preview with `invitation(token)` and explicitly join with `acceptInvitation(token)`. Check `Invitation.reusable` and handle a null `expiresAt`. Group links grant volunteer membership only. Existing members keep their permissions and repeat acceptance creates no duplicate membership.
- Revocation, replacement, expiry and issuer loss of management rights stop further joins. Existing memberships remain. Removing a member blocks that account from rejoining with the distributed link, including members who originally joined by another route.

## Member event invitation email

Check `appInfo.memberInvitationsEnabled` before offering [member invitations](running.md#member-event-invitation-emails). Membership links and event access grants are independent. These operations use browser sessions except for the signed unsubscribe link.

- Read `memberInvitationPreferences { verified subscribed }` for the current account. Call `setMemberInvitations(organizationId, subscribed)` to update one membership. New memberships start unsubscribed.
- Organization-wide organizers call `memberInvitationPreview(eventId, scope)` with `THIS`, `FOLLOWING` or `ALL`. The result includes a sample subject and body, eligible names, references, member IDs and an opaque revision. Addresses remain private. Individual messages omit ineligible dates.
- Confirm with `sendMemberInvitations(eventId, scope, allEligible, members, revision)`. Pass selected IDs with `allEligible: false`, or pass an empty list with `allEligible: true` for the entire reviewed audience. A stale preview requires a fresh review. The returned count and `organizationAudit.recipientCount` record queued messages. No grants or bookings are created.
- After explicit confirmation, the email link calls `unsubscribeMemberInvitations(consent, token)` using the private URL fragment. It only withdraws the original subscription. A later opt-in gets a new consent identifier.

## Organization ownership

Organization managers can query `organizationOwnership(organizationId)` for `viewerIsOwner` and `ownerCount` independently of member pagination. Only a current owner using a browser session signed in within the last ten minutes can call `changeOwnership(organizationId, userId, action)`. Confirm the target’s name and member reference before submitting. The change takes effect immediately.

- `ADD` makes an existing organization manager an equal owner.
- `TRANSFER` adds the selected manager and returns the caller to manager in one transaction. Other owners keep their roles.
- `REMOVE` returns an owner, including the caller, to manager if another owner remains.

The server serializes changes per organization. Stale roles and last-owner removal return `CONFLICT`. Refresh the member list before retrying. Neither invitations nor ordinary permission changes grant ownership. Access history records `OWNER_ADDED` and `OWNER_REMOVED` with actor and target, including both entries for a transfer.

## Account deletion

Use a signed-in browser. Both operations apply only to the current account. API keys and guest return links cannot authorize deletion.

1. Read `accountDeletionPreview`. Show `organizations { id name soleOwner }`, the `administrator` flag and counts of `shifts`, `requests` and `supplies`. The supply count represents commitments across event dates, regardless of quantity. Keep the opaque `version` for this review.
2. Resolve sole ownership in each affected organization. System administrators must first be removed from the deployment configuration. Refresh the preview after these changes.
3. Within ten minutes of signing in, require the person to type `DELETE` and pass the entered text as `confirmation` to `deleteAccount(version, confirmation, acknowledgeBilling)`. When `personalBilling` is present, show `credits`, `creditsFromCancellation`, `passExpiresAt` and `pendingPurchases`. Require separate acknowledgment of forfeiture before sending `acknowledgeBilling: true`. A stale review returns `CONFLICT`. Discard the confirmation and review again. A successful response returns `true` and invalidates every session.

The transaction withdraws pending requests, cancels shifts whose booked end is still ahead and releases supplies until the event ends. This includes commitments awaiting reconfirmation. Eligible waitlist promotions retain their normal cutoff and notifications. There is no separate organizer alert.

Deletion removes memberships, event grants, login methods, contact data, calendar credentials, API keys, push devices, inbox notices and qualification answers. Outstanding invitations and guest claim links issued by the account are revoked. Organization events, templates, credits, passes and financial history remain intact. See [data retention](running.md#data-retention) for historical references.

## Personal calendars

Under **My registrations → Calendar export & subscription**, download a one-time iCalendar file or subscribe for automatic refreshes. Each confirmed, unended shift and each confirmed Yes RSVP has its own stable UID. An RSVP covers the full event interval. Upcoming exports omit pending reconfirmations, declines and tentative responses. Files include the booked job and UTC times, current event title and venue. No participant names, contact data, links or credentials are included.

- Browser sessions can query `personalCalendar` for all upcoming bookings or pass `registrationId` for one. `guestCalendar(returnKey, registrationId)` exports one upcoming booking or all upcoming confirmed shifts and Yes RSVPs on the guest link when the ID is omitted. `guestEventCalendar(returnKey, eventId)` exports the entire authorized schedule for one date as free time. All return iCalendar text. API keys cannot access either.
- A browser session can call `subscribeCalendar` to obtain a secret once. The feed URL is `/calendar/{secret}.ics` on this deployment. Use `calendarSubscriptionId` to get the current non-secret ID. Pass this ID as `replaceId` when replacing a link, or as `id` to `revokeCalendar`. One active link per account covers every organization and invited event. It excludes guest identities. Password changes and resets invalidate it.
- The URL alone grants read access, including private event details. The calendar provider must be able to reach the HTTPS endpoint. Clients control refresh times, and revocation cannot erase previously saved entries.

## Templates and signup questions

Check `appInfo.templatesEnabled` before showing template controls. The default is false. Disabled deployments return `FEATURE_DISABLED` for all four operations. Organization organizers can use `eventTemplates`, `saveTemplate`, `applyTemplate` and `deleteTemplate`. Writes require write access. Include the current revision when changing, applying or deleting a template. Creating requires a source event ID. Supplying a source on update replaces the snapshot. Omitting it changes only the name and description.

Preview by adding each returned offset in calendar days to the selected start date. Submit the retained offsets to `applyTemplate` with that same start date. The server validates the complete selection in one transaction and returns the new hidden event IDs in chronological order.

Job and shift inputs accept up to ten optional questions each. Omission preserves existing definitions and an empty list clears them. Send existing question IDs on edits. Changing the prompt, answer kind or options produces a new ID. Choice questions need 2–20 unique options. Combine job and shift questions at signup. Send only answered questions as `{questionId, values}` in `signup` or `guestSignup`. Use one string per answer except for multiple choice, which accepts several distinct choices. Yes/no values are `Yes` and `No`. Dates use YYYY-MM-DD. Short and long text limits are 250 and 2,000 characters. Retry a signup with the same request ID and answer payload.

Use `previousAnswers` or `guestPreviousAnswers` to suggest the participant's latest answers for unchanged questions in this series. Suggestions exclude [expired answers](running.md#data-retention). Require confirmation before submitting. Registration answers include the original prompt. Only the participant and authorized event managers can read registration answers. No answer is required, including for organizer assignments.

## System administration

`viewer.systemAdministrator` indicates whether the current browser session has [deployment-configured access](running.md#system-administration). The server checks each operation independently. API keys, including keys belonging to administrators, cannot use this capability. Guest return keys do not authorize these operations.

- `systemOrganizations(query, offset)` returns organization IDs and names only. Supply a nonblank case-insensitive name fragment or exact UUID, up to 120 characters. The default offset is zero. Display 20 rows and use the optional 21st result to indicate another page. The maximum offset is 10,000.
- `reviewSystemOrganization(organizationId)` is a mutation because each successful call appends an `ORGANIZATION_REVIEWED` entry. Invoke it on an explicit review action. Its response includes the organization ID and name and up to 25 recent system actions with actor IDs and UTC timestamps, newest first. This history excludes membership and event activity.

## One-way personal transfers

Use a signed-in browser session with personal hosting enabled. The source is always the caller’s personal workspace. Choose a shared destination from `viewer.memberships` with `canOrganize`. Event management alone is insufficient.

1. Call `personalTransferPreview(input)` with `destinationId` and one selection. Use `EVENT` with `eventId`, `TEMPLATE` with `templateId`, `CREDITS` with a positive `credits` quantity, or `PASS` with no additional fields. Template copies require templates. Credits and passes require enabled billing.
2. Show the destination, all returned dates and their coverage, and applicable balances or pass expiration. Any `UNCOVERED` date blocks the entire operation. Pass projections use the review instant. Confirmation recalculates the exact duration.
3. After explicit confirmation, call `confirmPersonalTransfer(input, version, requestId)` with the same selection, review version and a new UUID. The returned ID identifies the audit record. Repeated requests cannot repeat a move. After a conflict or uncertain response, refresh the workspaces before reviewing again.

See [transfer funding rules](billing.md#personal-workspace-transfers). No checkout, enrollment or new contact consent occurs.

## Billing foundation

Read `appInfo.billingMode` before offering billing controls. In `DISABLED`, hide all billing UI. In `EVALUATION`, show a notice before publication. Use `viewer.evaluationPricing` for the read-only catalog. Signed-in personal hosts and organization organizers receive offers. Both modes bypass event funding and reject account, checkout and grant operations. Only `ENABLED` permits paid billing. The preview catalog is empty outside evaluation.

When billing is enabled, `saveEvent` checks first publication and interval changes on published events. Existing credit redemptions and covering passes need no confirmation. Otherwise, `CREDIT_CONFIRMATION_REQUIRED` means the save rolled back and one credit is available. After explicit approval, repeat the same input and revision with the mutation argument `confirmCredit: true`. The server rechecks coverage and spends at most one credit. `COVERAGE_REQUIRED` means no credit or covering pass was available. Leave the original event intact and direct an organizer to Billing. Settlement and publication are separate actions.

- `billingAccount(organizationId, offset)` requires a browser session. Omit the organization ID to request Personal. Before first use this returns an empty history, zero credits, no pass and the usual catalog. Only the owner can read personal billing. Shared organization billing requires organizer or system administrator access. It returns current credits and UTC pass expiration, the USD catalog, active checkout providers and purchase history. A pending purchase has `canResume` set for its original purchaser. Display 20 purchases per page, using the optional 21st row to detect another page. Offsets range from zero to 10,000. Amounts are integer cents and any recorded tax is part of the total. Payment references and administrator reasons are excluded.
- `startCheckout(input)` requires a personal host or organizer browser session. Omit the organization ID for Personal or send the shared organization ID. Include the product, quantity, reviewed amount in USD cents, active provider and a fresh request UUID. A new purchase uses the server catalog. Include a pending purchase ID to try another method at its original price. Only its purchaser can do this. A repeated request UUID returns a conflict without opening another checkout. On a lost response, refresh history before retrying. The result contains the purchase ID and a hosted HTTPS redirect. Never infer payment from a browser return.
- `grantBilling(input)` requires a configured system administrator in a browser session. Supply the organization ID, product (`EVENT_CREDITS` or `PASS`), positive integer quantity in credits or elapsed days, a nonblank reason of up to 500 characters and a fresh request UUID. Reuse the same UUID and input on retry. The server returns current balances and recent system activity without granting twice. Changing a request's details requires a new UUID.

The server provides no client mutation to declare a purchase paid, redeem a credit separately from publication or override a balance. Provider settlement and event funding are internal transaction operations.

## Shift requests

Check `appInfo.approvalsEnabled` and `appInfo.waitlistsEnabled`. Set `rules { approvalRequired waitlistEnabled }` on jobs and shifts. Omit the whole input to retain existing rules. Within the input, null inherits the job setting on a shift and defaults to off on a job. Omit disabled options or send null.

Read `signupGuidance.queue` for effective settings, counts, the caller's status and automatic promotion availability. With space, use `signup` unless approval is required. With approval, use `joinShiftQueue`. When full, only a shift allowing waiting accepts new requests. Supply a unique request ID and reuse it on retries. Optional answers are captured at submission. Automatic promotion defaults off. For guest access use the private `returnKey` and provide `guestEmail` only when opting in.

- Participants can read `myShiftRequests` and call `updateShiftRequest` with `WITHDRAW`, `OPT_IN` or `OPT_OUT`.
- Event managers can read `shiftRequests(shiftId: ...)`, approve or decline pending requests before the event starts, or use `PROMOTE` with `contacted: true` after obtaining agreement. A direct assignment can approve a pending request. It cannot bypass manual promotion consent.
- Both lists take a zero-based `page` of 25 rows. A waitlist position is one-based and follows original application time. Only confirmed registrations appear on calendars. Check registration status again after a mutation or a change in availability.

## Web Push subscriptions

Use the signed-in browser session or supply a private guest `returnKey`. Agent credentials cannot manage push preferences. The browser supplies the current subscription endpoint through GraphQL variables. Treat it as a secret. The API never lists device URLs or returns the VAPID private key.

- `pushSettings(returnKey, endpoint)` returns the public application key, whether this endpoint is subscribed for the current identity and the device count. A null public key means the feature is disabled.
- `subscribePush(returnKey, endpoint)` registers an endpoint after explicit browser permission. A browser sign-in owns one account subscription. Guest subscriptions use a separate service worker scope and bind to the guest credential. Up to ten devices can subscribe for an identity.
- `unsubscribePush(returnKey, endpoint, all)` removes the matching device for the current identity or all its devices when `all` is true. Removing a device discards its queued work. Browser sign-out also removes the account device.

[Deployment and delivery](running.md#web-push-and-installation) are independent of email and calendar subscriptions. Notification clicks open current registrations or guest access. A guest may need the private return link again. No private link is stored in the worker.

## Event RSVPs

Check `appInfo.rsvpsEnabled` and `event.rsvpRules`. Omit `EventInput.rsvpRules` to keep current settings. To configure attendance supply `enabled`, `allowGuests` and optional positive `guestLimit` and `capacity`. The guest limit excludes the respondent.

Use `myRsvps` for upcoming responses on events you can still access. Query `eventRsvps(eventId, returnKey)` for counts, remaining capacity, your answer and eligible series dates. Only managers receive the named roster and decline count. Pass the guest return key only for guest sessions. Submit `respondRsvp(input, returnKey)` with `dates` containing each event ID, current revision and current response version (null for a first response). Use `ATTENDING`, `MAYBE`, `DECLINED` or null to withdraw. Provide a nonnegative guest count, zero when declining or withdrawing. Refresh before retrying a stale selection.

Managers can supply a user ID to correct an existing response or record an eligible managed guest on one date. Use `addManagedRsvp` with a fresh request ID to create a named guest and response together. Reuse that same request ID for retries of that submission.
