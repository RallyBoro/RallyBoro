# 010. Verified email for local accounts and guests

December 22, 2026. This extends [local accounts](004-local-accounts-and-scoped-access.md) and [guest access](008-guest-return-links.md). It covers transactional mail for access and recovery. Event notifications, SMS and second factors remain separate decisions.

## Activation and identity

The deployment opts in by configuring SMTP. A missing provider preserves offline signup and recovery. A delivery failure never changes the configured requirements. Use [the running guide](../running.md#optional-verified-email) for configuration and backup.

Local accounts can use recovery keys by default, even with SMTP configured. Anyone choosing email must prove control before registration completes. Setting `RALLYBORO_REQUIRE_EXTERNAL_MESSAGING=true` with SMTP configured requires verified email for new accounts and disables key-only recovery and key rotation for all accounts. Keys issued at signup or reset remain available as backups for a future policy change. With no provider, key recovery always applies. An existing user can enroll without losing access by using their current password and a verification code. A verified address is private to the account holder and may serve multiple usernames. A reset request identifies one username, returns the same acknowledgement for unknown and unenrolled accounts, and uses a fixed configured origin for the link. A reset rotates the offline key and revokes existing local sessions and agent tokens. Changing the verified address notifies the previous address.

Guests use private return links by default. Only deployments with SMTP and `RALLYBORO_GUEST_EMAIL_ENABLED=true` require new guests to verify their mailbox against a specific invitation. Returning guests verify again, choose one guest identity and receive a new 24-hour session scoped to its event. This replaces the prior key for that identity. Several participants can share a mailbox. Anyone controlling it can recover those guests. Guests who joined without email can return with their private key. If they lose it, an organizer can cancel their booking and send a new invitation. Matching a name or address never grants membership or merges identities.

## Data and operations

V10 adds nullable fields. Account email is encrypted with AES-GCM, bound to the user ID. Guest lookup needs only a keyed HMAC tag. Separate keys derive from a deployment secret kept outside PostgreSQL. Protect and back up that secret alongside the deployment's recovery material. Mail delivery necessarily exposes the destination and message to the configured provider.

Short-lived codes, links and selection tickets are stored by digest in bounded, process-local caches. Verification codes are scoped by purpose and address. A credential change invalidates outstanding reset links when checked under the credential lock. A guest ticket is checked against the previous session under the guest lock. Mail is queued after commit. A restart drops pending work and users can request another message. These tradeoffs assume a single application instance.

See [API operations](../api.md) and [guest recovery issue #27](https://github.com/RallyBoro/RallyBoro/issues/27).
