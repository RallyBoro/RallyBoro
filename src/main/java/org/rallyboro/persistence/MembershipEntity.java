package org.rallyboro.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.DynamicUpdate;

@Entity
@DynamicUpdate
@Table(name = "membership")
public class MembershipEntity {
  @EmbeddedId private MembershipId id;

  @Column(name = "can_manage")
  private boolean canManage;

  @Column(name = "can_organize")
  private boolean canOrganize;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "user_id", insertable = false, updatable = false)
  private UserEntity user;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "organization_id", insertable = false, updatable = false)
  private OrganizationEntity organization;

  @Column(name = "creator")
  private boolean creator;

  public boolean isOwner() {
    return creator && canManage;
  }

  public void markCreator() {
    creator = true;
  }

  @Column(name = "share_phone")
  private boolean sharePhone;

  @Column(name = "share_email")
  private boolean shareEmail;

  public boolean isSharePhone() {
    return sharePhone;
  }

  public boolean isShareEmail() {
    return shareEmail;
  }

  public void setSharing(boolean phone, boolean email) {
    sharePhone = phone;
    shareEmail = email;
  }

  protected MembershipEntity() {}

  public MembershipEntity(MembershipId id) {
    this.id = id;
  }

  public MembershipId getId() {
    return id;
  }

  public boolean isCanManage() {
    return canManage;
  }

  public void setCanManage(boolean canManage) {
    this.canManage = canManage;
  }

  public boolean isCanOrganize() {
    return canOrganize;
  }

  public void setCanOrganize(boolean canOrganize) {
    this.canOrganize = canOrganize;
  }

  public UserEntity getUser() {
    return user;
  }

  public OrganizationEntity getOrganization() {
    return organization;
  }
}
