# RallyBoro Project Context

RallyBoro is hosted in the RallyBoro GitHub organization. EventManager is the historical working name; the current local workspace path remains `/home/jeremy/projects/EventManager`.

## Purpose

Build a lightweight event management system, starting with volunteer staffing and signup. Committee planning and task management will follow later. Prioritize simplicity, equally important mobile and desktop experiences, privacy, minimal administration, and very low operating cost.

The active scope is volunteer staffing/signup. See docs/product-direction.md for the 2026-11-07 direction change and new product thoughts, and docs/volunteer-signup.md for signup decisions and unresolved questions. Committee planning is deferred; its prior design remains in docs/event-planning.md. Inscriva and OpenVolunteer are inspiration only, not candidate solutions to adopt.

See docs/design-brief.md for the shareable product/design overview and proposed broad architecture. It distinguishes requested capabilities, proposed delivery scope, and open decisions.

See roadmap/README.md for the proposed implementation initiatives and release boundaries. Prioritize the runnable foundation and controlled staffing pilot in phases 1–2; later initiatives are not authorization to implement the entire roadmap at once. Resolve each phase's blocking decisions before implementation.

## Current direction (supersedes earlier planning-first assumptions below)

- Use the same application, site, file paths and build targets throughout testing and release. Keep evaluation labels out of deployed content. Keep visitor analytics disabled. Use rallyboro.com as the service name in public policy copy without claiming an LLC. Reuse the existing flag and town artwork. The standalone About and privacy pages are in `frontend/rallyboro.com/`. Preserve contact privacy and participant safeguards.
- The user/agent business API must be GraphQL. Initiative 2 needs an interactive responsive frontend with strong typing and schema-derived operation types; the Thymeleaf landing page is a temporary foundation shell. React/TypeScript, React Router, Vite, GraphQL Request, and generated operation types are selected; see docs/decisions/003-staffing-pilot.md. See docs/decisions/002-graphql-and-interactive-ui.md.
- API first and agent friendly; apply the same authorization and privacy boundaries to agents and the UI.
- Persistence (2026-11-28): use Spring Data JPA/Hibernate with typed entities, derived repositories, and generated-metamodel Criteria specifications. No handwritten SQL, native queries, or textual JPQL/HQL in application services/repositories/security/fixtures. Flyway SQL owns schema migrations; independent database test setup/assertions may use JDBC. Disable Open Session in View and use Hibernate schema validation only. Preserve explicit transaction/row-lock and revision behavior, including refreshing entities after acquiring a pessimistic lock so cached pre-lock state is not reused. See docs/decisions/005-jpa-persistence.md.
- Phase-3 first slice (2026-11-28): database-backed local username/password accounts with one-time offline recovery keys, stable user IDs separated from credentials/identity mappings, self-service organizations, scoped organization/event grants, member management, and manually shared single-use expiring invitations. No OAuth or email provider is required for this slice; future provider linking must prove control and must not merge by email/name. Legacy pilot import preserves IDs/history and runs once. Organization/invitation/permission administration is browser-session-only initially; scoped agents retain authorized staffing operations. See docs/decisions/004-local-accounts-and-scoped-access.md and docs/initiative-3-verification.md. Guest recovery, dependents, contact disclosure, email/notification delivery, and proximity discovery remain follow-up slices with open decisions.
- Support import/export to move personal and organization data between independently hosted deployments, including previous history and templates. Preserve relationships and contact privacy during migration; organization exports must not reveal contacts outside authorized scope; whether the proposed phone-sharing consent permits exports remains unresolved. Transfer format, permissions, identity mapping, and encryption/key handling remain to be designed.
- Mobile and desktop experiences are equally important for volunteer signup and organizer workflows; neither is secondary. Research notification options later; no additional notification channel is selected by this requirement.
- Private-event participation (2026-12-07): browser-session event managers create single-use seven-day attendee invitations, separate from organization/event-manager invitations. Signed-in preview/acceptance grants access only to the event, with no organization membership/management rights. Accepted outside attendees can return through `invitedEvents`, self-sign up/cancel, and appear in manager assignment candidates. `Event.canParticipate` reports current entitlement; history alone never grants signup. Hidden events block invitations and invited-event listing. Removing event access blocks new signup but preserves existing bookings/history/self-cancel; unused invitation revocation and accepted-access removal are separate actions. Pending invitations are permanently invalidated when issuer authority is removed; accepted access is independent. Invitation mutations lock organization → event → invitation; signup retains event → participant → shift. See docs/decisions/007-private-event-attendee-invitations.md. Guest signup now uses explicitly guest-enabled single-use invitations and event-scoped private return keys; see decision 008 below.
- Guest participation (2026-12-07): managers can enable account-free acceptance per event invitation (default false). Guest-enabled bearer links permit limited anonymous preview; existing account-only links retain signed-in preview. Guests get a stable domain participant but no login credentials/membership/management rights. Browser-generated 256-bit return keys are acknowledged before acceptance and stored only as hashes; same-key uncertain/concurrent retries create one identity. Return links use a fragment, removed after loading; only optional tab session storage, never local storage. Guest GraphQL operations are explicitly event/identity scoped and never install an account/agent principal. Organization agent credentials cannot be mixed with guest operations; agents can use guest capabilities without an organization bearer token, retaining CSRF. Managers can remove signup access while own booking/history/cancel remains. Names never merge identities; conflicts cannot be verified across separate guest keys/accounts. Lost keys have no name-based recovery; organizer can cancel/reinvite. See docs/decisions/008-guest-return-links.md.
- Reusable sharing (2026-12-15): decision 009 extends decisions 007–008. A manager may create one group link per event with a locally generated downloadable QR code, optional expiry and guest access off by default. Individual invitations remain single-use. Rotation checks the current ID, and revocation stops new joins without removing attendees or bookings. Link claims survive attendee removal. Guest keys remain personal and event-scoped. Sharing does not change public discovery.
- Guest email direction (2026-12-07): private return keys now; when an email provider is configured, guest access/recovery must use email. No provider is configured by this slice. Track delivery/verification/encrypted contact handling and legacy-key transition in issue #27. This does not select general event notifications or authorize starting the parked informational email thread.
- Supplies/donations module (requested 2026-12-07): backlog issue #26 tracks item/contribution requests and participant commitments separately from timed shifts. In-kind versus money/pledges, fulfillment, and payment scope remain to be decided; do not implement it as part of guest signup.
- Public event discovery (2026-12-07; optional, disabled by default with `RALLYBORO_PUBLIC_DISCOVERY=false`): anonymous `publicEvents`/`publicEvent` GraphQL queries and responsive `/discover` and `/public/events/:id` routes. Only PUBLIC events with explicit `discoverable` opt-in enter search; existing events migrate unlisted, and PUBLIC unlisted links remain accessible. Private/hidden events never enter results/counts. Bounded inclusive date windows, optional paired coordinates plus radius in kilometers, nearest/date/ID ordering, database filtering/paging through typed JPA Criteria. UI supports opt-in device or manual search coordinates, miles, and manual venue coordinates; no geocoder/federation or saved search location. Public DTOs contain event/job/shift availability, no participant identities or exact venue coordinates. Account signup uses membership/attendee grants; guest signup uses an explicitly guest-enabled invitation and event-scoped return key. `appInfo.publicDiscoveryEnabled` controls UI; disabled search returns `FEATURE_DISABLED`, while deliberately PUBLIC direct links remain available. See docs/decisions/006-public-event-discovery.md.
- Support calendar integration with Apple Calendar, Microsoft calendars, and Google Calendar, including ICS/iCalendar compatibility. Download, subscription, and direct-provider integration scope remains to be designed; this does not require calendar views or two-way synchronization.
- Distinguish reusable event templates, event series grouping related occurrences, and individual dated events. A series can be extended with additional events. Each event starts from the initial template or first event and can have its own shifts/capacities and other adjustments. New series events default to hidden with signups disabled. See docs/volunteer-signup.md for details and open design questions.
- Separate core event capabilities from deployment pricing. Most internal deployments should work without credits, checkout, or a payment processor. Event credits are optional; hosts define their own rates and may bring their own payment processors. Credit rules and processor contracts remain to be designed.
- Earlier free-public/no-notifications and $1-private pricing are a proposed policy for a particular hosted offering, not universal product rules. Define notification eligibility as deployment policy with shared privacy and abuse protections; private visibility must not inherently require payment. Organizers can share links/QR codes or share with an organization they manage.
- Organizations support invitations, membership, and events within an organization context. Clarified 2026-11-28: any signed-in user can create an organization and receives management/invitation permissions within it. Permissions are scoped to organizations/events, not global administrator/organizer/volunteer user categories; one account can have different permissions in each context. No organization bootstrap or installation-wide administrator is required for this flow. Exact grants, delegation/inheritance, and ownership transfer remain to be designed. Existing pilot enrollment and ORGANIZER/VOLUNTEER membership values are implementation limitations, not the phase-3 target. Organizational authorization remains required; do not build a general-purpose permission framework or full tenancy machinery prematurely.
- Contact information remains private by default and encrypted at rest. Stakeholder feedback (2026-11-19) proposes an exception for phone numbers: voluntary disclosure to event managers, event-required disclosure clearly presented before signup, and an optional remembered permission for the same organizer. Scope, revocation, exports, and treatment of minors remain unresolved; do not assume general organizer access or permission to share email addresses.
- The current notification preference is app-only notifications in the short term, with no built-in direct texting. This is a tentative direction replacing the earlier text/email delivery proposal, not a selected app/push technology. Verification, account-free signup, desktop access, and abuse controls still require design.
- Support requested approval-required shifts: pending requests do not reserve capacity; volunteers can see a pending-request count and still apply. Only approved assignments consume capacity. Approval must enforce capacity and conflict rules; qualification-review details and interaction with waitlists remain open.
- Slack/Discord integrations for event owners are possibilities, not MVP commitments. BAND API findings are recorded in docs/product-direction.md.
- Publish the code as open source; Apache-2.0 or MIT are candidates, with no license selected yet.
- Prototype direction (2026-11-25): use Java and Spring Boot, reflecting the maintainer's strong familiarity with both. The build foundation targets Java 25 with Spring Boot 4.2.0 dependency management and Maven 3.10.1 via the checked-in Maven Wrapper; use `./mvnw` for builds. Near-term hosting will be on the maintainer's own infrastructure with access through Tailscale. PostgreSQL is selected for the first implementation. The original foundation used JDBC/Flyway; persistence now uses Spring Data JPA/Hibernate with Flyway-owned migrations. Spring MVC and Docker Compose application packaging remain selected. Initiative 2 replaces the initial Thymeleaf shell with React/TypeScript and Spring GraphQL. Spring Security OIDC is selected for initiative 2. See docs/decisions/001-foundation.md and docs/running.md. Database deployment and all real credentials must remain outside project commits. Managed-cloud hosting and scale-to-zero are not prototype prerequisites. Work through product behavior first; another implementation language can be considered after prototyping, without treating a rewrite as required. Earlier stack choices below are historical candidates, not current defaults. Evaluate remaining choices against signup, privacy, portability, notifications, optional payments, and abuse controls.
- The historical planning domain and staged plan below are retained for later reference, not the active MVP implementation order. Define a staffing/signup MVP before substantial application code.

