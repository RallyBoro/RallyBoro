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
- Prevent overlapping confirmed registrations for one person. Eligibility information can also be reviewed by a manager on approval-required shifts; qualification checking is not assumed to be automated. Conflict handling for multiple pending requests remains open.
- Waitlists are required.
- Users with the relevant organization/event management permissions assign event owners. Owners propose reusable changes; approval of template updates requires the corresponding management permission. These are scoped authorities, not global account roles; the exact permission breakdown remains to be designed.
- Template changes never alter an ongoing event. A completed event may become a template after personal and execution-history data is removed.
- Volunteers may cancel. Show cancellation and waitlist status without requiring notifications. Any future push delivery must respect deployment policy, volunteer preferences and abuse controls.
- Public pages show high-level event details and shifts.
- Volunteers can use [iCalendar downloads, account feeds and provider links](api.md#personal-calendars). One-time copies do not refresh. Calendar apps control subscription refresh and reminders.
- Future outputs include rosters, unfilled-shift reports, check-in sheets, volunteer hours, printable schedules, CSV exports, and per-event calendar files.
- Earlier discussions assumed simultaneous operational instances of the same type were not expected. The new series requirement permits multiple occurrences to be created in advance; do not apply the deferred planning model's one-non-completed-instance-per-template restriction to block them. Whether open occurrences may overlap remains to be decided.

## Organization creation and scoped access

Clarified November 28, 2026. Any signed-in user can create an organization and receives management/invitation permissions within it. They can invite others to organize events or participate as volunteers without an installation-wide administrator or operator-created organization. Access to an existing organization/event still requires its applicable grant or participation policy.

Permissions apply to individual organizations and events: the same account can manage one organization, organize a particular event in another, and volunteer elsewhere. Do not treat organizer or volunteer as permanent global user roles. Exact grants, delegation, inheritance, and ownership transfer remain to be designed. See [phase 3](../roadmap/03-broader-participation.md). The current pilot's file-based enrollment and two membership roles remain implementation limitations until this slice is delivered.

## Local public-event discovery

Requested November 28, 2026. People should be able to find local public events by proximity to a location, without already knowing an event link or belonging to its organization. The initial implementation is defined in [decision 006](decisions/006-public-event-discovery.md): anonymous browsing, explicitly listed public events, date filters, optional device/manual coordinates, and distance search on the current deployment. Account signup uses organization membership or an accepted event-attendee invitation (decision 007); account-free signup is available only through explicitly guest-enabled invitations and private return keys (decision 008).

Expose discovery consistently through GraphQL and the responsive mobile/desktop UI. Exclude private and hidden events from results and search metadata, including counts and location information. Public discovery does not imply permission to view participant names or contacts, manage an event, or bypass signup requirements. Dedicated pilot events stay private/hidden so they do not enter public discovery.

The first slice uses paired manual venue coordinates, opt-in listing distinct from public link access, bounded inclusive date windows, and nearest-first kilometer API searches (miles in the UI). Search locations are not saved. City/postal-code/address lookup and improvements to location entry remain future work. A map UI, geocoding provider, and persistent user-location tracking are not selected. See [phase-3 discovery planning](../roadmap/03-broader-participation.md#local-public-event-discovery).

## Mobile and desktop experience, and notifications

Mobile and desktop experiences are equally important. Keep registration status available in the responsive web interface without requiring push permission. [Phase 6](../roadmap/06-notifications-calendars-outputs.md) plans opt-in Web Push only for significant changes affecting a volunteer, such as cancellations, time or venue changes, assignments, approval decisions and waitlist offers. Calendar apps handle routine reminders. Defer SMS and email event alerts indefinitely. Existing verification, guest access and recovery emails serve separate purposes. Delivery eligibility remains independent of payment and visibility.

## Stakeholder proposal: consent-based phone sharing

Recorded 2026-11-19 for design discussion. This proposes revising the earlier absolute prohibition on organizer access to contact details; it is not approval for unrestricted contact disclosure.

- A volunteer could explicitly share their phone number with the event's authorized managers.
- An event manager could make phone-number disclosure a condition of signup. Show that condition and the intended recipients before submission; declining would mean not signing up for that event, rather than silently disclosing a stored number.
- A volunteer could choose to remember permission to share with the same organizer, avoiding repeated prompts for that organizer's future events. Do not infer this permission from one-time disclosure.
- Phone disclosure is separate from sending texts through EventManager, receiving app notifications, or sharing an email address. Keep contacts encrypted at rest and private outside the authorized disclosure scope.
- Define whether an organizer means a person, organization, or manager group; what happens when managers change; how permission is withdrawn; whether phone numbers appear in exports; and how guardian/dependent information is handled. Do not automatically migrate or widen remembered permissions across deployments.

Until this policy is settled, interpret older blanket privacy statements as the original baseline, with this scoped phone-sharing exception under discussion.

## Requested capability: approval-required shifts

An event manager can mark a shift as requiring approval, for example to check age or training qualifications. A signup is then a **pending request**, not a confirmed assignment.

- Pending requests do not consume or reserve shift capacity and do not prevent other volunteers from applying.
- Show volunteers how many requests are awaiting approval, separately from approved assignments and remaining capacity. A visible count does not imply public applicant names or qualification details.
- Clearly tell applicants that their request is awaiting approval and does not guarantee a place.
- Capacity is consumed only when a manager approves an assignment. Approval must check remaining capacity and applicable overlap rules atomically, including simultaneous approvals.
- Pending qualification review and a capacity waitlist are distinct concepts. Decide what happens when capacity fills before a pending request is reviewed, and whether applications may continue after all places are assigned.

Proposed state labels are Pending, Approved, Declined, and Withdrawn; exact names and transitions remain open. Also define reviewer permissions, required evidence, review history, whether qualifications can be reused, pending-request conflicts, and behavior when approval requirements change after people sign up. Do not assume first-come approval, automated qualification verification, or a capacity guarantee for pending applicants.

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

Decide who can view answers, how long to retain them and whether organizers need a required-response option.

## Publication and optional billing

Publication is required for participation on every deployment. An organizer can keep drafts indefinitely and preview signup without creating registrations. The server must reject new volunteer signups, guest signups and organizer assignments unless the occurrence is published, signup is open and access checks pass. Invitations, QR codes and public discovery do not override these checks. A published event can be private or unlisted. Unpublishing prevents new signups and preserves billing history.

Core staffing works without checkout. Only hosts that explicitly enable billing and configure at least one active payment provider enforce [event credits and prepaid passes](billing.md). Check each occurrence on publication, republication and changes to a published start or end instant, including private events. Permission to publish includes spending a credit. A prior redemption permanently covers that occurrence. Routine edits and changes to signup availability never trigger billing. Applying a pass or spending a credit never grants participant access.

## Event timing

Schedule in the event's time zone, defaulting to the organizer's local zone. Store timestamps in UTC. An occurrence can cross midnight and spans at most 24 elapsed hours. Split longer schedules into separate occurrences. Before the start, resolve confirmed shifts and supply commitments before moving the event. Preserve event identity, reject moves into the past and recheck pass coverage for published events without a redeemed credit. Lock the interval at the start. Show changes to affected volunteers even when notifications are unavailable.

## Event templates, series, and individual events

Every dated event belongs to one series. A single Winter Concert and a season of Football Game Concessions appear side by side. Within an organization or the invited list, only dates visible to the viewer in the selected period count. A single date opens the schedule directly. Multiple dates open a date picker. Public search remains date-based.

Organization organizers can open any schedule and choose **Add dates**. The series takes its name from that event when first extended. Each new date copies the selected event's current details, jobs, capacities and local shift times, including overnight offsets. Each copy starts hidden and unlisted with signup closed. Publishing, staffing, invitations, access grants and signups are independent per date. Changes never propagate to other dates.

An organizer can add 1–12 dates at once, with one event per local date in a series. A duplicate date, ambiguous or missing local time at a clock change, or invalid duration rejects the whole batch. Organizers can use another date as their source for the next batch.

### Planned series duration limit

Keep every occurrence’s local start date within one 12-month window beginning on the earliest date in the series. A series beginning September 1 can include dates through August 31 of the following year. Crossing January 1 is fine. Use calendar months so leap years count naturally. An overnight event counts by its start date.

Validate the complete proposed series on the server when creating, adding or rescheduling dates. Include drafts and past occurrences. Adding a date before the first occurrence can move the beginning of the window. Adding later dates never renews it. Reject an invalid batch as a whole and tell the organizer which dates fall outside the window. Offer a new series for the next period. Future templates can reuse the structure without carrying over volunteer or supply commitments.

Standalone reusable templates, automatic recurrence, bulk shift signup and optional billing implementation remain future work.

## Architectural seams to preserve

- Stable event-instance identifiers and revisioned templates capable of later holding jobs and relative shifts.
- Separate planning authorization from public-signup authorization and public pages from committee views.
- Distinct Job, Shift, VolunteerProfile, Participant, Registration, pending approval request, and WaitlistEntry concepts; do not overload Task or Membership, or treat approval-pending requests as capacity reservations.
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
- Which qualification information is needed for approval-required shifts, who reviews it, and what evidence or review history is retained?
- Can volunteers see names or only capacity counts? Minor names must never be public.
- May owners override conflicts? Are back-to-back shifts non-overlapping?
- Is waitlist promotion automatic or offered with an expiration? Can owners reorder it?
- Which lifecycle states control signup, and who opens or closes it?
- What may change after registrations exist, and which changes notify volunteers?
- Which significant changes, if any, should also alert organizers?
- Are check-in/out, no-shows, and actual hours required?
- Which reports are mandatory first? Reports and exports must not disclose unauthorized contacts; whether proposed phone-sharing permission includes export remains to be decided.
- How reliably do supported calendar clients reflect changed or cancelled bookings after a feed refresh?
- How long are contact details and historical rosters retained?
- May next year's instance be planned while only one instance of a type is publicly active?

## Earlier recommended assumptions (subject to the new direction)

Earlier recommendations were: emailed secure management links for anonymous registrations; dependents under a primary contact; only capacity counts public; audited owner conflict overrides; end-equals-start is non-overlapping; waitlist offers with expiration; one downloadable ICS per volunteer per event; next year's planning allowed while only one instance is publicly active. These remain proposals, not newly accepted requirements. Email links and waitlist offers need reconciliation with each deployment's notification policy; same-template overlap also needs reconciliation with the retained planning rules.

## Private-event attendee invitations — first implementation

[Decision 007](decisions/007-private-event-attendee-invitations.md) adds account-based invitations for one private event, independent of organization membership and management rights. Recipients preview/accept after sign-in, return through Invited events, and choose/cancel shifts under the usual capacity/conflict rules. Invitation acceptance reserves no capacity. Removing attendee access blocks future signup while preserving bookings/history/self-cancellation; event managers remove assignments separately. Existing member access remains independent. Single-use expiring invitations and accepted-access removal are distinct from organization invitations and event-manager grants. Guest participation via private return keys follows decision 008 below; general notification/contact policy remains separate.

## Guest return links — first implementation

[Decision 008](decisions/008-guest-return-links.md) delivers account-free participation through an explicitly guest-enabled single-use event invitation. Guests save a private event-scoped return link before acceptance, provide a display name, and can sign up, return, and cancel without collecting email/phone or creating login credentials. Keys are hashed and carried in URL fragments. They grant no organization/management access or other participant/event data. Names never merge identities; only the same guest identity can be checked for duplicates/overlap. Removing event access preserves personal booking history/cancellation. Lost keys cannot be retrieved by organizers or recovered by matching names; an organizer can cancel/reinvite.

Guests use private return keys by default. When guest email is explicitly enabled, guests verify their mailbox to join or recover access. See [verified email](decisions/010-verified-email.md). This does not select general event notifications, phone disclosure, account linking, or dependent registration.
