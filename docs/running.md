---
title: Running and recovering the foundation
---

# Running and recovering the foundation

## Requirements

Java 25, Docker Engine, and Compose. Maven installs Node 24.22.3 locally for the React build; no global Node installation is required for the Maven build. A Node 24 shell is needed for direct frontend or browser-test commands. `./mvnw -B -ntp clean verify` builds the executable JAR and runs integration tests in disposable PostgreSQL containers. Docker access is required; tests fail instead of silently skipping database coverage. No live database credentials are needed for tests. The browser-test host is test-only and also uses a disposable database.

PostgreSQL is operator-provided infrastructure. This repository does not provision it or store its credentials. Supply a dedicated database and non-superuser role with schema creation privileges for Flyway. Ensure the database is reachable on an existing Docker network.

## Application configuration

Keep your operator environment file outside the checkout, mode 0600, in a directory accessible only to the operator. It contains these non-secret connection settings and a password file path:

```text
RALLYBORO_DATABASE_URL=jdbc:postgresql://YOUR_DATABASE_HOST:5432/YOUR_APPLICATION_DATABASE
RALLYBORO_DATABASE_USERNAME=YOUR_APPLICATION_ROLE
RALLYBORO_DATABASE_NETWORK=YOUR_EXISTING_DOCKER_NETWORK
RALLYBORO_DATABASE_PASSWORD_FILE=/absolute/protected/path/application-password
RALLYBORO_LOCAL_ACCOUNTS=true
```

The password file contains only the application role password, never the PostgreSQL superuser credential. Restrict file access to the operator and container UID 10001, for example with a read ACL (`setfacl -m u:10001:r /absolute/protected/path/application-password`). Keep the containing directory mode 0700. Compose mounts the file read-only; the password is not placed in container environment metadata. Never commit the environment file or password file. Do not run `compose config` into shared output if adding secrets to environment values.

```bash
docker compose --env-file /absolute/path/application.env up -d --build
curl --fail http://127.0.0.1:8088/actuator/health/readiness
docker compose --env-file /absolute/path/application.env logs --tail=50 app
docker compose --env-file /absolute/path/application.env restart app
docker compose --env-file /absolute/path/application.env stop app
```

The app binds only `127.0.0.1:8088` on the host. The application container joins the existing database network. It runs with the `production` profile, UID 10001, dropped Linux capabilities, and no database administration socket. On boot Flyway validates checksums and applies new SQL migrations, then Hibernate validates entity mappings against that schema. JPA owns runtime persistence; Flyway remains the only schema writer. Open Session in View is disabled and DTOs are assembled inside service transactions. Never use Hibernate create/update to bypass migration checks. Invalid credentials, incompatible migrations, or an unavailable database cause startup failure; correct the underlying configuration and restart. Do not bypass migration validation or delete history to force startup.

For local JAR development, export the URL, username, and `RALLYBORO_DATABASE_PASSWORD` privately into the process environment, using an operator-selected connection route. `java -jar target/rallyboro-0.0.1-SNAPSHOT.jar` starts the same application. Do not put a password on the command line. Docker-network-only database hosts are not resolvable from the host JVM; use the container workflow unless the operator supplies a separate local connection route.

## Tailnet access

```bash
tailscale serve --bg --https=8443 http://127.0.0.1:8088
tailscale serve status
```

Use the HTTPS URL reported by Serve from a device authorized on the tailnet. This creates an additional tailnet-only listener; do not enable Funnel for the app. Keep unrelated Serve/Funnel listeners intact. Disable only this listener with `tailscale serve --https=8443 off`. Staffing is available to enrolled pilot users. Keep this deployment tailnet-only until broader-release access and real-data requirements are reviewed.

## Persistence verification

The first migration creates `foundation_probe` and Flyway's history table. For a disposable development database only, enable the `development` profile and `rallyboro.fixture.enabled=true` at startup. The runner inserts one fixed synthetic record without an HTTP write route. Repeated startup preserves the record; production disables this runner even if the flag is set. Never use fixture mode with real volunteer data.