This repository has the initiative-1 foundation, initiative-2 controlled staffing pilot, and initiative-3 accounts, organization access, private-event attendee invitations, and guest return links, plus optional public discovery (disabled by default). Real contact collection and broader participation remain deferred. Treat this document as product and architecture context, not permission to implement the entire roadmap at once.

## Earlier planning product goals (retained for later)

- Support an organization, administrators, event owners, committee members, reusable event templates, event instances, planning task lists, individual task assignment, and useful personal views.
- Deliver one responsive application for desktop browsers, mobile browsers, and installed PWAs. Mobile task review and completion are first-class workflows.
- Authenticate with Google while keeping authorization and organization membership inside the application.
- Support in-app notifications, transactional email, attachments, and later Web Push where it proves useful.
- Avoid an always-running server and remain near $0/month at small nonprofit usage. Domain registration is outside this target.
- Keep external services behind clear interfaces so they can be replaced if needs or pricing change.
- Apply YAGNI aggressively; do not recreate Jira, Asana, or Monday.

## Historical architecture candidates (not selected)

- **Frontend:** React + TypeScript, built as a responsive installable PWA.
- **Runtime/API:** Cloudflare Workers using its scale-to-zero model.
- **Relational data:** Cloudflare D1, with automated migrations. The expected scale and concurrency are modest.
- **Attachments:** Cloudflare R2 is reserved for future file attachments; initial planning uses external reference links.
- **Authentication:** Google OAuth through Better Auth, or the current well-supported equivalent if ecosystem review shows a better fit for Workers and D1. Never implement OAuth/OIDC manually. Store application users/sessions in D1.
- **Email:** Resend initially, behind an application-owned email interface.
- **Hosting:** An all-serverless Cloudflare deployment targeting free-tier allowances and near-$0 operation.

