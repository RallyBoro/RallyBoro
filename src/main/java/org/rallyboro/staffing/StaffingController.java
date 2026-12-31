package org.rallyboro.staffing;

import java.security.Principal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.rallyboro.security.Access;
import org.rallyboro.security.Access.Actor;
import org.rallyboro.security.AgentTokens;
import org.rallyboro.staffing.Models.AgentToken;
import org.rallyboro.staffing.Models.Answer;
import org.rallyboro.staffing.Models.AnswerInput;
import org.rallyboro.staffing.Models.EventData;
import org.rallyboro.staffing.Models.EventInput;
import org.rallyboro.staffing.Models.EventPage;
import org.rallyboro.staffing.Models.JobData;
import org.rallyboro.staffing.Models.JobInput;
import org.rallyboro.staffing.Models.Member;
import org.rallyboro.staffing.Models.RegistrationData;
import org.rallyboro.staffing.Models.SeriesDate;
import org.rallyboro.staffing.Models.ShiftData;
import org.rallyboro.staffing.Models.ShiftInput;
import org.rallyboro.staffing.Models.ShiftRevision;
import org.rallyboro.staffing.Models.SignupGuidance;
import org.rallyboro.staffing.Models.TokenGrant;
import org.rallyboro.staffing.Models.Viewer;
import org.springframework.graphql.data.ArgumentValue;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;

@Controller
public class StaffingController {
  private final StaffingService service;
  private final Access access;
  private final AgentTokens tokens;
  private final EventPrint print;

  public StaffingController(StaffingService service, Access access, AgentTokens tokens, EventPrint print) {
    this.print = print;
    this.service = service;
    this.access = access;
    this.tokens = tokens;
  }

  @QueryMapping
  public EventPrint.Snapshot eventPrint(Principal principal, @Argument UUID eventId) {
    return print.snapshot(access.actor(principal), eventId);
  }

  @QueryMapping
  public Viewer viewer(Principal principal) {
    return service.viewer(access.actor(principal));
  }

  @QueryMapping
  public EventPage events(
      Principal principal,
      @Argument UUID organizationId,
      @Argument int first,
      @Argument int offset,
      @Argument Boolean past,
      @Argument boolean groupSeries,
      @Argument UUID seriesId) {
    return service.events(access.actor(principal), organizationId, first, offset, past, groupSeries, seriesId);
  }

  @QueryMapping
  public EventData event(Principal principal, @Argument UUID id) {
    return service.event(access.actor(principal), id);
  }

  @BatchMapping(typeName = "Registration", field = "guest")
  public Map<RegistrationData, Boolean> guest(List<RegistrationData> rows) {
    var guests = service.guestParticipants(rows.stream().map(RegistrationData::participantUser).toList());
    var result = new HashMap<RegistrationData, Boolean>();
    for (var row : rows) {
      result.put(row, guests.contains(row.participantUser()));
    }
    return result;
  }

  @QueryMapping
  public List<SeriesDate> seriesDates(Principal principal, @Argument UUID eventId) {
    return service.seriesDates(access.actor(principal), eventId);
  }

  @QueryMapping
  public List<SignupGuidance> signupGuidance(Principal principal, @Argument UUID eventId) {
    return service.signupGuidance(access.actor(principal), eventId);
  }

  @QueryMapping
  public List<RegistrationData> myRegistrations(
      Principal principal, @Argument int first, @Argument int offset, @Argument Boolean past) {
    return service.myRegistrations(access.actor(principal), first, offset, past);
  }

  @QueryMapping
  public List<RegistrationData> coverage(
      Principal principal, @Argument UUID eventId, @Argument int first, @Argument int offset) {
    return service.coverage(access.actor(principal), eventId, first, offset);
  }

  @QueryMapping
  public List<Member> members(
      Principal principal, @Argument UUID organizationId, @Argument int first, @Argument int offset) {
    return service.members(access.actor(principal), organizationId, first, offset);
  }

  @QueryMapping
  public List<AgentToken> agentTokens(Principal principal, @Argument int historyOffset, @Argument int historySize) {
    return tokens.list(access.actor(principal), historyOffset, historySize);
  }

  @MutationMapping
  public EventData saveEvent(Principal principal, @Argument EventInput input, @Argument boolean confirmCredit) {
    return service.saveEvent(access.actor(principal), input, confirmCredit);
  }

  @MutationMapping
  public List<EventData> addEventDates(
      Principal principal, @Argument UUID sourceId, @Argument int revision, @Argument List<String> dates) {
    return service.addEventDates(access.actor(principal), sourceId, revision, dates);
  }

  @MutationMapping
  public JobData saveJob(Principal principal, @Argument JobInput input) {
    return service.saveJob(access.actor(principal), input);
  }

  @MutationMapping
  public ShiftData saveShift(Principal principal, @Argument ShiftInput input) {
    return service.saveShift(access.actor(principal), input);
  }

  @MutationMapping
  public boolean deleteJob(
      Principal principal, @Argument UUID id, @Argument int revision, @Argument List<ShiftRevision> shifts) {
    return service.deleteJob(access.actor(principal), id, revision, shifts);
  }

  @MutationMapping
  public boolean deleteDraft(Principal principal, @Argument UUID id, @Argument int revision) {
    return service.deleteDraft(access.actor(principal), id, revision);
  }

  @MutationMapping
  public boolean deleteShift(Principal principal, @Argument UUID id, @Argument int revision) {
    return service.deleteShift(access.actor(principal), id, revision);
  }

  @QueryMapping
  public List<Answer> previousAnswers(Principal principal, @Argument UUID shiftId) {
    return service.previousAnswers(access.actor(principal), shiftId);
  }

  @MutationMapping
  public RegistrationData signup(
      Principal principal, @Argument UUID shiftId, @Argument UUID requestId, @Argument List<AnswerInput> answers) {
    var actor = access.actor(principal);
    return service.signup(actor, shiftId, actor.id(), requestId, false, answers);
  }

  @MutationMapping
  public RegistrationData assignVolunteer(
      Principal principal,
      @Argument UUID shiftId,
      @Argument UUID userId,
      @Argument UUID requestId,
      @Argument List<AnswerInput> answers) {
    return service.signup(access.actor(principal), shiftId, userId, requestId, true, answers);
  }

  @MutationMapping
  public RegistrationData cancelRegistration(Principal principal, @Argument UUID id) {
    return service.cancel(access.actor(principal), id, false);
  }

  @MutationMapping
  public RegistrationData removeAssignment(Principal principal, @Argument UUID id) {
    return service.cancel(access.actor(principal), id, true);
  }

  @MutationMapping
  public TokenGrant createAgentToken(
      Principal principal,
      @Argument UUID organizationId,
      @Argument String name,
      @Argument boolean writeEnabled,
      @Argument ArgumentValue<Integer> expiresInDays) {
    return createToken(access.actor(principal), organizationId, name, writeEnabled, expiresInDays);
  }

  @MutationMapping
  public TokenGrant createPersonalToken(
      Principal principal,
      @Argument String name,
      @Argument boolean writeEnabled,
      @Argument ArgumentValue<Integer> expiresInDays) {
    return createToken(access.actor(principal), null, name, writeEnabled, expiresInDays);
  }

  private TokenGrant createToken(Actor actor, UUID org, String name, boolean write, ArgumentValue<Integer> days) {
    return days.isOmitted()
        ? tokens.create(actor, org, name, write)
        : tokens.create(actor, org, name, write, days.value());
  }

  @MutationMapping
  public boolean revokeAgentToken(Principal principal, @Argument UUID id) {
    return tokens.revoke(access.actor(principal), id);
  }
}
