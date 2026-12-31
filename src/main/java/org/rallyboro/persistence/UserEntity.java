package org.rallyboro.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "app_user")
public class UserEntity {
  private boolean deleted;
  private byte[] cancellationRecipient;

  public boolean isDeleted() {
    return deleted;
  }

  public void retire() {
    deleted = true;
    authVersion++;
    displayName = "Former volunteer";
    setContact(null, null);
    setCalendar(null, null);
    cancellationRecipient = null;
  }

  public byte[] getCancellationRecipient() {
    return cancellationRecipient;
  }

  public void setCancellationRecipient(byte[] value) {
    cancellationRecipient = value;
  }

  @Id
  @Column(name = "id")
  private UUID id;

  @Column(name = "display_name", length = 80)
  private String displayName;

  @Column(name = "auth_version")
  private int authVersion = 0;

  @Column(name = "calendar_id")
  private UUID calendarId;

  @Column(name = "calendar_hash", length = 64)
  private String calendarHash;

  @Column(name = "contact_phone")
  private byte[] contactPhone;

  @Column(name = "contact_email")
  private byte[] contactEmail;

  @Column(name = "contact_revision")
  private int contactRevision;

  public byte[] getContactPhone() {
    return contactPhone;
  }

  public byte[] getContactEmail() {
    return contactEmail;
  }

  public int getContactRevision() {
    return contactRevision;
  }

  public void setContact(byte[] phone, byte[] email) {
    contactPhone = phone;
    contactEmail = email;
    contactRevision++;
  }

  public UUID getCalendarId() {
    return calendarId;
  }

  public void setCalendar(UUID id, String hash) {
    calendarId = id;
    calendarHash = hash;
  }

  protected UserEntity() {}

  public UserEntity(UUID id) {
    this.id = id;
  }

  public UUID getId() {
    return id;
  }

  public String getDisplayName() {
    return displayName;
  }

  public void setDisplayName(String displayName) {
    this.displayName = displayName;
  }

  public int getAuthVersion() {
    return authVersion;
  }

  public void setAuthVersion(int authVersion) {
    this.authVersion = authVersion;
  }
}
