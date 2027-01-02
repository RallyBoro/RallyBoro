package org.rallyboro.persistence;

import org.springframework.stereotype.Component;

/** Typed repositories shared by the existing small services; contains no persistence policy. */
@Component
public record PersistenceRepositories(
    UserRepository users,
    BrowserSignInRepository browserSignIns,
    OrganizationRepository organizations,
    MembershipRepository memberships,
    EventRepository events,
    RsvpRepository rsvps,
    SupplyRepository supplies,
    CommitmentRepository commitments,
    EventSeriesRepository series,
    JobRepository jobs,
    ShiftRepository shifts,
    StaffingCounts counts,
    ParticipantRepository participants,
    RegistrationRepository registrations,
    MutationReceiptRepository receipts,
    AgentTokenRepository tokens,
    CredentialRepository credentials,
    ExternalIdentityRepository identities,
    EventManagerRepository managers,
    EventAttendeeRepository attendees,
    EventInvitationRepository eventInvitations,
    EventLinkClaimRepository linkClaims,
    GuestAccessRepository guests,
    InvitationRepository invitations,
    AccessAuditRepository audit,
    ProbeRepository probes) {}
