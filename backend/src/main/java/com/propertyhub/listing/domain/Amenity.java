package com.propertyhub.listing.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Reference data seeded by R__listing_amenity_seed.sql; read-only here. */
@Entity
@Table(name = "amenities")
public class Amenity {

  @Id private Long id;

  @Column(name = "code", nullable = false, length = 50)
  private String code;

  @Column(name = "label", nullable = false, length = 100)
  private String label;

  @Column(name = "category", length = 50)
  private String category;

  /** Property type names this amenity applies to; null means every type. */
  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "applicable_types")
  private List<String> applicableTypes;

  protected Amenity() {}

  /** For tests and seeding outside JPA. */
  public Amenity(Long id, String code, String label, String category, List<String> types) {
    this.id = id;
    this.code = code;
    this.label = label;
    this.category = category;
    this.applicableTypes = types;
  }

  public boolean appliesTo(PropertyType type) {
    return applicableTypes == null || applicableTypes.contains(type.name());
  }

  public Long getId() {
    return id;
  }

  public String getCode() {
    return code;
  }

  public String getLabel() {
    return label;
  }

  public String getCategory() {
    return category;
  }
}
