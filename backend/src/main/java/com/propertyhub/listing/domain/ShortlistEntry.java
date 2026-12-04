package com.propertyhub.listing.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

/** A listing saved by a user ({@code shortlists}); rows are written by native upsert. */
@Entity
@Table(name = "shortlists")
@IdClass(ShortlistEntry.Key.class)
public class ShortlistEntry {

  @Id
  @Column(name = "user_id")
  private Long userId;

  @Id
  @Column(name = "property_id")
  private Long propertyId;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  protected ShortlistEntry() {}

  public Long getUserId() {
    return userId;
  }

  public Long getPropertyId() {
    return propertyId;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  /** Composite primary key (user_id, property_id). */
  public static class Key implements Serializable {

    private Long userId;
    private Long propertyId;

    protected Key() {}

    public Key(Long userId, Long propertyId) {
      this.userId = userId;
      this.propertyId = propertyId;
    }

    @Override
    public boolean equals(Object o) {
      return o instanceof Key k
          && Objects.equals(userId, k.userId)
          && Objects.equals(propertyId, k.propertyId);
    }

    @Override
    public int hashCode() {
      return Objects.hash(userId, propertyId);
    }
  }
}
