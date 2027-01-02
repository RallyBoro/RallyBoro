---
title: "Volunteer Staffing and Signup"
---

# Volunteer Staffing and Signup

## Status and boundary

As of 2026-11-07, volunteer staffing/signup is the first MVP direction. Committee planning will follow later. See [product-direction.md](product-direction.md) for the new pricing, organization, API, privacy, messaging, and open-source thoughts. These newer requirements supersede conflicting assumptions below. MVP boundaries still need to be selected; retained signup decisions are not permission to implement the entire module at once.

Planning and signup share an event instance but remain separate sections. Keep planning tasks distinct from jobs and shifts. Inscriva and OpenVolunteer are inspiration only and will not be adopted as the solution.

## Decisions already made

- Volunteers use a public event link and may register without an account or sign in to preserve contact details.
- A person may register others, including minor children. Planning access remains authenticated and invitation-only.
- Owners can assign and remove volunteers.
- A Job has a name, description, and eligibility information.
- A Shift applies a job at a date, start time, end time, and capacity; one job may have many shifts.
- Event templates or a first event provide the starting structure for events in a series, including jobs and shifts. Planning tasks and shifts remain separate.
- Prevent overlapping confirmed registrations for one person. Eligibility information can also be reviewed by a manager on approval-required shifts; qualification checking is not assumed to be automated. Pending requests may overlap. Check conflicts when confirming a place.
- Support [shift approvals and waitlists](#shift-approvals-and-waitlists) as independent, optional features.
- Users with the relevant organization/event management permissions assign event owners. Owners propose reusable changes; approval of template updates requires the corresponding management permission. These are scoped authorities, not global account roles; the exact permission breakdown remains to be designed.
- Template changes never alter an ongoing event. A completed event may become a template after personal and execution-history data is removed.
- Volunteers may cancel. Show cancellation and waitlist status without requiring notifications. Push alerts require deployment configuration and individual device consent.
- Public pages show high-level event details and shifts.
- Volunteers can use [iCalendar downloads, account feeds and provider links](api.md#personal-calendars). One-time copies do not refresh. Calendar apps control subscription refresh and reminders.
- Organizers can [print check-in rosters and supply checklists](#printing-an-event). Unfilled-shift reports, volunteer hours and CSV exports remain future work.
- Earlier discussions assumed simultaneous operational instances of the same type were not expected. The new series requirement permits multiple occurrences to be created in advance; do not apply the deferred planning model's one-non-completed-instance-per-template restriction to block them. Whether open occurrences may overlap remains to be decided.

## Personal hosting and participation

When [personal hosting](running.md#personal-hosting) is enabled, choose **Personal → My events → Create event**. Check **Hosting as** before saving. A new personal event starts as a hidden draft with signup closed. Add supplies, shifts or both. **Open signups** publishes privately by default. Share an event invitation and use **Make co-host** for a registered attendee who should help manage this date. Participants can commit supplies without seeing an empty shift schedule.

Deleting the host account cancels unfinished published personal events. The review shows how many will be cancelled. The usual cancellation notice preferences apply.

**[One-way transfers](running.md#moving-personal-events-and-balances).** Moving an event or series from Personal to an organization changes who manages it. Keep existing invitations, access and commitments on the same event IDs. The move alone sends no notice and requests no reconfirmation. Membership and organization-wide sharing consent do not follow the event. See [transfer eligibility](billing.md#personal-workspace-transfers).

## Organization creation and scoped access

Clarified November 28, 2026. Any signed-in user can create an organization and receives management/invitation permissions within it. They can invite others to organize events or participate as volunteers without an installation-wide administrator or operator-created organization. Access to an existing organization/event still requires its applicable grant or participation policy.

Permissions apply to individual organizations and events: the same account can manage one organization, organize a particular event in another, and volunteer elsewhere. Do not treat organizer or volunteer as permanent global user roles. Organizations can have multiple equal owners. An owner may transfer ownership or add another manager as a backup. See [organization ownership](../roadmap/03-broader-participation.md#organization-ownership).

## Local public-event discovery

Requested November 28, 2026. People should be able to find local public events by proximity to a location, without already knowing an event link or belonging to its organization. The initial implementation is defined in [decision 006](decisions/006-public-event-discovery.md): anonymous browsing, explicitly listed public events, date filters, optional device/manual coordinates, and distance search on the current deployment. Account signup uses organization membership or an accepted event-attendee invitation (decision 007); account-free signup is available only through explicitly guest-enabled invitations and private return keys (decision 008).

Expose discovery consistently through GraphQL and the responsive mobile/desktop UI. Exclude private and hidden events from results and search metadata, including counts and location information. Public discovery does not imply permission to view participant names or contacts, manage an event, or bypass signup requirements. Dedicated pilot events stay private/hidden so they do not enter public discovery.

The first slice uses paired manual venue coordinates, opt-in listing distinct from public link access, bounded inclusive date windows, and nearest-first kilometer API searches (miles in the UI). Search locations are not saved. City/postal-code/address lookup and improvements to location entry remain future work. A map UI, geocoding provider, and persistent user-location tracking are not selected. See [phase-3 discovery planning](../roadmap/03-broader-participation.md#local-public-event-discovery).

## Mobile and desktop experience, and notifications

Keep shift status available on mobile and desktop without push permission. [Phase 6](../roadmap/06-notifications-calendars-outputs.md) provides opt-in Web Push for significant changes. Calendar apps handle reminders. [Automatic promotion confirmation](#deployment-settings-and-notification-delivery) and [schedule notices](#schedule-changes) have independent consent. Defer SMS and other event email. Keep identity and guest recovery mail separate.

When the site offers **Schedule notifications**, choose **Enable notifications** in Account, after a successful shift signup, or in the guest portal. The browser asks permission only after that action. On iPhone or iPad, use **Add to Home Screen** in Safari and open RallyBoro from its icon first. The app needs an internet connection.

Each device can receive generic alerts about important changes. Open the notification to review current commitments. Guests should keep their private link because a new tab may need it again. Account holders and guests can turn off the current device or all devices for their identity. Signing out detaches this browser from the account. Clear a private guest link separately on shared devices.

## Stakeholder proposal: consent-based phone sharing

Recorded 2026-11-19 for design discussion. This proposes revising the earlier absolute prohibition on organizer access to contact details; it is not approval for unrestricted contact disclosure.

- A volunteer could explicitly share their phone number with the event's authorized managers.
- An event manager could make phone-number disclosure a condition of signup. Show that condition and the intended recipients before submission; declining would mean not signing up for that event, rather than silently disclosing a stored number.
- A volunteer could choose to remember permission to share with the same organizer, avoiding repeated prompts for that organizer's future events. Do not infer this permission from one-time disclosure.
- Phone disclosure is separate from sending texts through EventManager, receiving app notifications, or sharing an email address. Keep contacts encrypted at rest and private outside the authorized disclosure scope.
- Define whether an organizer means a person, organization, or manager group; what happens when managers change; how permission is withdrawn; whether phone numbers appear in exports; and how guardian/dependent information is handled. Do not automatically migrate or widen remembered permissions across deployments.

Until this policy is settled, interpret older blanket privacy statements as the original baseline, with this scoped phone-sharing exception under discussion.

## Responding to an event

When a host collects RSVPs, accepting an invitation gives you access to the event. Choose **Yes**, **Maybe** or **No** on the event page. You can also leave the question unanswered. A Yes reserves one place for you plus any additional guests. Maybe shows the host a tentative headcount and reserves no places. Guests in your party need no names or accounts. Only managers see the response list.

- Edit or remove your response while signup is open and before the event starts. You can select later dates in the same series and review existing responses before saving. If any selected date fails validation, none of the changes are saved. Future dates added later receive no response.
- Confirming a shift automatically answers Yes, keeping any additional guests. Several shifts count you once. Drop all confirmed shifts before declining, changing to Maybe or removing your response. Dropping the last shift leaves the RSVP in place. Supply commitments, applications and waitlists leave it unchanged.
- An event time change asks Yes and Maybe respondents to reconfirm. Reserved places remain held. Reconfirmation is available before the new start even if signup has closed. The existing change and cancellation channels combine your affected commitments. The upcoming calendar includes a separate whole-event entry for each confirmed Yes.
- Organizers can filter and correct responses, remove them, or record a named guest when organizer-managed guests are enabled. The optional attendance sheet lists Yes and Maybe parties and marks pending reconfirmations. A response records intent only.

## Printing an event

In **Organizer coverage**, select **Print event**. Choose **Preview and print** to send the entire event date to your browser’s print dialog. You can print or save a PDF. When shifts and supplies both exist, both sheets are selected and supplies start on a fresh page. Select **Attendance list** to include Yes and Maybe parties on a separate page. If attendance is the only available sheet, it starts selected. Clear any checkbox to omit that sheet. Reopen the dialog to get a fresh snapshot after changes.

The roster groups volunteers by shift start time, then job, then name. To split the work across check-in desks, choose one or more start times, jobs or individual shifts. These filters leave the supply checklist and attendance list intact. The roster shows held places, vacancies, guests and anyone awaiting reconfirmation. Use the blank columns for arrival, departure and notes, and the walk-in rows for additional volunteers.

For each supply request, compare the requested, committed and outstanding quantities. Record what each person brings and whether durable items are returned. Paper entries do not update RallyBoro. Keep copies private. The sheets include names and event references but omit contact information, account IDs and signup answers.

## Schedule changes

Changing an event date or time zone moves its shifts with it. Changing the time of an individual shift affects only that shift. Ask the affected volunteers to reconfirm, retain their approvals and answers, and close pending applications and waitlists for the moved shifts. Anyone who still wants to apply can do so under the usual rules. If only the event boundaries change, unchanged shifts keep their bookings and queues. Supply providers reconfirm when the event interval changes. A location-only change sends a notice without requiring a response.

**Awaiting reconfirmation** holds the shift place or supply quantity. Volunteers and guests can reconfirm or decline individual commitments, or confirm all for one event when conflict-free. Only confirmed shifts appear on personal calendars and block overlapping shifts. Recheck conflicts when accepting a response. A conflict warning must never identify the other commitment. If a schedule changes again, replace outstanding requests for affected commitments and ask previously confirmed volunteers again. Never reinstate declined or removed commitments.

Organizers can review outstanding responses, release a commitment or explicitly acknowledge that they contacted the volunteer and received agreement before confirming for them. The same conflict checks apply. Organizers own follow-up. There are no automatic deadlines, removals, reminders or escalations.

Each save produces one private notice per affected participant. Combine all affected shifts and supplies into one message. The shared cancellation and schedule change preference enables one email for an eligible committed volunteer, including any conflict warning. People with only a closed application or waitlist entry receive an in-app notice. Email delivery is independent of the response workflow.

## Reassignment and capacity reductions

In event coverage, organizers and managers for that occurrence can choose **Reassign** to replace a volunteer on the same shift or move them to an available shift on that date. Signup must be open. Confirm the receiving volunteer agreed before saving. The normal access, approval and conflict checks apply, ignoring the place being released. An existing application or waitlist entry for the destination supplies that volunteer’s answers. The original registration keeps its own history. Volunteers cannot transfer places themselves.

To reduce staffing below the number of places held, choose **Reduce capacity**. Keep, release or move each volunteer, including anyone awaiting reconfirmation. For example, to go from five held places to three, explicitly release or move two. To eliminate the shift, cancel it. For supplies, choose **Reduce quantity** and enter how much each contributor should still bring, including zero to release a commitment. This affects only the selected occurrence, even for durable items. Use the ordinary editor when no commitments need to change.

Review the changes and notification policy before saving. Each affected person gets one private notice with their own changes and the usual opt-in schedule email when available. Released volunteers do not enter a waitlist. Other requests retain their order. Only a move leaving an opening can trigger automatic promotion. If the roster has changed or a destination is no longer available, reopen the dialog and review again.

## Organizer cancellations

An event manager can cancel one unfinished shift or a published, unfinished event. For a series, start with this date, this and following dates, or all remaining dates. Review the individual dates, adjust the selection and explicitly confirm a multi-date action. Only manageable, eligible dates appear. Drafts and finished events stay untouched. A never-published draft can be deleted from the editor once there are no manager invitations referencing it.

The preview counts shifts, confirmed registrations, supply commitments, pending and waitlisted requests, distinct committed participants, eligible email recipients and credits to return. A change to the selection or impact requires a fresh preview. The organizer can share a plain-text reason of up to 500 characters. Cancellation is permanent. The system retains who cancelled and when.

Cancelling an event closes signup, removes it from discovery, cancels unfinished shifts and releases supplies for that occurrence. A single shift cancellation leaves other shifts and supplies intact. Keep completed work and booking history. Close affected requests without promoting anyone. Personal calendar feeds drop cancelled commitments at refresh. Files already imported into another calendar cannot update themselves.

Participants see their own notices in My registrations or the guest portal, even without email. Request-only participants get an in-app notice. Confirmed volunteers and supply providers can opt into email separately from automatic promotion. Each operation creates at most one private notice per person across selected dates. See [delivery settings](running.md#cancellation-email) and [credit eligibility](billing.md#from-draft-to-published-event).

## Shift approvals and waitlists

Agreed December 29, 2026 for [phase 4](../roadmap/04-staffing-controls.md). Immediate signup remains the default.

### One queue per shift

Approval answers whether a participant is eligible. Waitlisting answers whether an eligible participant can wait for capacity. Track both in one queue. A confirmed place is an ordinary registration. Confirmed and provisional registrations consume capacity. Only confirmed registrations block overlapping confirmations and appear in personal calendar exports.

Set **Require approval** and **Allow waitlist** independently on a job. Each shift inherits each setting unless the organizer overrides it. Hide unavailable controls and enforce deployment limits on the server.

| Approval | Waitlist | Places available | Shift full |
| --- | --- | --- | --- |
| Off | Off | Sign up immediately | No new signup |
| On | Off | Apply for review | No new application. Existing requests stay pending |
| Off | On | Sign up immediately | Join the waitlist |
| On | On | Apply for review | Apply for review. Approval can put the applicant on the waitlist |

Keep publication, open signup and participant access checks in force. Pending requests never reserve places or limit how many people can apply while a shift has space. Enforce abuse limits and allow at most one active request per participant and shift. Retries must not create duplicate entries.

### Application and review

- Show **Apply for shift** when review is required. Explain that applying does not guarantee a place. Collect existing optional job and shift answers. No scoring, required answers, uploads or automatic disqualification.
- Organization managers, organization-wide organizers and managers of the specific event can review applications, including their own. System administration alone confers no review permission. Direct organizer assignment counts as approval and still enforces normal assignment checks.
- An approval with room and no conflict creates a confirmed registration atomically. At capacity, approval moves the applicant to the waitlist if enabled. Otherwise preserve the pending request for later review or decline. An approval decision alone never guarantees a place.
- Pending applications may overlap each other and confirmed shifts. Flag conflicts for reviewers. Never withdraw another application automatically. Recheck conflicts at confirmation, including when approving or promoting someone.
- Volunteers may withdraw a pending or waitlisted request and reapply after withdrawal or decline. Record each decision, reviewer and timestamp. Reapplication starts a new request without erasing the prior decision. Do not collect reviewer comments or rejection explanations. Confirmed volunteers use normal registration cancellation.
- Enabling review preserves confirmed registrations. Turning off review on a shift leaves existing applications for manual resolution. Resolve pending applications before deleting a shift. Stop new applications and review decisions when the event begins.

### Volunteer and organizer views

Show pending and waitlisted counts separately from confirmed and remaining places. A participant sees their own status and waitlist position in **My registrations** or through their guest return link. Explain that position can change as earlier applications are approved and does not guarantee the next opening. Keep status available without notifications.

Integrate review into organizer coverage. Only authorized reviewers can browse applicant identities and qualification answers. Applicants retain access to their own information. Public discovery never exposes the queue. Contact sharing remains a separate permission.

### Promotion and consent

Order the waitlist by original application time, including when approval comes later. An unapproved request never blocks an eligible participant. When a place opens, select the earliest eligible volunteer who opted into automatic promotion. Skip unapproved, conflicting and opted-out participants without deleting their entries or resetting their timestamps. Recheck eligibility, capacity and overlap in the same transaction that creates a registration.

| Path | Requirements |
| --- | --- |
| Automatic | Explicit per-shift opt-in, verified email, configured email delivery and at least the deployment cutoff remaining before the shift starts |
| Manual | An authorized organizer chooses any eligible volunteer and explicitly confirms they contacted the volunteer and obtained agreement |

Automatic promotion defaults to unchecked. Recheck consent, verified email and deployment mail availability before promoting anyone automatically. Show the actual cutoff and explain that promotion creates a confirmed commitment and sends a confirmation email. Volunteers can change their preference or leave the waitlist before promotion. At the default cutoff, exactly 24 hours remaining qualifies. With less time remaining, only manual promotion is available. Use the shift start instant, including for overnight events.

A volunteer without verified email can still join the waitlist and be promoted manually. Manual promotion also works when mail is disabled or the volunteer opted out. It cannot override approval, capacity or conflict checks. No expiring offers or acceptance timers are required.

### Deployment settings and notification delivery

| Environment variable | Default | Effect |
| --- | --- | --- |
| `RALLYBORO_APPROVALS_ENABLED` | `false` | Enable approval settings and review workflows |
| `RALLYBORO_WAITLISTS_ENABLED` | `false` | Enable waiting for capacity and promotion |
| `RALLYBORO_AUTO_PROMOTION_CUTOFF_HOURS` | `24` | Minimum elapsed hours before shift start for automatic promotion across the deployment |

Joining a waitlist, an approval or decline alone, and manual promotion send no email. Consent covers only the automatic confirmation. It grants no permission for other mail, reminders, broadcasts, contact disclosure or Web Push.

Write the confirmed registration, queue transition and one durable email request in the same database transaction. Use a transactional outbox keyed by promotion and channel. A background worker delivers committed requests, retries transient failures with bounds and surfaces permanent failures to authorized organizers without exposing private addresses. A rollback leaves no notification. Retries must not create a second registration or notification request. A failed delivery leaves the confirmed status visible.

[Phase 6](../roadmap/06-notifications-calendars-outputs.md#opt-in-web-push-for-significant-changes) uses a separate queue for independently opted-in Web Push. A promotion that also creates an assignment triggers only one alert per channel. Calendar apps handle reminders.

## Supply signups

Keep the supply form short. Ask for the item, quantity needed and type (**Durable** or **Consumable**). Use one optional description for requirements such as “10 × 10 ft canopy with weights” or “sealed 16 oz water bottles.” Supply requests have no custom questions.

A volunteer can offer four of twelve requested chairs without taking a shift, and another can offer the remaining eight. Supply commitments do not occupy shift capacity or create scheduling conflicts. Show quantities requested, committed and outstanding per item and occurrence. Let contributors revise or cancel their commitments.

**Consumables** require a separate commitment for each event. Offering 50 bottles of water for Friday leaves Saturday’s total unchanged.

**Durable items** can cover multiple dates. When the same item is requested on multiple eligible dates, offer three choices.

- **This event only** (default)
- **All remaining events in this series**, including the current event
- **Select specific dates**

Show the dates and quantity before confirmation. Count the same quantity toward each selected date. Two canopies for six Saturdays means providing two canopies on each Saturday. Storage, transport and returns are up to the participants and organizer.

Include only existing, published occurrences open for signup that the contributor can access. Recheck each date on submission. Never reveal inaccessible dates or create commitments on drafts. Later additions require new consent.

Contributors can withdraw from one or more future dates, including all remaining commitments. Show which dates will change before confirmation. Restore the outstanding quantity on those dates only. Preserve past records and commitments on unselected dates.

**Quantity limit.** Never accept a commitment above the remaining need for an item on any date. Show the available quantity before confirmation. When editing, count the contributor’s existing quantity toward their available total. Recheck totals atomically on the server so concurrent submissions cannot exceed the request. Extra items brought in person do not change the recorded commitment.

For a single quantity across multiple dates, show the smallest remaining quantity as the maximum. If Friday needs four more chairs and Saturday needs two, a volunteer can commit two for both dates and separately add two for Friday. If availability changes before confirmation, identify the affected dates and ask the volunteer to revise the quantity or selection. Leave all selected dates unchanged until the request fits.

## Custom qualification questions

Keep the ordinary job and shift setup unchanged. Reveal the question editor only when an organizer chooses **Add a question**. Ask for a prompt and an answer type. Show a list of choices to configure only for selection questions.

Support yes/no, short text, long text, single selection, multiple selection, number and date. Each shift inherits its job’s questions and may add its own. Show both sets together at signup. Answers are informational only. They never automatically block signup, trigger review or change capacity. Approval-required shifts still follow their separate approval policy.

When the same question appears on another shift in the event or series, let the volunteer review, edit and confirm their previous answer. Ask again if the question or available choices changed. Reusing an answer never carries over approval. Keep responses private from other volunteers and out of public discovery. Copying dates or templates must never copy answers or commitments.

Participants and authorized managers can read answers during the [retention period](running.md#data-retention). Cancellation and withdrawal clear answers immediately. Promotion transfers answers to the registration. Keep decision history after answers expire.

## Publication and optional billing

Publication is required for participation on every deployment. An organizer can keep drafts indefinitely and preview signup without creating registrations. The server must reject new volunteer signups, guest signups and organizer assignments unless the occurrence is published, signup is open and access checks pass. Invitations, QR codes and public discovery do not override these checks. A published event can be private or unlisted. Publication is permanent. Close signup to pause participation or cancel the occurrence to end it permanently.

Core staffing works without checkout. Only hosts that explicitly enable billing and configure at least one active payment provider enforce [event credits and prepaid passes](billing.md). Check each occurrence on publication and changes to a published start or end instant, including private events. Permission to publish includes spending a credit. A prior redemption permanently covers that occurrence. Routine edits and changes to signup availability never trigger billing. Applying a pass or spending a credit never grants participant access.

## Event timing

Schedule in the event's time zone, defaulting to the organizer's local zone. Store timestamps in UTC. An occurrence can cross midnight and spans at most 24 elapsed hours. Split longer schedules into separate occurrences. Before the start, organizers may move an event with existing commitments using [reconfirmation](#schedule-changes). Preserve event identity, reject moves into the past and recheck pass coverage for published events without a redeemed credit. Lock the interval at the start. Show changes to affected volunteers even when notifications are unavailable.

## Event templates, series, and individual events

Every dated event belongs to one series. A single Winter Concert and a season of Football Game Concessions appear side by side. Within an organization or the invited list, only dates visible to the viewer in the selected period count. A single date opens the schedule directly. Multiple dates open a date picker. Public search remains date-based.

Organization organizers can open any schedule and choose **Add dates**. The series takes its name from that event when first extended. Each new date copies the selected event's current details, jobs, capacities and local shift times, including overnight offsets. Each copy starts hidden and unlisted with signup closed. Publishing, staffing, invitations, access grants and signups are independent per date. Changes never propagate to other dates.

An organizer can add 1–12 dates at once, with one event per local date in a series. A duplicate date, ambiguous or missing local time at a clock change, or invalid duration rejects the whole batch. Organizers can use another date as their source for the next batch.

### Planned series duration limit

Keep every occurrence’s local start date within one 12-month window beginning on the earliest date in the series. A series beginning September 1 can include dates through August 31 of the following year. Crossing January 1 is fine. Use calendar months so leap years count naturally. An overnight event counts by its start date.

Validate the complete proposed series on the server when creating, adding or rescheduling dates. Include drafts and past occurrences. Adding a date before the first occurrence can move the beginning of the window. Adding later dates never renews it. Reject an invalid batch as a whole and tell the organizer which dates fall outside the window. Offer a new series for the next period. Future templates can reuse the structure without carrying over volunteer or supply commitments.

Templates and billing are independently configurable. Automatic recurrence and bulk shift signup remain future work.

## Architectural seams to preserve

- Stable event-instance identifiers and revisioned templates capable of later holding jobs and relative shifts.
- Separate planning authorization from public-signup authorization and public pages from committee views.
- Keep one shift queue with review status and original application time. Keep confirmed registrations separate from queue entries, tasks and memberships.
- Provider-neutral notification and email interfaces.
- Core event timezone, start/end dates, and scheduling anchor shared by planning and future signup.
- Portable import/export for personal and organization data across deployments, including history and templates; preserve relationships without relying on one cloud provider's database backup format.

## Import, export, and deployment migration

Requested 2026-11-09. People must be able to move their personal data and organization data from one deployment to another, including self-hosted deployments in another person's cloud. Include historical records and templates, not only currently active events. Preserve event-series relationships, staffing structures, registrations, memberships, template revisions, and historical attribution where present.

This is distinct from CSV reports and infrastructure backups. Migration must respect contact access permissions: export files and import tools must not reveal contacts that an organizer is not authorized to see. Whether the proposed phone-sharing consent permits exports remains unresolved. Personal exports concern the requesting person's authorized data; organization migration requires an authorized transfer mechanism for protected data. The mechanism and permissions are still to be designed.

Open migration questions include archive format/version compatibility, identity and identifier mapping, duplicate/conflict handling, encrypted transfer and destination re-encryption, historical attribution when an account is not migrated, and which deployment-specific credentials or integrations must be reconnected. Migration should not be assumed to carry active sessions or provider secrets to the destination.

## Questions remaining

- How does event-required phone disclosure interact with optional or remembered consent, guest signup and dependent participants?
- How are anonymous people matched for duplicate and overlap detection?
- Are dependents reusable participant profiles? How are groups handled when capacity is insufficient?
- Can volunteers see names or only capacity counts? Minor names must never be public.
- May owners override conflicts? Are back-to-back shifts non-overlapping?
- Which lifecycle states control signup, and who opens or closes it?
- What may change after registrations exist, and which changes notify volunteers?
- Which significant changes, if any, should also alert organizers?
- Are check-in/out, no-shows, and actual hours required?
- Which reports are mandatory first? Reports and exports must not disclose unauthorized contacts; whether proposed phone-sharing permission includes export remains to be decided.
- How reliably do supported calendar clients reflect changed or cancelled bookings after a feed refresh?
- May next year's instance be planned while only one instance of a type is publicly active?

## Earlier recommended assumptions (subject to the new direction)

Earlier recommendations were: emailed secure management links for anonymous registrations; dependents under a primary contact; only capacity counts public; audited owner conflict overrides; end-equals-start is non-overlapping; waitlist offers with expiration (superseded by the promotion rules above); one downloadable ICS per volunteer per event; next year's planning allowed while only one instance is publicly active. These remain proposals, not newly accepted requirements. The agreed queue and notification rules above supersede the earlier offer proposal. Same-template overlap remains a planning question.

## Private-event attendee invitations — first implementation

[Decision 007](decisions/007-private-event-attendee-invitations.md) adds account-based invitations for one private event, independent of organization membership and management rights. Recipients preview/accept after sign-in, return through Invited events, and choose/cancel shifts under the usual capacity/conflict rules. Invitation acceptance reserves no capacity. Removing attendee access blocks future signup while preserving bookings/history/self-cancellation; event managers remove assignments separately. Existing member access remains independent. Single-use expiring invitations and accepted-access removal are distinct from organization invitations and event-manager grants. Guest participation via private return keys follows decision 008 below; general notification/contact policy remains separate.

## Organizer-managed guests

[Add by name](running.md#organizer-managed-guests) records an offline agreement through the existing staffing permissions. The guest and the first shift or supply commitment are created in one transaction. Failed assignments leave no unused guest. Names are labels. Each guest has a separate participant ID and event reference, and selecting the same person preserves overlap checks. Separate identities cannot detect one another’s conflicts.

Organization-wide organizers create one identity for the event series, including later dates while the source grant remains. A single-event manager creates a date-only identity. No guest becomes an organization member or gains management rights. The usual signup, capacity, optional question, reassignment, printed roster and reconfirmation rules apply. No contact details or notification consent are inferred.

A [one-time claim](api.md#organizer-managed-guests) hands control to the volunteer without changing registration IDs, answers, reserved quantities or outstanding reconfirmations. Claiming a series guest requires a link issued by an organization-wide organizer. A successful claim is permanent. The separate account import still requires proof of both identities.

## Guest return links — first implementation

[Decision 008](decisions/008-guest-return-links.md) delivers account-free participation through an explicitly guest-enabled single-use event invitation. Guests save a private event-scoped return link before acceptance, provide a display name, and can sign up, return, and cancel without collecting email/phone or creating login credentials. Keys are hashed and carried in URL fragments. They grant no organization/management access or other participant/event data. Names never merge identities; independent identities are checked together during an explicit import. Removing event access preserves personal booking history/cancellation. Lost keys cannot be retrieved by organizers or recovered by matching names; an organizer can cancel/reinvite.

To keep guest commitments in a new or existing account, choose **Keep your commitments in an account** in the guest portal. Alternatively open **Account → Import guest commitments** and paste a private link or key. Review each link separately. Resolve conflicting shifts on either schedule before confirming. The [permanent import](api.md#import-guest-commitments) applies the account name and sharing settings, preserves outstanding reconfirmations and disables the old link. Volunteering as a guest remains optional.

Guests use private return keys by default. When guest email is explicitly enabled, guests verify their mailbox to join or recover access. See [verified email](decisions/010-verified-email.md). This does not select general event notifications, phone disclosure, account linking, or dependent registration.
