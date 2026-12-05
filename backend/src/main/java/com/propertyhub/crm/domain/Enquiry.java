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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A buyer's enquiry about a listing (immutable once created). Property, city, poster and buyer are
 * other modules' rows referenced by id; {@code leadId} is the poster's lead for the buyer phone.
 */
@Entity
@Table(name = "enquiries")
public class Enquiry {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "public_id", nullable = false, updatable = false, columnDefinition = "char(26)")
  private String publicId;

  @Column(name = "property_id", nullable = false, updatable = false)
  private Long propertyId;

  @Column(name = "city_id", nullable = false, updatable = false)
  private Long cityId;

  @Column(name = "poster_user_id", nullable = false, updatable = false)
  private Long posterUserId;

  @Column(name = "buyer_user_id", updatable = false)
  private Long buyerUserId;

  @Column(name = "buyer_name", length = 100, updatable = false)
  private String buyerName;

  @Column(name = "buyer_phone", nullable = false, length = 16, updatable = false)
  private String buyerPhone;

  @Column(name = "buyer_email", length = 254, updatable = false)
  private String buyerEmail;

  @Column(name = "message", length = 1000, updatable = false)
  private String message;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Column(name = "channel", nullable = false, length = 32, updatable = false)
  private EnquiryChannel channel;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Column(name = "source", nullable = false, length = 32, updatable = false)
  private EnquirySource source;

  @Column(name = "lead_id", nullable = false, updatable = false)
  private Long leadId;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  protected Enquiry() {}

  public record Details(
      Long propertyId,
      Long cityId,
      Long posterUserId,
      Long buyerUserId,
      String buyerName,
      String buyerPhone,
      String buyerEmail,
      String message,
      EnquiryChannel channel,
      EnquirySource source) {}

  public static Enquiry create(Details d, Long leadId, Instant now) {
    Enquiry e = new Enquiry();
    e.publicId = Ulid.generate(now.toEpochMilli());
    e.propertyId = d.propertyId();
    e.cityId = d.cityId();
    e.posterUserId = d.posterUserId();
    e.buyerUserId = d.buyerUserId();
    e.buyerName = d.buyerName();
    e.buyerPhone = d.buyerPhone();
    e.buyerEmail = d.buyerEmail();
    e.message = d.message();
    e.channel = d.channel();
    e.source = d.source();
    e.leadId = leadId;
    e.createdAt = now;
    return e;
  }

  public Long getId() {
    return id;
  }

  public String getPublicId() {
    return publicId;
  }

  public Long getPropertyId() {
    return propertyId;
  }

  public Long getCityId() {
    return cityId;
  }

  public Long getPosterUserId() {
    return posterUserId;
  }

  public Long getBuyerUserId() {
    return buyerUserId;
  }

  public String getBuyerName() {
    return buyerName;
  }

  public String getBuyerPhone() {
    return buyerPhone;
  }

  public String getBuyerEmail() {
    return buyerEmail;
  }

  public String getMessage() {
    return message;
  }

  public EnquiryChannel getChannel() {
    return channel;
  }

  public EnquirySource getSource() {
    return source;
  }

  public Long getLeadId() {
    return leadId;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
