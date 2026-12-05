package com.propertyhub.crm.domain;

import com.propertyhub.shared.util.Ulid;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** One entry on a lead's timeline (append-only). */
@Entity
@Table(name = "lead_activities")
public class LeadActivity {

  /** {@code metadata.kind} of the NOTE written for an enquiry. */
  public static final String KIND_ENQUIRY = "ENQUIRY";

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(
      name = "public_id",
      nullable = false,
      updatable = false,
      length = 26,
      columnDefinition = "char(26)")
  private String publicId = Ulid.generate();

  @Column(name = "lead_id", nullable = false, updatable = false)
  private Long leadId;

  @Column(name = "actor_user_id", updatable = false)
  private Long actorUserId;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Column(name = "type", nullable = false, length = 32, updatable = false)
  private ActivityType type;

  @Column(name = "body", columnDefinition = "text", updatable = false)
  private String body;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "metadata", updatable = false)
  private Map<String, Object> metadata;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  protected LeadActivity() {}

  /**
   * NOTE carrying the enquiry message; {@code metadata} = {kind: ENQUIRY, enquiryId, propertyId}
   * (public ids). {@code actorUserId} is the buyer, null when anonymous.
   */
  public static LeadActivity enquiry(
      Long leadId,
      Long actorUserId,
      String message,
      String enquiryPublicId,
      String propertyPublicId,
      Instant now) {
    LeadActivity a = new LeadActivity();
    a.leadId = leadId;
    a.actorUserId = actorUserId;
    a.type = ActivityType.NOTE;
    a.body = message;
    a.metadata =
        Map.of("kind", KIND_ENQUIRY, "enquiryId", enquiryPublicId, "propertyId", propertyPublicId);
    a.createdAt = now;
    return a;
  }

  /** Any entry; {@code metadata} holds public ids and codes only. */
  public static LeadActivity of(
      Long leadId,
      Long actorUserId,
      ActivityType type,
      String body,
      Map<String, Object> metadata,
      Instant now) {
    LeadActivity a = new LeadActivity();
    a.leadId = leadId;
    a.actorUserId = actorUserId;
    a.type = type;
    a.body = body;
    a.metadata = metadata == null || metadata.isEmpty() ? null : metadata;
    a.createdAt = now;
    return a;
  }

  public String getPublicId() {
    return publicId;
  }

  public Long getId() {
    return id;
  }

  public Long getLeadId() {
    return leadId;
  }

  public Long getActorUserId() {
    return actorUserId;
  }

  public ActivityType getType() {
    return type;
  }

  public String getBody() {
    return body;
  }

  public Map<String, Object> getMetadata() {
    return metadata;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