## Backup and restore

The scripts use the PostgreSQL client tools already supplied by operator infrastructure. Set `RALLYBORO_DATABASE_CONTAINER`, `RALLYBORO_DATABASE_NAME`, and `RALLYBORO_DATABASE_USERNAME` for the application database. They use a container-local database connection; the operator must provide authentication accepted by that infrastructure. They do not initialize containers or install credentials.

```bash
scripts/backup.sh /absolute/protected/path/foundation.dump
# Operator creates a separate empty database owned by the application role.
export RALLYBORO_RESTORE_DATABASE=YOUR_EMPTY_RECOVERY_DATABASE
scripts/restore.sh /absolute/protected/path/foundation.dump
```

Backups are custom-format dumps created mode 0600 without overwriting an existing file. Keep them outside the checkout and protect any future personal data. Restore refuses the source database name or a nonempty target, restores transactionally without source ownership/privileges, and stops on error. Verify records, Flyway history, and app health against the restored database before deliberately changing the application URL. A failed upgrade may require restoring both the compatible application image and a pre-upgrade database backup; an older JAR alone does not undo migrations. Preserve external password/encryption material separately.

## CI

GitHub Actions runs `.github/workflows/application-ci.yml` for pull requests and pushes to `main`. Feature branches get their first run when a PR opens. The runner caches the Maven distribution by wrapper properties separately from the dependency cache. On a cache miss, `sh .mvn/bootstrap.sh` gives the checksum-verified wrapper up to three startup attempts. Build and test failures stop verification immediately.

After verification, CI passes the packaged JAR as Docker's named `build` context. This skips both source build stages and puts the tested JAR in the Java 25 runtime image. Standalone `docker build` and Compose builds still compile from source using the Node stage and Maven 3.10.2 bundled with Temurin 25. BuildKit caches dependencies between builds on the same builder. Local and CI verification use the project's Maven 3.10.1 wrapper.

With Java 25, Docker and Playwright Chromium available, run the checks locally in order. The last command also verifies the standalone source build.

```sh
./mvnw -B -ntp clean verify
scripts/test-ui.sh
RALLYBORO_TEST_PUBLIC_DISCOVERY=false scripts/test-ui.sh event-invitations.spec.ts guests.spec.ts discovery.spec.ts
docker build -t rallyboro:ci .
```

For a browser failure, check the job log or download the `browser-failures` artifact within three days. The CI reporter records the device, discovery mode, test file and line, outcome, timing and recent step locations. Compare the line numbers with the commit under test. For example, a shift creation failure can occur during submission, GraphQL validation or the subsequent event refresh.

Only `target/browser-failures.jsonl` is eligible for upload. A failure before Playwright starts may have no report. Keep local error contexts, screenshots, credentials, raw messages and server logs private. To reproduce the mobile staffing flow repeatedly on a disposable host, use `scripts/test-ui.sh staffing.spec.ts --project=mobile --repeat-each=5`.

## Optional verified email

The base Compose service runs without mail. See [the email decision](decisions/010-verified-email.md) for identity and privacy rules. Add [the email overlay](../compose.email.yml) to offer email recovery for local accounts. New guests always verify their address when SMTP is configured.

Set `RALLYBORO_REQUIRE_EXTERNAL_MESSAGING` in the deployment environment and recreate the app container to change local recovery policy. Email is the only supported messaging channel today.

| SMTP configured | Require external messaging | Local account signup and recovery |
| --- | --- | --- |
| No | Either value | Register without email and recover with a saved key. |
| Yes | `false` (default) | Choose whether to verify email at signup. Saved keys work for everyone. Verified users can also request reset links. |
| Yes | `true` | Verify email at signup and reset by email only. Key recovery and replacement are disabled. |

Before enabling the requirement, ask existing users to enroll. They can still sign in, but users without a verified address cannot reset a forgotten password while the requirement is active. A mail outage does not relax the policy. Registration and password reset still issue a backup key that can be saved for use if the operator later disables the requirement or removes SMTP.