The list above preserves the earlier proposal; none of these technologies or providers is currently selected. Earlier fallback candidates were PostgreSQL via Supabase or Neon and Cloud Run plus Neon. Do not treat those as selected alternatives either. Evaluate a simple operating model against the current product requirements and document the eventual choices. Do not use experimental Lakebed as the production foundation.

## Earlier planning identity and authorization

Google proves identity; EventManager grants access. A Google account alone must not authorize membership. Start with invitation/allowlist membership and the smallest useful permission model. Use administrator, event owner, committee member, and viewer roles as defined in docs/event-planning.md. Bootstrap administrators from a comma-separated deployment allowlist of Google email addresses.

Although the initial deployment serves one nonprofit, avoid schema choices that make multiple organizations impossible. Do not build full multi-tenancy machinery prematurely.

## Later planning domain

The core relationship is:

`Organization -> Event Template -> Event Instance -> Planning Task Lists -> Tasks`

Tasks have a simple section, status, zero or one assignee, comments, titled reference links, creator, ordering, recoverable removal, and audit timestamps. They deliberately omit due dates, priorities, dependencies, subtasks, multiple assignees, and initial file attachments.

Useful eventual views include My Tasks, Events, Completed, and Unassigned.

## PWA and mobile policy

Give mobile and desktop equal importance within an online-first experience with graceful temporary-connectivity handling and deep links. The earlier installable-PWA proposal included basic static-asset caching, a manifest/icons, and standalone presentation; validate those implementation choices when selecting technology. Research notification options later rather than treating Web Push as already selected.

