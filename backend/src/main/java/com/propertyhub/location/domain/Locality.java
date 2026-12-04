package com.propertyhub.location.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Reference data seeded by migration; only the active flag is changed (by admins). */
@Entity
@Table(name = "localities")
public class Locality {

  @Id private Long id;

  @Column(name = "public_id", nullable = false, columnDefinition = "char(26)")
  private String publicId;

  @Column(name = "city_id", nullable = false)
  private Long cityId;

  @Column(name = "name", nullable = false)
  private String name;

  @Column(name = "slug", nullable = false)
  private String slug;

  @Column(name = "pincode", columnDefinition = "char(6)")
  private String pincode;

  @Column(name = "is_active", nullable = false)
  private boolean active;

  protected Locality() {}

  public Long getId() {
    return id;
  }

  public String getPublicId() {
    return publicId;
  }

  public Long getCityId() {
    return cityId;
  }

  public String getName() {
    return name;
  }

  public String getSlug() {
    return slug;
  }

  public String getPincode() {
    return pincode;
  }

  public boolean isActive() {
    return active;
  }

  public void activate() {
    this.active = true;
  }

  public void deactivate() {
    this.active = false;
  }
}