Sign in and use **Account → Recovery email** to enroll or replace an address with a verification code and your current password. A forgotten password can only be reset by email after enrollment. The username identifies which account to reset, even when several accounts share a mailbox.

Back up the database before applying V10. Create three protected files outside the checkout with the same permissions and container read access as the database password. Use a dedicated SMTP username and password. Generate the third file once with `openssl rand -base64 32` and store a protected backup separately from the database. The key encrypts account addresses and derives guest lookup tags. Replacing or losing it makes existing addresses unreadable and prevents guest email lookup.

Add these settings to the operator environment file, substituting the actual SMTP endpoint, verified sender and exact browser origin including any nonstandard HTTPS port. Omit the trailing slash.

```text
RALLYBORO_SMTP_HOST=smtp.example.org
RALLYBORO_SMTP_PORT=587
RALLYBORO_EMAIL_FROM=accounts@example.org
RALLYBORO_EMAIL_ORIGIN=https://signup.example.org:10000
RALLYBORO_SMTP_USERNAME_FILE=/absolute/protected/path/smtp-username
RALLYBORO_SMTP_PASSWORD_FILE=/absolute/protected/path/smtp-password
RALLYBORO_EMAIL_KEY_FILE=/absolute/protected/path/email-key
```

Use both Compose files on each deployment with mail enabled. The overlay supplies authenticated STARTTLS with certificate checks. For Amazon SES, use the SMTP credentials and endpoint for the sending region. Confirm the provider allows delivery to the intended recipients before opening signup.

```bash
docker compose --env-file /absolute/path/application.env -f compose.yml -f compose.email.yml config --quiet
docker compose --env-file /absolute/path/application.env -f compose.yml -f compose.email.yml up -d --build
```

The application sends verification codes, reset links and security notices only. Delivery failures never bypass required verification. Check application mail warnings and the provider's delivery logs if a message fails to arrive. Codes, reset links and guest selection tickets expire after 15 minutes or on application restart. Mail delivery is queued in memory after commit and has no durable retries. Each of the two request categories (verification and password reset) allows two sends per recipient and 30 total per minute per instance. Shared proxy addresses also share request limits. Configure provider quotas before public use.

Run `scripts/test-email-ui.sh` with the browser-test prerequisites below to exercise the flows against a disposable Mailpit inbox and PostgreSQL database. Repeat with `RALLYBORO_REQUIRE_EXTERNAL_MESSAGING=true scripts/test-email-ui.sh` to exercise required email. No external mail credentials are needed.

## Local accounts, invitations, and optional identity providers

Local accounts are enabled by default (`RALLYBORO_LOCAL_ACCOUNTS=true`). No provider credentials, enrollment file, or organization bootstrap is required: use Create account, privately save the one-time recovery key, sign in, and create an organization or accept a shared invitation. The account initially has no organization memberships. Configure `RALLYBORO_LOCAL_ACCOUNTS=false` to disable local login, registration, and recovery if an operator deliberately uses only configured external identities.

Passwords are BCrypt hashes stored separately from stable user IDs; names/usernames do not determine new users' domain IDs. New passwords default to a minimum of 10 Unicode code points. Set `RALLYBORO_PASSWORD_MIN_LENGTH` to an integer from 8 through 72 and restart to change it. The setting applies to registration, password changes and recovery. Existing sign-ins continue to work. BCrypt limits the encoded password to 72 UTF-8 bytes, so some characters take more than one byte. High minimums can rule out passwords made entirely of multibyte characters. Account creation, password changes, and recovery/key replacement share a per-address limit of ten requests per minute (`rallyboro.account-attempts-per-minute`). The reverse proxy may group several users under one address; this is a single-instance limit, not a distributed quota. Browser login retains its separate request limit.

When key recovery is enabled, save the recovery key in private storage. A username and valid recovery key can reset a password; the key is consumed and replaced atomically. Password change requires the current password. Both reset and change invalidate existing local-password sessions and revoke the user's agent tokens. When key recovery is enabled, a signed-in local user can replace a lost key under Account settings by proving their current password. Without a verified address and mail delivery, losing both password and recovery key leaves no self-service recovery option.

