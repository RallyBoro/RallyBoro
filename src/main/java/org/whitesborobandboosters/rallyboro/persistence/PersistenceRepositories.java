package org.whitesborobandboosters.rallyboro.persistence;

import org.springframework.stereotype.Component;

/** Typed repositories shared by the existing small services; contains no persistence policy. */
@Component
public record PersistenceRepositories(
    UserRepository users,
    OrganizationRepository organizations,
    MembershipRepository memberships,
    EventRepository events,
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
    PilotImportRepository imports,
    ProbeRepository probes) {}
