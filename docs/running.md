---
title: Running and recovering the foundation
---

# Running and recovering the foundation

## Requirements

Java 25, Docker Engine, and Compose. Maven installs Node 24.22.3 locally for the React build; no global Node installation is required for the Maven build. A Node 24 shell is needed for direct frontend or browser-test commands. `./mvnw -B -ntp clean verify` builds the executable JAR and runs integration tests in disposable PostgreSQL containers. Docker access is required; tests fail instead of silently skipping database coverage. No live database credentials are needed for tests. The browser-test host is test-only and also uses a disposable database.

PostgreSQL is operator-provided infrastructure. This repository does not provision it or store its credentials. Supply a dedicated database and non-superuser role with schema creation privileges for Flyway. Ensure the database is reachable on an existing Docker network.

## Database migration requirements

V12 introduces event series and assumes an empty event table. Use a fresh database for a new deployment. If a pilot database contains events, keep it as a rollback copy and start with an empty schedule in a separate database. V14 removes the pilot import marker, the redundant membership role and the booking reconstruction flag. The app reads local credentials and scoped permissions from PostgreSQL.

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

## HTTPS and optional sign-in links

For remote access, put an HTTPS reverse proxy in front of the loopback listener. Set `SERVER_SERVLET_SESSION_COOKIE_SECURE=true` in the application environment. Forward both session and persistent sign-in cookies. Avoid caching personalized responses or logging private links and OAuth query strings.

To show About or Privacy below the sign-in form, set `VITE_ABOUT_URL` or `VITE_PRIVACY_URL` at frontend build time. Each link is independently optional and hidden by default. Use public HTTPS URLs or paths served by your reverse proxy. These values are visible in the browser. For example, build the image with:

```bash
docker build --build-arg VITE_ABOUT_URL=/about/ --build-arg VITE_PRIVACY_URL=/privacy/ -t rallyboro .
```

## Persistence verification

The first migration creates `foundation_probe` and Flyway's history table. For a disposable development database only, enable the `development` profile and `rallyboro.fixture.enabled=true` at startup. The runner inserts one fixed synthetic record without an HTTP write route. Repeated startup preserves the record; production disables this runner even if the flag is set. Never use fixture mode with real volunteer data.

## Data retention

Cleanup runs daily at 03:15 UTC, including on deployments without email or Web Push. The rules are fixed. A day means 24 elapsed hours. Access checks hide expired answers, assignment contacts and inbox notices and reject expired guest credentials before the next cleanup. The job processes up to 100 rows per batch and reports aggregate counts through `rallyboro.retention.processed` by category.

| Data | Retention rule |
| --- | --- |
| Signup answers | Clear on cancellation or withdrawal. Promotion moves answers to the registration. Remove declined answers 30 days after the decision and confirmed or unresolved answers 90 days after event end. Keep the decision and participation record. |
| Assignment contacts | Close access and clear event selections seven days after event end. Organization consent continues to apply on the member list. |
| Guest profiles | After 365 days from the latest associated event end, replace the name with “Former guest”, clear contact and recovery data, revoke access and remove push devices. Check the source event, attendee grants, shifts, requests and supplies across dates. Keep stable IDs for history and a disabled key digest to prevent reuse. |
| Private notices and delivery | Remove schedule and cancellation notices after 90 days. Remove completed promotion deliveries on the next run and terminal failures after 30 days. Drop expired push deliveries and obsolete guest devices. |
| Access credentials | Remove expired browser sign-ins, expired guest claims and expired or revoked invitation hashes. Delete API tokens 90 days after expiry or revocation. |
| Access history | Remove routine access audit entries after 365 days. Keep organization creation and publication history. |
| Staffing retries | Remove receipts 90 days after the associated event ends. Keep financial receipts and older receipts that cannot be associated reliably with an event. |

The guest rule covers private links, verified email and organizer-managed guests. Account imports follow the registered account lifecycle. Cleanup does not delete inactive accounts, conversion records, financial records or system administration audits. Backup retention is managed separately. After restoring an older backup, allow cleanup to run again.