Organization managers create single-use seven-day invitations, shared manually through their chosen channel. Invitation links can grant ordinary membership, all-event management, organization management, or management of one selected event. Anyone holding an unused link may accept it after signing in; share it with the intended person. The signed-out screen reveals no invitation details. Links are returned once, only hashes are stored, and managers can revoke unused invitations. Removing the issuing manager also invalidates their outstanding invitations. Do not copy these links into logs/issues/screenshots. Organization permission changes cannot remove the last manager. Member removal preserves registration history and the person's ability to cancel their own existing registrations, while revoking scoped agent tokens.

The organization page lists members, invitations, event grants, and access history in pages of 25. Event and member selection uses the current corresponding page. Member names needed for assignment are available to authorized event managers; private contact data is not collected or exposed. See [decision 004](decisions/004-local-accounts-and-scoped-access.md) for scope and limits.

### Compatibility with the existing pilot

The optional `RALLYBORO_ACCOUNTS_FILE` points to an external enrollment file, protected for container UID 10001. Compose defaults to a checked-in empty placeholder containing no accounts or credentials. If provided, the file imports legacy pilot accounts once, retaining their IDs, memberships, participant records, and staffing history. Imported identities are recorded so restart does not overwrite changed passwords/permissions or re-enroll removed members. Pilot local credentials still use `username.name`, `username.role` (`ORGANIZER` or `VOLUNTEER`), and `username.password-hash`; legacy organizers migrate to organization-management permission. Imports are compatibility setup, not the normal user/organization creation flow. Old `RALLYBORO_PILOT_LOGIN` is superseded by `RALLYBORO_LOCAL_ACCOUNTS`.

The current pilot's random credentials remain in `/home/jeremy/.config/rallyboro/pilot-login-credentials`, mode 0600. Retrieve them privately on this computer. Imported accounts have no initial recovery key; a signed-in user can establish one under Account settings. Never commit credentials or place real accounts in the empty placeholder. Keep the existing pilot events private/hidden and reuse them for intentional evaluation.

### Optional OIDC