Do not build a complex offline-first replicated-data or synchronization system initially. Do not create a separate native Android application. Keep the frontend amenable to later Capacitor packaging only if native features become a real requirement.

## Engineering principles

- Qwen 3.8 is a low-capability local model. Use it only for small, mechanical, tightly scoped tasks; do not assign complex implementation, architecture, security, or concurrency reviews.

- Prefer straightforward implementation, clear data relationships, simple deployments, explicit service boundaries, and maintainability over cleverness. Earlier TypeScript and relational database proposals remain technology candidates.
- Make local development resemble production and test business and authorization rules automatically.
- Test and pilot data (refined 2026-11-28): automated unit/integration/end-to-end suites use isolated applications and disposable databases, not the shared deployment. The user permits intentional functional/visual evaluation in the shared deployment using dedicated pilot users, a pilot organization, and a small reusable set of private/hidden pilot events. This supersedes the earlier blanket read-only restriction for such scoped pilot evaluation; checks outside that pilot scope remain read-only. Do not accumulate per-run events or treat automated test output as permanent demo seeding. Reuse pilot fixtures and clean up temporary synthetic records after evaluation without removing genuine participant/history data. Do not create fixtures on shared-deployment startup. Pilot organization membership alone does not restrict PUBLIC event links; pilot events must remain private/hidden.
- Never expose privileged persistence operations or authorization decisions directly to the client, regardless of the eventual storage technology.
- Avoid microservices, Kubernetes, premature abstraction, premature multi-tenancy, custom auth protocols, and speculative offline synchronization. A straightforward self-hosted application is acceptable for the prototype; the earlier preference to avoid always-running compute does not block this direction.
- Do not add a paid dependency merely for convenience when a maintainable free option meets the need; likewise, do not add major complexity merely to avoid a hypothetical small future charge.

## Historical planning-first vertical-slice plan (superseded)

Before substantial application code, review the architecture against the current platform and record the selected framework/tooling, repository layout, initial D1 schema, authentication integration, local workflow, deployment workflow, and incremental plan.

Then implement one end-to-end production-capable slice in stages:

1. Establish the React/TypeScript PWA and local Cloudflare Workers development skeleton.
2. Add D1 bindings and an automated migration workflow.
3. Integrate Google sign-in using Better Auth or the validated current equivalent.
4. Add the minimal User, Organization, Membership, Event Template, Event Instance, Event Owner, Planning Task List, and Task data model.
5. Demonstrate authenticated event/task CRUD through the Worker to D1, including create, edit, and complete.
6. Deploy to Cloudflare and verify the complete production authentication and authorization flow.
7. Review the implementation and architecture before expanding scope.

The first milestone is deliberately small:

`Google Login -> Organization -> Event -> Planning Task -> Assign / Edit / Complete`

After that milestone, expand in thin vertical slices: task lists and assignments; personal task views and due dates; comments and reference links; Resend invitations and assignment notifications; Web Push; then only evidence-backed later features.

## Deferred possibilities

Committee planning is deferred in docs/event-planning.md. Independently recurring tasks, subtasks/dependencies, calendar views, rich notification preferences, mentions, audit history, advanced search/filtering, native packaging, strong offline editing, and full multi-organization tenancy machinery remain deferred. Avoid blocking them unnecessarily, but do not implement them without an approved requirement. Basic organization membership, invitations, and organization-scoped events are now part of the signup direction. Apple/Microsoft/Google calendar integration and ICS/iCalendar support are requested capabilities; their delivery scope remains to be defined.
