package org.rallyboro.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.rallyboro.domain.EventVisibility;

@Entity
@Table(name = "event")
public class EventEntity {
  private Instant cancelledAt;
  private UUID cancelledBy;

  @Column(length = 500)
  private String cancellationReason;

  public boolean isCancelled() {
    return cancelledAt != null;
  }

  public void cancel(UUID actor, Instant now, String reason) {
    cancelledAt = now;
    cancelledBy = actor;
    cancellationReason = reason;
    signupOpen = false;
    discoverable = false;
    revision++;
  }

  @Id
  @Column(name = "id")
  private UUID id;

  @Column(name = "organization_id")
  private UUID organizationId;

  @Column(name = "series_id")
  private UUID seriesId;

  public UUID getSeriesId() {
    return seriesId;
  }

  public void setSeriesId(UUID id) {
    seriesId = id;
  }

  @Column(name = "title", length = 120)
  private String title;

  @Column(name = "description", length = 2000)
  private String description = "";

  @Column(name = "location", length = 200)
  private String location = "";

  @Column(name = "latitude")
  private Double latitude;

  @Column(name = "longitude")
  private Double longitude;

  @Column(name = "discoverable")
  private boolean discoverable;

  @Column(name = "event_date")
  private LocalDate eventDate;

  private boolean creditRedeemed;

  public boolean isCreditRedeemed() {
    return creditRedeemed;
  }

  public void markCreditRedeemed() {
    creditRedeemed = true;
  }

  private Instant startsAt;
  private Instant endsAt;
  private Instant firstPublishedAt;
  private Instant publishedAt;

  public Instant getStartsAt() {
    return startsAt;
  }

  public Instant getEndsAt() {
    return endsAt;
  }

  public Instant getFirstPublishedAt() {
    return firstPublishedAt;
  }

  public Instant getPublishedAt() {
    return publishedAt;
  }

  public boolean isPublished() {
    return publishedAt != null && visibility != EventVisibility.HIDDEN;
  }

  public void setWindow(Instant start, Instant end) {
    startsAt = start;
    endsAt = end;
  }

  private Instant originalPublishedStart;
  private boolean creditRestored;

  public Instant getOriginalPublishedStart() {
    return originalPublishedStart;
  }

  public void markRestored() {
    creditRestored = true;
  }

  public void publish() {
    publishedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    if (firstPublishedAt == null) {
      firstPublishedAt = publishedAt;
      originalPublishedStart = startsAt;
    }
  }

  @Column(name = "timezone", length = 80)
  private String timezone;

  @Column(name = "visibility", length = 10)
  @Enumerated(EnumType.STRING)
  private EventVisibility visibility = EventVisibility.HIDDEN;

  @Column(name = "signup_open")
  private boolean signupOpen;

  @Embedded private RsvpRules rsvpRules = RsvpRules.OFF;

  public RsvpRules getRsvpRules() {
    return rsvpRules;
  }

  public void setRsvpRules(RsvpRules rules) {
    rsvpRules = rules;
  }

  @Column(name = "revision")
  private int revision;

  @Column(name = "created_at")
  private Instant createdAt = Instant.now();

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "organization_id", insertable = false, updatable = false)
  private OrganizationEntity organization;

  protected EventEntity() {}

  public EventEntity(UUID id) {
    this.id = id;
  }

  public UUID getId() {
    return id;
  }

  public UUID getOrganizationId() {
    return organizationId;
  }

  public void setOrganizationId(UUID organizationId) {
    this.organizationId = organizationId;
  }

  public String getTitle() {
    return title;
  }

  public void setTitle(String title) {
    this.title = title;
  }

  public String getDescription() {
    return description;
  }

  public void setDescription(String description) {
    this.description = description;
  }

  public String getLocation() {
    return location;
  }

  public void setLocation(String location) {
    this.location = location;
  }

  public Double getLatitude() {
    return latitude;
  }

  public void setLatitude(Double latitude) {
    this.latitude = latitude;
  }

  public Double getLongitude() {
    return longitude;
  }

  public void setLongitude(Double longitude) {
    this.longitude = longitude;
  }

  public boolean isDiscoverable() {
    return discoverable;
  }

  public void setDiscoverable(boolean discoverable) {
    this.discoverable = discoverable;
  }

  public LocalDate getEventDate() {
    return eventDate;
  }

  public void setEventDate(LocalDate eventDate) {
    this.eventDate = eventDate;
  }

  public String getTimezone() {
    return timezone;
  }

  public void setTimezone(String timezone) {
    this.timezone = timezone;
  }

  public EventVisibility getVisibility() {
    return visibility;
  }

  public void setVisibility(EventVisibility visibility) {
    this.visibility = visibility;
  }

  public boolean isSignupOpen() {
    return signupOpen;
  }

  public void setSignupOpen(boolean signupOpen) {
    this.signupOpen = signupOpen;
  }

  public int getRevision() {
    return revision;
  }

  public void setRevision(int revision) {
    this.revision = revision;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(Instant createdAt) {
    this.createdAt = createdAt;
  }

  public OrganizationEntity getOrganization() {
    return organization;
  }
}