Google OIDC remains wired for externally enrolled identities, but no provider is required for local accounts. Supply standard Spring client ID/secret/redirect configuration externally; in this deployment the Google callback is `https://whites.buru-pride.ts.net:8443/login/oauth2/code/google`. Enroll the exact `issuer|subject` using `username.oidc-identity` in an external pilot import file. Mappings live separately from `app_user`. An OIDC identity alone grants no membership, and names/email matches never link accounts automatically. Self-service linking of local accounts to additional providers is future work, not implemented by this compatibility import. Actual provider setup/verification remains [issue #19](https://github.com/RallyBoro/RallyBoro/issues/19).

## Frontend and browser verification

`./mvnw clean verify` includes generated GraphQL operation validation, strict TypeScript checking, production asset build, and PostgreSQL-backed integration tests. It requires internet access on first dependency download. For frontend-only work under Node 24, run `npm ci` and `npm run dev` in `frontend/`; Vite proxies API/auth routes to a local Spring server on 8080. Use the same-origin packaged application for OIDC callback verification.

To test the complete UI in isolation:

```bash
./mvnw -B -ntp test-compile
export PATH="$PWD/target/frontend-tools/node:$PATH"
(cd frontend && npx playwright install chromium)
scripts/test-ui.sh
```

The test host is compiled only under test sources, binds host loopback 18080, and starts a disposable PostgreSQL container. Random synthetic test credentials live in `target/`, which is ignored; the script terminates the host afterward. The browser suite also verifies anonymous discovery, distance filtering, public details, and withdrawal after changing visibility. It verifies desktop and narrow/mobile layouts with separate organizer, volunteer, and uninvolved helper sessions, plus self-service account creation, organization creation, invitation acceptance/revocation, scoped permission changes, last-manager protection, password change, and offline recovery. The suite accepts only `http://127.0.0.1:18080`, and the script refuses an already-serving host on that port. Run it through `scripts/test-ui.sh`; do not aim mutating browser tests at a shared deployment. Test event titles are readable and disposable. Trace/video capture is disabled to avoid recording login or token payloads. Failed-test artifacts can still contain synthetic inputs: keep all test output ignored/private. CI installs Chromium and repeats this workflow before building the application image.

Automated suites use the isolated application/disposable-database approach. As clarified November 28, 2026, intentional functional/visual evaluation may use dedicated pilot accounts and a pilot organization in the shared deployment. Maintain a small reusable set of clearly named private/hidden pilot events; do not create a new permanent event for every run. Clean up temporary synthetic records after evaluation and preserve genuine participant history. Checks outside that pilot scope remain read-only. A pilot organization does not make PUBLIC event links private. Intentional pilot data is separate from automated test output and must not be created as a side effect of shared-deployment startup.

Backup/restore covers users, memberships, staffing, retry receipts, token hashes, and migration history. Do not copy sessions or deployment credentials into a backup archive. Restore with external authentication configuration appropriate to the destination; validate membership and permissions before sharing access.

## Public event discovery

When enabled, the signed-out home page and `/discover` browse public events on this deployment without granting signup or organization permissions. Organizers must set PUBLIC visibility and explicitly enable listing before an event appears in search. PUBLIC unlisted links work through `/public/events/:id`; private/hidden event details are unavailable there. Existing events migrate to unlisted in V5; keep the pilot's private/hidden visibility unchanged.

Nearby searches require venue coordinates entered under the event editor's optional venue section. Date browsing also includes listed events without coordinates. Visitors can explicitly request device location or enter coordinates; the UI accepts miles and the API uses kilometers. There is no geocoder or provider configuration. Location access requires a browser-supported secure context. Do not enable HTTP-body, GraphQL-variable, or Hibernate parameter logging that would retain visitors' search coordinates. See [decision 006](decisions/006-public-event-discovery.md).

Discovery is **off by default**. Set `RALLYBORO_PUBLIC_DISCOVERY=true` in the external application environment file and recreate/restart the app to enable it; Compose forwards the value. Keep it false for an internal private-event deployment. Disabled search returns `FEATURE_DISABLED` before querying; navigation and discovery editor fields are hidden, and `/discover` explains the disabled state. `appInfo.publicDiscoveryEnabled` exposes the effective non-secret setting. Disabling discovery preserves event listing/venue settings and does not disable deliberately PUBLIC direct links. Use PRIVATE/HIDDEN visibility to restrict an event itself.

Browser verification explicitly enables discovery in the disposable test host. To check the disabled configuration in isolation, run `RALLYBORO_TEST_PUBLIC_DISCOVERY=false scripts/test-ui.sh discovery.spec.ts`; the script accepts Playwright file/options arguments. This override affects only the test host.

## Invite a volunteer to one private event

Create a PRIVATE event, add jobs/shifts, and open signup when ready. Under **Invite volunteers**, create one event invitation per person and share the displayed link privately. The recipient signs in or creates an account, reviews the event, and explicitly accepts. They need no organization membership and receive no management permissions. This works with discovery disabled and requires no email/OAuth provider. Invitations to hidden drafts are blocked; closed visible events can accept attendees while signup remains closed.

Recipients can return through **Invited events** before booking and **My registrations** after booking. Event managers can inspect invitations and accepted attendee access, revoke unused links, and remove accepted event access. Removing event access blocks new signups but preserves existing bookings and self-cancellation; remove assignments separately if necessary. Independently held organization membership or attendee access remains an independent path. Accepting an event invitation as a current organization member adds no redundant attendee grant.

Individual links are single-use, expire after seven days, and remain valid only while the issuer retains management authority before acceptance. The server invalidates unused invitations permanently when that authority is removed. Accepted access survives the issuer's later permission changes. Save/share tokens privately; they are returned once and never listed. A consumed link cannot restore removed participation access. Account-free participation requires explicit guest access.

V6 adds event-invitation and event-attendee tables without changing existing users, memberships, events, or registrations. Take an external protected backup before upgrading. CI runs both the full browser suite and private-hosting/disabled-discovery flows against disposable hosts/databases; the test runner waits for each host to stop before returning so consecutive runs cannot share a stale host.

## Account-free guest participation

In **Invite volunteers**, select **Allow signup without an account** before creating a link. It defaults off so existing account invitations keep their behavior. Guest-enabled links deliberately permit their holder to preview the event without signing in; visibility/listing settings are unchanged. With email disabled, the recipient may use an account instead, or enter a guest display name, save and acknowledge a private return link, and accept without login credentials or contact information.

The guest's private `/guest#key=...` link is distinct from the individual or group invitation and is restricted to that guest/event. Guests use it to select shifts, return, and cancel; managers cannot retrieve it. The UI removes the URL fragment and can retain the key in tab session storage for reloads. Use **Forget guest access** on shared devices and save the link privately for another tab/device. Losing the key has no name-based reset: managers can cancel the old booking and issue a fresh invitation. Do not copy real links into issues/logs/screenshots.

With email enabled, new guests verify their address before joining. A guest session lasts 24 hours. To return, open `/guest`, verify the same mailbox and choose the existing guest and event. This replaces the previous session for that guest. Anyone with access to a shared mailbox can recover the guests associated with it. Older private return links remain usable and cannot be recovered by email. Keep mail enabled for email-based guests to regain access once their sessions expire.

Guest starts have a default 30-per-address-per-minute limit through Spring property `rallyboro.guest-starts-per-minute`; account and request limits still apply. A shared proxy address shares that limit.

V7 adds the default-false guest invitation flag and hash-only guest access table. It preserves existing users, event access, and registrations. Take a protected external backup before upgrading. Automated tests use disposable applications/databases; no guest fixtures are created on the shared pilot. CI also runs `RALLYBORO_TEST_PUBLIC_DISCOVERY=false scripts/test-ui.sh event-invitations.spec.ts guests.spec.ts discovery.spec.ts` to verify private hosting with discovery off.

## Share an event with a group

Open the event using the address volunteers can reach. Under **Invite volunteers** choose **Group**. Select an expiry, optionally enable guests, then create the link. Copy the URL or download the PNG immediately. The server cannot retrieve either later. The group link may be forwarded and a guest can join more than once. Use individual invitations for a restricted roster.

To stop new joins, revoke the link or replace it and distribute the new QR code. Existing attendees keep their access and bookings. The link works with public discovery off. See [decision 009](decisions/009-event-group-links.md) for access and retry behavior.

Back up the database externally before V8. Migration preserves individual invitations and adds group link claims. Avoid logging invitation URLs, including at the reverse proxy. Treat a saved QR image as equivalent to the link itself.

## Upgrading staffing history to V9

Back up the database and stop older application instances before deploying. V9 adds job and shift revisions, indexes for schedule and token reads, and required schedule fields on registrations. Older application versions cannot write the new registration format. Restore the pre-upgrade backup with the previous application if rolling back. Reload open editor tabs after deployment.

Existing bookings are populated from the schedule at migration time and labeled reconstructed. Earlier cancellations may have occurred before the job or shift was last edited. New bookings preserve the job name, start and end instants and timezone at signup. Changing a shift no longer rewrites the displayed booking history.

## API keys

V11 preserves existing organization keys. Signed-in users can create up to ten active keys across all scopes under **Account → API keys & integrations**. Keys default to seven days. Set `RALLYBORO_API_KEY_MAX_DAYS` between 7 and 365 (default 90) to limit which of 7, 30, 90 and 365 days can be selected for new keys. Lowering the maximum does not revoke existing keys.

## Personal calendar subscriptions

Serve the calendar path over HTTPS. Exclude `/calendar/*` paths from proxy, access and analytics logs because they contain private bearer credentials. Never cache those responses. The application stores only a token hash and returns HTTP 404 for unknown or revoked links. External calendar providers need network access to the deployment to subscribe. A one-time .ics download also works on a private network.
