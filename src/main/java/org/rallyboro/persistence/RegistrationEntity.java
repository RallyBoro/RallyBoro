package org.rallyboro.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.rallyboro.domain.RegistrationStatus;
import org.rallyboro.domain.Retention;

@Entity
@Table(name = "registration")
public class RegistrationEntity {
  private UUID responseId;
  private boolean historicalDuplicate;

  public void transfer(UUID accountParticipant, boolean duplicate) {
    participantId = accountParticipant;
    historicalDuplicate = duplicate;
  }

  public UUID getResponseId() {
    return responseId;
  }

  public void requestResponse() {
    responseId = UUID.randomUUID();
  }

  public void reconfirm() {
    responseId = null;
  }

  private boolean cancelledBySchedule;

  public boolean isCancelledBySchedule() {
    return cancelledBySchedule;
  }

  public void cancelSchedule(Instant now) {
    responseId = null;
    cancelledBySchedule = true;
    setStatus(RegistrationStatus.CANCELLED);
    updatedAt = now;
  }

  @Column(name = "booked_job", length = 120)
  private String bookedJob;

  @Column(name = "booked_start")
  private Instant bookedStart;

  @Column(name = "booked_end")
  private Instant bookedEnd;

  @Column(name = "booked_zone", length = 80)
  private String bookedZone;

  public void captureSchedule(ShiftEntity shift, String zone) {
    bookedJob = shift.getJob().getName();
    bookedStart = shift.getStartsAt();
    bookedEnd = shift.getEndsAt();
    bookedZone = zone;
  }

  public String getBookedJob() {
    return bookedJob;
  }

  public Instant getBookedStart() {
    return bookedStart;
  }

  public Instant getBookedEnd() {
    return bookedEnd;
  }

  public String getBookedZone() {
    return bookedZone;
  }

  @Column(columnDefinition = "text")
  private String answers = "[]";

  public void clearAnswers() {
    answers = "[]";
  }

  public String visibleAnswers(Instant eventEnd) {
    return status == RegistrationStatus.CONFIRMED && eventEnd.isAfter(Instant.now().minus(Retention.ANSWERS))
        ? answers
        : "[]";
  }

  public void setAnswers(String value) {
    answers = value;
  }

  @Id
  @Column(name = "id")
  private UUID id;

  @Column(name = "participant_id")
  private UUID participantId;

  @Column(name = "shift_id")
  private UUID shiftId;

  @Column(name = "status", length = 12)
  @Enumerated(EnumType.STRING)
  private RegistrationStatus status;

  @Column(name = "created_at")
  private Instant createdAt = Instant.now();

  @Column(name = "updated_at")
  private Instant updatedAt = Instant.now();

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "participant_id", insertable = false, updatable = false)
  private ParticipantEntity participant;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "shift_id", insertable = false, updatable = false)
  private ShiftEntity shift;

  protected RegistrationEntity() {}

  public RegistrationEntity(UUID id) {
    this.id = id;
  }

  public UUID getId() {
    return id;
  }

  public UUID getParticipantId() {
    return participantId;
  }

  public void setParticipantId(UUID participantId) {
    this.participantId = participantId;
  }

  public UUID getShiftId() {
    return shiftId;
  }

  public void setShiftId(UUID shiftId) {
    this.shiftId = shiftId;
  }

  public String participationStatus() {
    return responseId == null ? status.name() : RegistrationStatus.AWAITING_RECONFIRMATION.name();
  }

  public RegistrationStatus getStatus() {
    return status;
  }

  public void setStatus(RegistrationStatus status) {
    if (status == RegistrationStatus.CANCELLED) {
      clearAnswers();
      responseId = null;
    }
    this.status = status;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(Instant createdAt) {
    this.createdAt = createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  public void setUpdatedAt(Instant updatedAt) {
    this.updatedAt = updatedAt;
  }

  public ParticipantEntity getParticipant() {
    return participant;
  }

  public ShiftEntity getShift() {
    return shift;
  }
}