[Self-service account deletion](api.md#account-deletion) runs immediately and independently of daily cleanup. The inactive account UUID remains for historical participation and audit references. Display names become “Former volunteer” and imported guest names become “Former guest”. These records remain linkable by ID. Re-registering creates a separate account. Deletion does not rewrite existing backups, external exports or organizer-authored event content.

Before deleting a [system administrator](#system-administration), remove the account UUID from `RALLYBORO_SYSTEM_ADMINISTRATORS` and restart all instances. Resolve sole ownership through the organization’s Members page.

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

GitHub Actions runs `.github/workflows/application-ci.yml` for pull requests and pushes to `main`. Feature branches get their first run when a PR opens. The runner caches the Maven distribution by wrapper properties separately from the dependency cache. On a cache miss, `sh .mvn/bootstrap.sh` gives the checksum-verified wrapper up to three startup attempts. The three checks run independently on separate runners. A failure leaves the other checks running.

- **Java** runs the full Maven build, Java quality checks, unit tests and integration tests. The HTTP tests require the compiled frontend, including its stylesheet.
- **UI** builds the frontend with formatting, lint and type checks. It runs both layout sweeps, the default Chromium workflows and a separate private-hosting run.
- **Email** runs the Chromium email workflows against a disposable Mailpit inbox. No live provider credentials are needed.

The browser jobs prepare their own test classes and dependency classpath once. CI sets `RALLYBORO_TEST_PREBUILT=true` for these jobs. Leave it unset for local development so source changes trigger a rebuild.

After all three checks pass, the runtime image job downloads the Java job's JAR (retained for one day) and passes it as Docker's named `build` context. This skips both source build stages and puts the tested JAR in the Java 25 runtime image. Standalone `docker build` and Compose builds still compile from source using the Node stage and Maven 3.10.2 bundled with Temurin 25. BuildKit caches dependencies between builds on the same builder. Local and CI verification use the project's Maven 3.10.1 wrapper.

With Java 25, Docker and Playwright Chromium available, run the checks locally in order. The last command also verifies the standalone source build.

```sh
./mvnw -B -ntp clean verify
scripts/test-ui.sh
RALLYBORO_TEST_PUBLIC_DISCOVERY=false scripts/test-ui.sh event-invitations.spec.ts guests.spec.ts discovery.spec.ts
scripts/test-email-ui.sh
docker build -t rallyboro:ci .
```

Java integration tests extend `PostgresIntegrationTest`. Each Maven test JVM starts one disposable PostgreSQL server. Each test class gets its own database, Flyway migrations and Spring context. Testcontainers removes the server when the JVM exits. The browser test host runs separately with its own disposable server.

Surefire prints test results and writes full failure traces to `target/surefire-reports/*.txt`. Test output, including warnings and errors, goes to `*-output.txt` in the same directory.

Local and CI Playwright runs print one line per attempt and a final summary by test. Unexpected results include a compact JSON record on standard error and in `target/browser-failures.jsonl`. It contains the device, discovery mode, file, line, outcome, timing and recent step locations. Compare the line numbers with the commit under test. The CI failure artifact is retained for three days.

The only browser diagnostic eligible for upload is `target/browser-failures.jsonl`. A failure before Playwright starts may have no report. Keep local error contexts, screenshots, credentials, raw messages and server logs private. To reproduce the mobile staffing flow repeatedly on a disposable host, use `scripts/test-ui.sh staffing.spec.ts --project=mobile --repeat-each=5`.

## Optional verified email

The base Compose service runs without mail. See [the email decision](decisions/010-verified-email.md) for identity and privacy rules. Add [the email overlay](../compose.email.yml) to offer email recovery for local accounts. Guests still save a private return link in the app by default. Account recovery settings do not change guest signup.

To require email verification for guests, set `RALLYBORO_GUEST_EMAIL_ENABLED=true` with SMTP configured and recreate the app container. Without SMTP, guests use private return links even when this flag is set. **Upgrading an existing guest email deployment** requires setting this flag to keep email recovery available when 24-hour guest sessions expire.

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

The application sends verification codes, reset links and account security notices. Guest verification codes and private guest links are sent only when guest email is enabled. Delivery failures never bypass required verification. Check application mail warnings and the provider's delivery logs if a message fails to arrive. Codes, reset links and guest selection tickets expire after 15 minutes or on application restart. Mail delivery is queued in memory after commit and has no durable retries. Each of the two request categories (verification and password reset) allows two sends per recipient and 30 total per minute per instance. Shared proxy addresses also share request limits. Configure provider quotas before public use.

Run `scripts/test-email-ui.sh` with the browser-test prerequisites below to exercise account recovery and private guest links against a disposable Mailpit inbox and PostgreSQL database. Repeat with `RALLYBORO_GUEST_EMAIL_ENABLED=true scripts/test-email-ui.sh` to check verified guest access. Repeat with `RALLYBORO_REQUIRE_EXTERNAL_MESSAGING=true scripts/test-email-ui.sh` to exercise required email. No external mail credentials are needed.

## Member event invitation emails

After configuring [verified email](#optional-verified-email), set `RALLYBORO_MEMBER_INVITATIONS_ENABLED=true` and recreate the app container. The default is off. Without SMTP the feature stays unavailable. Set `RALLYBORO_MEMBER_INVITATIONS_PER_DAY` to a positive integer to change the default of five emails per member per organization in any rolling 24 hours. Queued messages reserve a slot. There is no organization-wide cap. Recovery, cancellation and other transactional messages are independent.

Members choose organizations under **Account → Event invitation emails**. They need a verified recovery address. Changing it resets these choices. Contact sharing stays independent. An unsubscribe link works without signing in and asks for confirmation before ending that subscription. Never share these links.

On an upcoming published event, choose **Email members**. Review all eligible members or search and select individuals. For a series choose one date, this and following dates, or all upcoming dates. A single message links to the applicable signup pages. Dates already invited or committed to are excluded. The queue checks eligibility again before each delivery attempt. The confirmation count records queued recipients. SMTP acceptance and inbox delivery happen later.

## Cancellation email

Set `RALLYBORO_CANCELLATION_EMAIL_ENABLED=true` with working SMTP and verified email configured to offer **Cancellation and schedule change notifications**. This single deployment flag and account preference cover both. Existing opt-ins also receive schedule updates. The default is off. Account holders opt in under Account. Guests also need guest email verification enabled and must reenter their verified address through their private link. Keep the encryption key backed up. The address is encrypted and checked against current verification at delivery. Participants can opt out independently of waitlist promotion.

The preview shows email eligibility, not guaranteed delivery. The worker makes up to five attempts. Delivery errors do not undo a cancellation or schedule change. Each change queues at most one message per eligible person, even across multiple shifts and supply commitments. Affected participants can always read their private notices in the application. No reminder or broadcast mail is enabled.

## Optional contact sharing

V16 adds encrypted account contact fields and per-membership sharing. Back up the database before upgrading. With the email overlay, the existing encryption key also derives separate keys for contact phone numbers and email addresses. To enable contacts independently, configure `rallyboro.contact.key` (environment variable `RALLYBORO_CONTACT_KEY` or a Spring config-tree secret) with a base64-encoded 32-byte random key. Back it up securely outside the database. Keep the same key across restarts and changes to mail configuration. If no key is available, the app disables contact collection.

V20 adds event permissions without copying contact details or granting any new access. In **Account → Contact information**, select phone and email separately by organization or by event, then save. The recovery email remains private.

- Select an organization to share with its managers on the member list and its event managers on confirmed assignments. Removing membership clears the organization selection.
- Select an event after signing up to share only on that event’s confirmed assignments. No organization membership is needed. Canceling the last confirmed shift clears the event selection.

Either selection allows access on an assignment. To revoke access there, clear the field for both the event and its organization and save.

## Local accounts, invitations, and optional identity providers

Local accounts are enabled by default (`RALLYBORO_LOCAL_ACCOUNTS=true`). Use Create account, save the one-time recovery key privately if offered, sign in, and create an organization or accept a shared invitation. The account initially has no organization memberships. Configure `RALLYBORO_LOCAL_ACCOUNTS=false` to disable local login, registration, and recovery if an operator deliberately uses only configured external identities.

Passwords are BCrypt hashes stored separately from stable user IDs; names/usernames do not determine new users' domain IDs. New passwords default to a minimum of 10 Unicode code points. Set `RALLYBORO_PASSWORD_MIN_LENGTH` to an integer from 8 through 72 and restart to change it. The setting applies to registration, password changes and recovery. Existing sign-ins continue to work. BCrypt limits the encoded password to 72 UTF-8 bytes, so some characters take more than one byte. High minimums can rule out passwords made entirely of multibyte characters. See [application request limits](#application-request-limits) for sign-in, registration and recovery.

### Application request limits

Each application instance counts attempts in fixed one-minute windows. Counters reset at the next minute boundary or restart. Browser sessions and API keys for the same signed-in user share the account allowance across networks and organizations. Anonymous visitors behind the same proxy or on the same venue network can still share an address.

| Operation | Default per minute | Counted by |
| --- | ---: | --- |
| GraphQL (`rallyboro.graphql-requests-per-minute`) | 600 | Account when authenticated, otherwise remote address, including invalid bearer credentials |
| Password sign-in (`rallyboro.login-requests-per-minute`) | 60 | Address |
| Calendar requests | 120 | Address |
| Registration, verification code requests and recovery (`rallyboro.account-attempts-per-minute`) | 10 each | Address, except signed-in verification uses the account |
| Password, recovery key and email changes | 10 combined | Account, using the same account attempts setting |
| Guest starts and claims, code requests, and recovery (`rallyboro.guest-starts-per-minute`) | 30 per group | Address |
| New event occurrences, including drafts, added dates and templates (`rallyboro.event-creations-per-minute`) | 60 | Organizer account |

A batch reserves all selected occurrences together before creation. If it cannot fit, retry the whole batch in the next minute. A single template with more selected dates than the configured limit may use an entire unused window. Edits consume no creation allowance. A later transaction failure does not undo an attempt.

Separate safeguards still apply. Organization creation requires fewer than 20 managed organizations, and each organization can have up to 100 outstanding single-use membership invitations. Member event emails have a rolling recipient limit per organization and require consent at delivery. Verification and reset emails retain their separate recipient and instance limits.

### Sign-in, recovery and invitations

Password and social sign-ins persist across idle tabs, browser restarts and server deployments. Sign out on shared devices. Sign-out revokes the current browser’s credential. The app stores a hash in PostgreSQL and renews the 400-day cookie on the first authenticated request after a day. Clearing cookies or losing them to browser expiry requires a new sign-in. The 30-minute servlet session holds temporary security and sign-in flow state. Its expiry does not sign you out. Set `SERVER_SERVLET_SESSION_COOKIE_SECURE=true` behind an HTTPS proxy for both cookies.

When key recovery is enabled, save the recovery key in private storage. A username and valid recovery key can reset a password; the key is consumed and replaced atomically. Password change requires the current password. Both reset and change invalidate all browser sign-ins for that account and revoke the user's agent tokens. When key recovery is enabled, a signed-in local user can replace a lost key under Account settings by proving their current password. Without a verified address and mail delivery, losing both password and recovery key leaves no self-service recovery option.

Organization managers can create [group links](#organization-group-links) or single-use seven-day invitations, shared manually through their chosen channel. Individual invitation links can grant ordinary membership, all-event management, organization management, or management of one selected event. Anyone holding an unused link may accept it after signing in; share it with the intended person. The signed-out screen reveals no invitation details. Links are returned once, only hashes are stored, and managers can revoke unused invitations. Removing the issuing manager also invalidates their outstanding invitations. Do not copy these links into logs/issues/screenshots. Organization permission changes cannot remove the last manager. Member removal preserves registration history and the person's ability to cancel their own existing registrations, while revoking scoped agent tokens.

The organization page lists members, invitations, event grants, and access history in pages of 25. Event and member selection uses the current corresponding page. Choose an organization under **Switch organization**, then activate **Switch**. Changing the selection alone leaves the current workspace active. Browser Back and Forward revisit previous workspaces in the same session. The event access tab lists managers for all events and extra grants per date. The creator retains automatic access while managing the organization. See [decision 004](decisions/004-local-accounts-and-scoped-access.md) for scope and limits.

### Optional Google, Microsoft and Facebook sign-in

Local login remains enabled by default. Add any combination of the `google`, `microsoft` and `facebook` Spring profiles alongside the existing deployment profile. Set `RALLYBORO_PUBLIC_URL` to the browser-facing HTTPS origin without a trailing slash. Each provider needs its own web application registration and exact redirect URI.

| Profile | Registration | Redirect path | Settings |
| --- | --- | --- | --- |
| `google` | Google OAuth web client | `/login/oauth2/code/google` | `RALLYBORO_GOOGLE_CLIENT_ID`, `RALLYBORO_GOOGLE_CLIENT_SECRET` |
| `microsoft` | Microsoft web application supporting any organizational directory and personal accounts | `/login/oauth2/code/microsoft` | `RALLYBORO_MICROSOFT_CLIENT_ID`, `RALLYBORO_MICROSOFT_CLIENT_SECRET` |
| `facebook` | Facebook Login for web | `/login/oauth2/code/facebook` | `RALLYBORO_FACEBOOK_CLIENT_ID`, `RALLYBORO_FACEBOOK_CLIENT_SECRET` |

For example, register `https://signup.example.org/login/oauth2/code/google` for a site at `https://signup.example.org`. Use separate registrations for development. Keep secrets outside the checkout. The optional [Compose overlay](../compose.social.yml) enables all three profiles and reads secrets from absolute paths supplied through the corresponding `_CLIENT_SECRET_FILE` settings. Include `-f compose.social.yml` after `-f compose.yml` in the normal Compose command. Keep the existing production profile and database settings. Configure the proxy to forward the callback paths and exclude callback query strings from access logs.

Google and Microsoft request only `openid`. Microsoft uses the common authorization endpoint and validates the tenant-specific issuer and signing keys. Facebook requests `public_profile` and reads only the app-scoped ID using Graph API v27.0. Review the version before Meta retires it. Preserve the original app registrations when rotating secrets. Changing app IDs can change the identity assigned to a user.

On first sign-in, choose a display name and explicitly create an account. To keep existing bookings, sign in with the original method and use **Account → Sign-in methods** to connect another identity. The same account can have several identities from one provider. Sign in within the last ten minutes to connect or disconnect a method. To remove the current method, first sign in using another one. Disconnecting revokes sessions using that link. Names and emails never merge accounts or grant access to organizations or events. Provider-only accounts use provider recovery, so connect a backup identity before losing access. The local password recovery email policy applies to local credentials only.

Before enabling a provider publicly, verify registration, canceled consent, returning sign-in, invitation return, connection to an existing account and disconnection with test identities. Verify personal and work/school Microsoft accounts separately. Keep local login available until existing users have a working alternative.

## Organization group links

Under **Organization → Members & invitations → Invite a group**, select 24 hours, seven days (default), 30 days or never. Choose **Create group link** and save the URL or download the QR code before leaving the page. A manager can replace a lost link. The original token cannot be retrieved.

Share it through your existing mailing list or at a meeting. Anyone who receives a forwarded copy can sign in or register and accept volunteer membership. For elevated permissions use an individual invitation. For access to one event use that event’s **Invite volunteers** controls.

Only one group link is current per organization. Replacing or revoking it disables the old URL and QR code while keeping existing members. Removing a member prevents that account from using the current link to rejoin. Keep invitation paths out of proxy and analytics logs and treat QR images as private links.

## Java formatting and style

Run `./mvnw spotless:apply` to format Java sources and tests using Google Java Format with a 120-column limit. Review the diff before committing. Use two spaces per block and at least four additional spaces for continuation lines.

Run `./mvnw validate` for a quick check without Docker or Node. Maven runs Spotless and Checkstyle before compilation in local builds and CI. Neither check rewrites files. Fix remaining [Checkstyle violations](../config/checkstyle.xml) by hand, including wildcard imports, missing braces and long unbroken strings that the formatter cannot wrap.

## Frontend and browser verification

`./mvnw clean verify` validates GraphQL operations, checks TypeScript, builds the frontend and runs the PostgreSQL integration tests. The first dependency download requires internet access.

For backend-only changes, `./mvnw -Dfrontend.skip=true test` reuses `frontend/dist/`. Build the UI first and rerun the full build after changing frontend or schema inputs. Without those assets the packaged JAR lacks the UI. The browser script checks the local tools and build input timestamps before skipping the frontend build.

### Frontend code quality

In `frontend/` with Node 24, run `npm ci` and then `npm run check`. This generates the GraphQL types, checks formatting, runs type-aware Oxlint and checks TypeScript without emitting files. The application, Playwright tests, layout tests and tool configuration share strict type checking. The normal Maven and Docker frontend builds run the same checks.

- `npm run format` applies Prettier with two spaces and a 120-column print width. `npm run format:check` checks without writing.
- `npm run lint` runs Oxlint with the native TypeScript analyzer. Run `npm run generate` first on a fresh checkout or after editing GraphQL operations. `npm run lint:fix` applies automatic fixes and runs Prettier when lint succeeds.
- Keep `src/generated.ts`, build and test output, and the npm lockfile out of formatting. Regenerate types through the build and update the lockfile with npm.

The [lint configuration](../frontend/.oxlintrc.json) checks hook dependencies, promise handling, unsafe types and accessibility. JSX event handlers can return promises and must handle failures themselves. The shared `useLoad` effect takes an explicit request key from its caller, so include every changing request input in that key.

### Browser workflows

The staffing workflows run [axe-core checks](../frontend/e2e/accessibility.ts) on the supply commitment form and pending reconfirmations. They wait for fonts and CSS transitions, then report only WCAG rule IDs and counts. Keyboard checks exercise focus, cancellation and dialog dismissal separately. These checks complement manual screen reader, zoom and device testing.

When checking navigation, start on a paginated list, open an event and use its return link. Browser Back should then go to the preceding list page. Also verify a direct event URL without prior in-app history. Public discovery stores dates and pagination in the URL. Nearby coordinates stay on the current search page and must be entered again after leaving it.

For frontend-only work under Node 24, run `npm ci` and `npm run dev` in `frontend/`. Vite proxies API and authentication routes to a local Spring server on 8080. Use the same-origin packaged application for OIDC callback verification.

To test the complete UI in isolation:

```bash
./mvnw -B -ntp test-compile
export PATH="$PWD/target/frontend-tools/node:$PATH"
(cd frontend && npx playwright install chromium)
scripts/test-ui.sh
```

Chromium is the default and CI selects it explicitly. To try the same tests locally with the experimental Blood Browser, run `RALLYBORO_TEST_BROWSER=blood scripts/test-ui.sh`. A focused run such as `RALLYBORO_TEST_BROWSER=blood scripts/test-ui.sh theme.spec.ts --project=desktop` uses the same selector. The script installs the pinned native browser under `target/` on first use with Maven's Node toolchain. A clean build removes it. Unsupported platforms and invalid selections fail without switching engines. Unset the variable or set it to `chromium` to return to the default. Reproduce discrepancies in Chromium before changing any tests.

The test host is compiled only under test sources, binds host loopback 18080, and starts a disposable PostgreSQL container. Random synthetic test credentials live in `target/`, which is ignored; the script terminates the host afterward. The browser suite also verifies anonymous discovery, distance filtering, public details, and withdrawal after changing visibility. It verifies desktop and narrow/mobile layouts with separate organizer, volunteer, and uninvolved helper sessions, plus self-service account creation, organization creation, invitation acceptance/revocation, scoped permission changes, last-manager protection, password change, and offline recovery. The suite accepts only `http://127.0.0.1:18080`, and the script refuses an already-serving host on that port. Run it through `scripts/test-ui.sh`; do not aim mutating browser tests at a shared deployment. Test event titles are readable and disposable. Trace/video capture is disabled to avoid recording login or token payloads. Failed-test artifacts can still contain synthetic inputs: keep all test output ignored/private. CI installs Chromium and repeats this workflow before building the application image.

The runner reuses one compilation across the layout sweeps and workflow tests. Each configuration starts its own application and disposable database. Playwright runs up to three viewport projects concurrently. Each project has its own organization, accounts and billing state. Tests within a project run sequentially, as do the layout audits. Use `scripts/test-ui.sh --workers=1` for serial workflows. The disposable host uses the existing test password encoder and checks the staffing email queue every 500 ms. The application default stays at 15 seconds.

Automated suites use isolated applications, disposable databases and synthetic accounts. All Playwright sessions share one loopback address. The disposable browser host sets `rallyboro.graphql-requests-per-minute` to 2,400 so the suite can run at CI speed. The application default is 600 per account or anonymous address per minute. The disposable host also raises password sign-ins from 60 to 240 per minute because all three viewport projects use the same address. Calendar limits stay unchanged.

Backup/restore covers users, memberships, staffing, retry receipts, token hashes, and migration history. Do not copy sessions or deployment credentials into a backup archive. Restore with external authentication configuration appropriate to the destination; validate membership and permissions before sharing access.

## Responsive layout review

Run the two sweeps sequentially after installing Chromium as described above. The second run enables email forms on the disposable host with discovery disabled. The review does not require provider credentials or delivery of real email.

```bash
scripts/test-ui.sh --config=layout.config.ts
RALLYBORO_GUEST_EMAIL_ENABLED=true RALLYBORO_TEST_SMTP=17999 RALLYBORO_TEST_PUBLIC_DISCOVERY=false scripts/test-ui.sh --config=layout.config.ts
```

The normal suite tests the detector with controlled examples. The separate review measures the selected browser in both light and dark mode at 320, 375, 390, 768, 1024, 1280 and 1440 CSS pixels. It uses the packaged app and synthetic accounts. Provider options, pending social enrollment and email delivery acknowledgements are simulated. The commands above record findings for review. With default host settings and no arguments, `scripts/test-ui.sh` runs both sweeps before the normal browser suite on separate disposable hosts. This includes CI. The script sets `RALLYBORO_LAYOUT_STRICT=true` for each sweep to fail on findings while still collecting the other states. Passing Playwright arguments selects only the requested run.

Inspect `target/layout-{default,email}-*.jsonl`. Each line records one state, color scheme and width, panel positions, and findings with DOM selectors and CSS pixel measurements. The files omit page text, credentials, URLs and screenshots. For example, print the right edges of the Calendar, GraphQL and New API key panels at desktop width with `jq`:

```bash
jq 'select(.state == "integrations expanded" and .width == 1280) | .panels' target/layout-default-PublicAndAccountPages.jsonl
```

Compare stacked panels by their left and right coordinates in DOM order. A panel resize lists its left and right edges before and after expansion. A row offset measures the difference between control centers. Negative offsets mean the first control is higher. Check flagged spacing, split words and wrapped actions in context. Intentional wrapping or a narrow reading column can be appropriate. Use the browser to review visual hierarchy and spacing alongside the measurements.

## Public event discovery

When enabled, the signed-out home page and `/discover` browse public events on this deployment without granting signup or organization permissions. Organizers must set PUBLIC visibility and explicitly enable listing before an event appears in search. PUBLIC unlisted links work through `/public/events/:id`; private/hidden event details are unavailable there. Existing events migrate to unlisted in V5; keep the pilot's private/hidden visibility unchanged.

Nearby searches require venue coordinates entered under the event editor's optional venue section. Date browsing also includes listed events without coordinates. Visitors can explicitly request device location or enter coordinates; the UI accepts miles and the API uses kilometers. There is no geocoder or provider configuration. Location access requires a browser-supported secure context. Do not enable HTTP-body, GraphQL-variable, or Hibernate parameter logging that would retain visitors' search coordinates. See [decision 006](decisions/006-public-event-discovery.md).

Discovery is **off by default**. Set `RALLYBORO_PUBLIC_DISCOVERY=true` in the external application environment file and recreate/restart the app to enable it; Compose forwards the value. Keep it false for an internal private-event deployment. Disabled search returns `FEATURE_DISABLED` before querying; navigation and discovery editor fields are hidden, and `/discover` explains the disabled state. `appInfo.publicDiscoveryEnabled` exposes the effective non-secret setting. Disabling discovery preserves event listing/venue settings and does not disable deliberately PUBLIC direct links. Use PRIVATE/HIDDEN visibility to restrict an event itself.

Browser verification explicitly enables discovery in the disposable test host. To check the disabled configuration in isolation, run `RALLYBORO_TEST_PUBLIC_DISCOVERY=false scripts/test-ui.sh discovery.spec.ts`; the script accepts Playwright file/options arguments. This override affects only the test host.

## Invite a volunteer to one private event

Create a PRIVATE event, add jobs/shifts, and open signup when ready. Open **Invite volunteers**. The default **Group link** tab lets everyone use the same link or QR code. For a single-use link, choose **Individual invites**, select **Create individual invite** and share the displayed link privately. You can switch tabs without losing a newly created link. Save it before closing the panel or leaving the event. The recipient signs in or creates an account, reviews the event, and explicitly accepts. They need no organization membership and receive no management permissions. This works with discovery disabled and requires no email/OAuth provider. Invitations to hidden drafts are blocked; closed visible events can accept attendees while signup remains closed.

Recipients can return through **Invited events** before booking and **My registrations** after booking. Event managers can revoke unused links on **Individual invites**. Use **Attendees** to remove access after someone accepts either kind of link. Removing event access blocks new signups but preserves existing bookings and self-cancellation; remove assignments separately if necessary. Independently held organization membership or attendee access remains an independent path. Accepting an event invitation as a current organization member adds no redundant attendee grant.

Individual links are single-use, expire after seven days, and remain valid only while the issuer retains management authority before acceptance. The server invalidates unused invitations permanently when that authority is removed. Accepted access survives the issuer's later permission changes. Save/share tokens privately; they are returned once and never listed. A consumed link cannot restore removed participation access. Account-free participation requires explicit guest access.

V6 adds event-invitation and event-attendee tables without changing existing users, memberships, events, or registrations. Take an external protected backup before upgrading. CI runs both the full browser suite and private-hosting/disabled-discovery flows against disposable hosts/databases; the test runner waits for each host to stop before returning so consecutive runs cannot share a stale host.

## Account-free guest participation

In **Invite volunteers**, select **Allow signup without an account** before creating a link. It defaults off so existing account invitations keep their behavior. Guest-enabled links deliberately permit their holder to preview the event without signing in; visibility/listing settings are unchanged. With guest email disabled, the recipient may use an account instead, or enter a guest display name, save and acknowledge a private return link, and accept without login credentials or contact information.

The guest's private `/guest#key=...` link is distinct from the individual or group invitation and belongs to one guest. New guests invited by an organization-wide organizer can move between visible dates in the series. Existing guest keys and guests invited by a single-event manager keep their original event scope. Removing access on a date stops new signups on that date. Guests use it to select shifts, return, and cancel; managers cannot retrieve it. The UI removes the URL fragment and can retain the key in tab session storage for reloads. Use **Clear guest link from this tab** on shared devices and save the link privately for another tab/device. Losing the key has no name-based reset: managers can cancel the old booking and issue a fresh invitation. Do not copy real links into issues/logs/screenshots.

With guest email enabled, new guests verify their address before joining and receive their private link by email. A guest session lasts up to 24 hours. To return, open `/guest`, verify the same mailbox and choose the existing guest and event. This replaces the previous session for that guest. Anyone with access to a shared mailbox can recover the guests associated with it. Guests who joined without email can still use their private return links. Email recovery requires a verified address. Keep SMTP and guest email enabled for email-based guests to regain access once their sessions expire.

Guest starts and claims share one [address allowance](#application-request-limits). Code requests have a separate allowance, as do guest recovery choices and session resumption together.

V7 adds the default-false guest invitation flag and hash-only guest access table. It preserves existing users, event access, and registrations. Take a protected external backup before upgrading. Automated tests use disposable applications/databases; no guest fixtures are created on the shared pilot. CI also runs `RALLYBORO_TEST_PUBLIC_DISCOVERY=false scripts/test-ui.sh event-invitations.spec.ts guests.spec.ts discovery.spec.ts` to verify private hosting with discovery off.

## Share an event with a group

Open the event using the address volunteers can reach. **Invite volunteers** opens on **Group link**. Select an expiry, optionally enable guests, then create the link. Copy the URL or download the PNG immediately. The server cannot retrieve either later. The group link may be forwarded and a guest can join more than once. Use individual invitations for a restricted roster.

To stop new joins, use **Revoke group link**. To issue a different link, choose **Replace group link**, review the settings, confirm replacement and distribute the new link or QR code. Existing attendees keep their access and bookings. The link works with public discovery off. See [decision 009](decisions/009-event-group-links.md) for access and retry behavior.

Back up the database externally before V8. Migration preserves individual invitations and adds group link claims. Avoid logging invitation URLs, including at the reverse proxy. Treat a saved QR image as equivalent to the link itself.

## Upgrading staffing history to V9

Back up the database and stop older application instances before deploying. V9 adds job and shift revisions, indexes for schedule and token reads, and required schedule fields on registrations. Older application versions cannot write the new registration format. Restore the pre-upgrade backup with the previous application if rolling back. Reload open editor tabs after deployment.

Bookings preserve the job name, start and end instants and timezone at signup. Changing a shift no longer rewrites the displayed booking history.

## API keys

Signed-in users can create up to ten active keys across all scopes under **Account → API keys & integrations**. By default the choices are 7, 30 and 90 days, with 7 days selected.

To offer non-expiring keys and make **Never** the default for both personal and organization keys, set these environment variables and restart the application.

```dotenv
RALLYBORO_API_KEY_LIFETIMES=7,30,90,never
RALLYBORO_API_KEY_DEFAULT_LIFETIME=never
```

Use a comma-separated list of distinct day counts (1 through 100,000,000) and optionally `never`. The default must be in the list. If you omit the default, include 7 in the list. Invalid settings prevent startup.

Policy changes apply only to new keys. Non-expiring keys count toward the active limit and remain valid until revoked or invalidated. Removing `never` from the list leaves existing non-expiring keys active. Revoke unused keys in account settings.

## Personal calendar subscriptions

Account subscriptions cover upcoming confirmed shifts and Yes RSVPs across all organizations and invited events. Guests can import a single date’s full schedule or their own upcoming bookings from the guest portal. Opening Google Calendar or Outlook sends the selected shift title, time and location to that provider.

Serve the calendar path over HTTPS. Exclude `/calendar/*` paths from proxy, access and analytics logs because they contain private bearer credentials. Never cache those responses. The application stores only a token hash and returns HTTP 404 for unknown or revoked links. External calendar providers need network access to the deployment to subscribe. A one-time .ics download also works on a private network.

## Personal hosting

Set `RALLYBORO_PERSONAL_HOSTING_ENABLED=true` and restart the app or recreate the Compose container. The default is off. Signed-in users can select **Personal** and save their first draft without creating or joining an organization. The first draft or checkout creates the workspace. The account display name appears as the host, including on public listings if the host explicitly enables discovery.

In evaluation mode, select **Personal → Pricing** to view the planned catalog. In paid mode, choose **Personal → Billing**. Check **Purchasing for** before paying. The personal account has its own credits, pass and history. Viewing prices or an empty balance creates no workspace. Organization checkout remains separate.

Disabling personal hosting hides the workspace and suspends host and co-host access. It does not cancel events or remove participant commitments. Account deletion still cancels unfinished published personal events.

### Moving personal events and balances

Select **Personal**. Only organizations where you can create events appear as destinations. Review the organization and affected dates carefully. A confirmed move cannot be reversed.

- On an event, choose **Move to organization**. The entire series moves, including past, cancelled and draft dates. Links, signups and commitments stay valid. Personal co-host permissions end. The move sends no messages.
- Under **Event templates**, select a template and choose **Copy to organization**. The new template can be edited independently.
- With billing enabled, use **Billing → Move credits** to transfer unused credits. **Move remaining pass** transfers all remaining time and every series with an active date that did not redeem a credit. Cancel unwanted active dates first if necessary. A pass extends existing active coverage from its expiry.
- If any active date needs longer coverage, the review identifies it. No dates move and no credits are spent. Review the [funding policy](billing.md#personal-workspace-transfers) before confirming.

Flyway V40 adds an append-only transfer history and references from both ledgers. Each transfer records the affected IDs. Existing purchases stay with the original buyer’s workspace.

## Event RSVPs

Set `RALLYBORO_RSVPS_ENABLED=true` and restart to offer **Collect RSVPs** in the event editor for both personal and organization hosts. V41 installs the tables on every deployment. The deployment switch and each event default to off. Enabling the switch alone changes no existing event.

An organizer can open signups on a published event without creating shifts or supplies. Attendance capacity and a limit on additional guests per response are optional. Adding dates or applying a template copies the settings alone. Enabling RSVPs on an event with confirmed shifts includes those volunteers immediately. The organizer must leave room for them and for all reserved places when editing limits. Existing responses must be removed before turning off collection on that event. Close signup to stop new responses while preserving the list.

## Event and series templates

Templates are off by default. Set `RALLYBORO_TEMPLATES_ENABLED=true` in the application environment and restart the app (recreate the container for Compose). Set it to `false` to hide the controls and block all template queries and mutations. Saved templates stay in the database. Existing events, adding dates to a series and optional signup questions work either way.

Organization organizers can open a past or upcoming event and choose **Save as template**. Save one event or its entire series, including jobs, shifts, questions and supply requests. Select an existing template to replace it after confirmation. Use **Event templates** on the events page to rename, delete or apply a template. Choose a starting date and review the projected dates. Removing a date leaves every other date in place. Local times and gaps between dates are preserved. A clock change may require choosing another date to avoid ambiguous times or a duration over 24 hours.

Each new event starts hidden with signup closed. Review each draft before publishing. Invitations, manager grants, registrations, answers and supply commitments stay with the source. Changes to events and templates are independent.

## Organizer-managed guests

Set `RALLYBORO_MANAGED_GUESTS_ENABLED=true` and restart the app or recreate the Compose container. This feature defaults off. It works without email or an account for the volunteer.

1. In coverage, choose a shift and select **Add by name** under **Volunteer**. Enter the full name. If it matches an existing participant, check the event reference before selecting them. Choose a new guest for a different person with the same name.
2. For supplies, use **Assign guest supplies** on the request. Select a managed guest or enter a new name. Record the total promised for this date. Enter zero to withdraw an existing contribution.
3. Tell the volunteer about schedule changes directly. No messages are sent to a name-only guest. When a change requires reconfirmation, record agreement only after contacting the person.
4. To hand over self-service access, open **Invite volunteers → Attendees → Guest claim link**. Confirm the recipient and share the link privately. Anyone with the link can take control of the guest’s commitments. It expires after seven days. Creating another replaces the first. Revoke a misdirected link immediately.

A volunteer who claims a guest saves a new private return link or verifies their email when guest email is enabled. Only the volunteer receives the return credential. They can then import the guest into an account. Managers cannot issue another claim after handover.

Disabling the feature blocks new name-only assignments and claim operations. It preserves recorded commitments, roster visibility and regular guest access for people who already claimed. Revoke unused links before disabling if they should stay invalid when re-enabled.

## Optional signup questions

In a job or shift editor, choose **Add a question**. Job questions apply to every shift in that job. Add a shift question only when it needs extra information. Prompts and options are visible wherever that schedule is visible. Avoid asking for sensitive information.

Volunteers and guests can answer, edit suggested previous answers or skip the questions. Suggestions come from their own confirmed registrations for unchanged questions in that series. Answers never determine eligibility. Event managers can expand **Signup answers** in coverage. Managers can enter known answers when assigning a shift. Leave unknown answers blank.

## System administration

The default deployment has no system administrators. To designate one, sign in to the intended account and open **Account → Account settings → Account ID**. Verify the account and copy its UUID. In the application's external environment file set `RALLYBORO_SYSTEM_ADMINISTRATORS` to one UUID or a comma-separated list of account UUIDs. Use the account ID shown on this deployment. The short organization reference, username and email address cannot identify an administrator.

Restart all application instances with the updated environment, recreating containers when using Compose. Malformed UUIDs and empty entries in a nonempty list prevent startup. To revoke access, remove the ID and restart with the new configuration. An empty setting removes all administrator access. Refresh the browser to update the account menu.

In **Account → System administration**, search by organization name or exact organization ID. Check the ID when organizations share a name. Choosing **Review** records the administrator ID, organization ID, action and time. The page shows the 25 most recent system actions for that organization. Directory searches do not create review entries. The audit table is separate from organization access history.

Only signed-in browser accounts can use these tools. Organization ownership grants no system access. System access grants no membership, event management, private event access or volunteer information. On a billing-enabled host, review also includes the organization's current credits, pass expiration, purchase history and a form for granting credits or pass days. Each grant requires a reason. Do not enter private payment or volunteer information in the reason. A grant is visible to other system administrators and creates no sale.

## Billing foundation

Use `RALLYBORO_BILLING_MODE=DISABLED` for a free deployment without billing messages. Set `RALLYBORO_BILLING_MODE=EVALUATION` for free publishing with an organizer notice and read-only **Pricing** page. Evaluation validates the price catalog, requires no processors and leaves balances and purchase records untouched. Neither mode processes payments or callbacks. Resolve any outstanding payments before leaving paid mode.

This setting replaces the previous boolean switch. Update the environment and recreate the app container. To enforce paid publication, explicitly select `ENABLED`. Events published before the switch can stay published without charge. Changing a published interval triggers the usual funding check.

Keep payment collection disabled in production until launch checks pass. The Stripe and PayPal adapters are available for integration testing. Personal and organization checkout are available for sandbox testing. Enabling billing also enforces coverage for publication and published schedule changes. Enabling billing requires at least one active provider with valid configuration. The synthetic payment adapter used by the integration and browser tests is excluded from the application JAR.

| Environment variable | Default | Meaning |
| --- | --- | --- |
| `RALLYBORO_BILLING_MODE` | `DISABLED` | Choose `DISABLED`, `EVALUATION` or `ENABLED` |
| `RALLYBORO_STRIPE_STATUS` | `DISABLED` | Stripe lifecycle |
| `RALLYBORO_PAYPAL_STATUS` | `DISABLED` | PayPal lifecycle |
| `RALLYBORO_CREDIT_PACKS` | `1:100,5:475,10:900,25:2000` | Credits and tax-inclusive price in USD cents |
| `RALLYBORO_PASS_PLANS` | `32:499,92:1399,366:3999` | Elapsed days and tax-inclusive price in USD cents |

Use comma-separated pairs of positive integers with unique quantities per product. For example, `10:900` buys ten credits for $9. Each pass day is 86,400 seconds. A pass extends from the later of its existing expiration and the time the purchase or grant takes effect. Changes to the catalog do not change existing purchase amounts or quantities.

For either adapter, set `RALLYBORO_PUBLIC_URL` to the public HTTPS origin without a trailing slash. Both browser redirects return to `/organizations/billing` with the receiving workspace and purchase IDs. Only a processor confirmation can fulfill a purchase.

For Stripe, supply `RALLYBORO_STRIPE_SECRET_KEY` and `RALLYBORO_STRIPE_WEBHOOK_SECRET` through deployment secrets. Use test mode for verification. Deliver snapshot events for `checkout.session.completed`, `checkout.session.expired`, `checkout.session.async_payment_succeeded`, `refund.created` and `refund.updated` to `/billing/webhooks/stripe`.

For PayPal, supply `RALLYBORO_PAYPAL_CLIENT_ID`, `RALLYBORO_PAYPAL_CLIENT_SECRET` and `RALLYBORO_PAYPAL_WEBHOOK_ID` for the same app. Leave `RALLYBORO_PAYPAL_ENVIRONMENT=SANDBOX` during testing. The only other setting is `LIVE`. Deliver `CHECKOUT.ORDER.APPROVED`, `PAYMENT.CAPTURE.COMPLETED`, `PAYMENT.CAPTURE.DECLINED` and `PAYMENT.CAPTURE.REFUNDED` to `/billing/webhooks/paypal`. The approval notification triggers order lookup and capture. PayPal must be reachable for signature verification.

With billing enabled, personal hosts and organization organizers can open **Billing** next to the workspace selector. Pick a credit pack or prepaid pass and review the recipient, resulting balance or estimated expiration and total. To switch methods after abandoning checkout, use **Review pending purchase** in purchase history. If payment may have succeeded, refresh history and wait for confirmation before retrying.

Publishing private or public events and moving a published interval require coverage. The editor and **Open signups** ask before using a credit. Without coverage, keep the editor open and use the billing link in a new tab. Retry the save after payment is confirmed. Existing published events remain usable without retroactive charges.

Before launch, verify each method in its sandbox with a disposable organization. Check approval, cancellation, delayed settlement, repeated notifications, and an exceptional full refund of a duplicate payment. Compare purchase history and entitlements with the processor records after each step. Local HTTP fixtures do not exercise hosted browser screens or real notification delivery.

An `ACTIVE` provider accepts new attempts. A `RETIRING` provider can service existing attempts only. A `DISABLED` provider cannot participate. Billing off takes precedence over these states and preserves previously stored data.

Flyway V26 adds processor checkout and reversal references to payment attempts. The application accepts processor notifications at `POST /billing/webhooks/{provider}` with a 256 KiB body limit. Forward the original request bytes and signature headers unchanged. Only an enabled active or retiring adapter can verify a notification.

Flyway V25 initializes organizations with zero credits and no pass. It preserves event publication state and defaults credit redemption to false. The runtime account must be a non-superuser. The migration revokes update, delete and truncate privileges on both activity ledgers from the migration user and PUBLIC. If runtime and migration roles differ, grant the runtime role only SELECT and INSERT on these ledgers and check inherited privileges. Include the organization, event, purchase, payment attempt, mutation receipt, audit and ledger tables in the same backup and restore operation.

## Shift approvals and waitlists

V27 adds optional signup rules, shift requests and a delivery queue. Existing shifts retain immediate signup. Set the following environment variables and recreate the app container to enable the controls.

| Variable | Default | Purpose |
| --- | --- | --- |
| `RALLYBORO_APPROVALS_ENABLED` | `false` | Allow applications and organizer review |
| `RALLYBORO_WAITLISTS_ENABLED` | `false` | Allow waiting for capacity and promotion |
| `RALLYBORO_AUTO_PROMOTION_CUTOFF_HOURS` | `24` | Minimum whole hours of notice for automatic promotion, inclusive and nonnegative |

Set defaults on a job and override each option separately on individual shifts. Review requests in organizer coverage. A pending application does not reserve a place. A full shift can accept applications only with a waitlist. An organizer can promote a waiting volunteer after confirming contact and agreement. Moving a shift closes outstanding requests. Resolve requests before deleting shifts. Before disabling a feature, resolve outstanding requests and remove the associated rules. Disabling approvals leaves existing approval requirements in place to prevent unreviewed signup.

Automatic promotion requires working SMTP, explicit consent for that shift and a verified email address. Guests must also have guest email verification enabled and reenter the verified address. The app stores an encrypted delivery address for the request and clears it on withdrawal, opt-out, decline, manual confirmation or completion of delivery attempts. Keep the email encryption key backed up. Manual promotion works without mail.

An individual registration withdrawal or a capacity increase can trigger automatic promotion. Cancelling an event or shift never triggers promotion. The app checks eligibility against the shift start instant. Each promotion queues one confirmation in the registration transaction. The worker retries delivery up to five attempts. A delivery failure leaves the registration confirmed and appears in organizer review. Check SMTP configuration and contact the volunteer separately. As with other SMTP clients, an interruption after the mail server accepts a message but before delivery is recorded can result in a duplicate email.

## Web Push and installation

The application includes a manifest, icons and a notification service worker. Serve RallyBoro at the origin root over HTTPS. Allow the browser to fetch `/manifest.webmanifest`, `/push-worker.js` and the app icons without signing in. The worker has no fetch handler or offline cache. Installation does not require push, billing or SMTP.

Push delivery defaults to off. Set these application environment variables and restart the deployment to enable it. Compose forwards all four.

| Variable | Value |
| --- | --- |
| `RALLYBORO_WEB_PUSH_ENABLED` | `true` to offer subscription and run the delivery worker |
| `RALLYBORO_WEB_PUSH_PUBLIC_KEY` | Uncompressed 65-byte VAPID P-256 point, unpadded base64url |
| `RALLYBORO_WEB_PUSH_PRIVATE_KEY` | Matching 32-byte private scalar, unpadded base64url. Keep secret |
| `RALLYBORO_WEB_PUSH_SUBJECT` | Operator contact, such as `mailto:ops@example.org` or an HTTPS contact page. Visible to push services |

Generate a pair once with Node on a trusted machine. Run this outside the checkout. It creates a new owner-only file without printing the keys or overwriting an existing file.

```sh
node --input-type=module <<'NODE'
import { generateKeyPairSync } from 'node:crypto';
import { writeFileSync } from 'node:fs';
const { privateKey } = generateKeyPairSync('ec', { namedCurve: 'prime256v1' });
const { x, y, d } = privateKey.export({ format: 'jwk' });
const point = Buffer.concat([Buffer.from([4]), Buffer.from(x, 'base64url'), Buffer.from(y, 'base64url')]);
writeFileSync('rallyboro-push.env', [
  'RALLYBORO_WEB_PUSH_PUBLIC_KEY=' + point.toString('base64url'),
  'RALLYBORO_WEB_PUSH_PRIVATE_KEY=' + d,
  ''
].join('\n'), { mode: 0o600, flag: 'wx' });
NODE
```

Load the values into the deployment secret store. Keep the same pair across restarts and backups. Startup checks the pair and subject when enabled. The private key also derives a purpose-specific key to protect subscription endpoints at rest. Changing the pair invalidates old subscriptions. If rotation is necessary, disable delivery, clear the old push devices and their queued messages, then re-enable with the new pair and ask participants to opt in again. Avoid logging GraphQL variables, push URLs or authorization headers.

Allow outbound HTTPS to the supported browser push services at `fcm.googleapis.com`, `updates.push.services.mozilla.com`, `web.push.apple.com` and individual hosts under `notify.windows.com`. Redirects are disabled. The worker sends a [VAPID-authenticated](https://www.rfc-editor.org/rfc/rfc8292) empty signal. The service worker supplies generic text locally. A successful response indicates provider acceptance only.

Flyway V31 adds push devices and pending deliveries. The queue groups each staffing transaction into one alert per affected device. The worker checks account or guest access before sending, takes up to 40 due entries per pass, and limits each device to six attempts per minute per application instance. Excess alerts are dropped. Transient errors retry up to five total attempts within six hours. HTTP 404 or 410 removes the obsolete subscription. Review the `rallyboro.push.delivery` Micrometer counter by outcome and monitor hosting traffic. No endpoint or identity appears in metric tags.

Before public rollout, test opt-in, denial, a manager change, a notification click, logout and revocation on a real HTTPS deployment. Verify desktop, Android and [iPhone or iPad Home Screen installation](https://webkit.org/blog/13878/web-push-for-web-apps-on-ios-and-ipados/). Exercise account and guest access separately. Automated tests use synthetic subscriptions and simulated delivery responses.
