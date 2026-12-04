package com.propertyhub.listing.domain;

import com.propertyhub.shared.persistence.BaseEntity;
import com.propertyhub.shared.web.ConflictException;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A listing and its state machine (REQ-002). City, locality, poster and media are other modules'
 * ids (no FKs, no JPA relations).
 */
@Entity
@Table(name = "properties")
public class Property extends BaseEntity {

  /** Statuses whose content the poster may edit. */
  static final Set<PropertyStatus> EDITABLE =
      EnumSet.of(
          PropertyStatus.DRAFT,
          PropertyStatus.PENDING_REVIEW,
          PropertyStatus.ACTIVE,
          PropertyStatus.PAUSED,
          PropertyStatus.REJECTED);

  /** Approved listings: a material edit sends them back to review. */
  static final Set<PropertyStatus> LIVE = EnumSet.of(PropertyStatus.ACTIVE, PropertyStatus.PAUSED);

  /** Statuses that count against the owner's free listing limit. */
  public static final Set<PropertyStatus> COUNTED_FOR_LIMIT =
      EnumSet.of(PropertyStatus.PENDING_REVIEW, PropertyStatus.ACTIVE, PropertyStatus.PAUSED);

  public static final int MAX_PHOTOS = 30;

  @Column(name = "slug", nullable = false, length = 200)
  private String slug;

  @Column(name = "posted_by_user_id", nullable = false, updatable = false)
  private Long postedByUserId;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Column(name = "poster_type", nullable = false, length = 32, updatable = false)
  private PosterType posterType;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Column(name = "transaction_type", nullable = false, length = 32)
  private TransactionType transactionType;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Column(name = "property_type", nullable = false, length = 32)
  private PropertyType propertyType;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Column(name = "status", nullable = false, length = 32)
  private PropertyStatus status;

  @Column(name = "title", nullable = false, length = 150)
  private String title;

  @Column(name = "description", columnDefinition = "text")
  private String description;

  @Column(name = "city_id", nullable = false)
  private Long cityId;

  @Column(name = "locality_id")
  private Long localityId;

  @Column(name = "address_line", length = 300)
  private String addressLine;

  @Column(name = "landmark", length = 150)
  private String landmark;

  @Column(name = "pincode", columnDefinition = "char(6)")
  private String pincode;

  @Column(name = "latitude", precision = 9, scale = 6)
  private BigDecimal latitude;

  @Column(name = "longitude", precision = 9, scale = 6)
  private BigDecimal longitude;

  @Column(name = "show_exact_location", nullable = false)
  private boolean showExactLocation;

  @Column(name = "price", nullable = false)
  private long price;

  @Column(name = "price_negotiable", nullable = false)
  private boolean priceNegotiable;

  @Column(name = "maintenance_monthly")
  private Long maintenanceMonthly;

  @Column(name = "security_deposit")
  private Long securityDeposit;

  @Column(name = "area_value", nullable = false, precision = 12, scale = 2)
  private BigDecimal areaValue;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Column(name = "area_unit", nullable = false, length = 32)
  private AreaUnit areaUnit;

  @Column(name = "area_sqft", nullable = false, precision = 14, scale = 2)
  private BigDecimal areaSqft;

  @JdbcTypeCode(SqlTypes.TINYINT)
  @Column(name = "bedrooms")
  private Integer bedrooms;

  @JdbcTypeCode(SqlTypes.TINYINT)
  @Column(name = "bathrooms")
  private Integer bathrooms;

  @JdbcTypeCode(SqlTypes.SMALLINT)
  @Column(name = "floor_number")
  private Integer floorNumber;

  @JdbcTypeCode(SqlTypes.SMALLINT)
  @Column(name = "total_floors")
  private Integer totalFloors;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Column(name = "furnishing", length = 32)
  private Furnishing furnishing;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Column(name = "facing", length = 2)
  private Facing facing;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Column(name = "possession_status", length = 32)
  private PossessionStatus possessionStatus;

  @Column(name = "available_from")
  private LocalDate availableFrom;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Column(name = "ownership_type", length = 32)
  private OwnershipType ownershipType;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "attributes")
  private Map<String, Object> attributes;

  @Column(name = "is_featured", nullable = false, insertable = false, updatable = false)
  private boolean featured;

  @Column(name = "published_at")
  private Instant publishedAt;

  @Column(name = "expires_at")
  private Instant expiresAt;

  @Column(name = "deleted_at")
  private Instant deletedAt;

  @ElementCollection
  @CollectionTable(name = "property_media", joinColumns = @JoinColumn(name = "property_id"))
  @OrderBy("sortOrder")
  private List<PropertyPhoto> photos = new ArrayList<>();

  @ElementCollection
  @CollectionTable(name = "property_amenities", joinColumns = @JoinColumn(name = "property_id"))
  @Column(name = "amenity_id", nullable = false)
  private Set<Long> amenityIds = new HashSet<>();

  protected Property() {}

  /** A new listing always starts as DRAFT (REQ-002 rule 1). */
  public static Property draft(
      Long postedByUserId,
      PosterType posterType,
      ListingContent content,
      Pricing pricing,
      String slug) {
    Property p = new Property();
    p.postedByUserId = postedByUserId;
    p.posterType = posterType;
    p.status = PropertyStatus.DRAFT;
    p.assign(content, pricing, slug);
    return p;
  }

  /**
   * Full replacement of the editable fields. On a live listing anything beyond pricing sends it
   * back to PENDING_REVIEW; DRAFT, PENDING_REVIEW and REJECTED keep their status.
   */
  public void edit(ListingContent content, Pricing pricing, String slug) {
    requireEditable();
    boolean material = !content.equals(content());
    assign(content, pricing, slug);
    if (material) {
      backToReviewIfLive();
    }
  }

  /** Replaces the ordered photos; a change on a live listing sends it back to review. */
  public void replacePhotos(List<PropertyPhoto> newPhotos) {
    requireEditable();
    if (newPhotos.size() > MAX_PHOTOS) {
      throw new IllegalArgumentException("At most " + MAX_PHOTOS + " photos");
    }
    boolean changed = newPhotos.size() != photos.size();
    for (int i = 0; !changed && i < newPhotos.size(); i++) {
      changed = !newPhotos.get(i).sameAs(photos.get(i));
    }
    if (!changed) {
      return;
    }
    photos.clear();
    photos.addAll(newPhotos);
    backToReviewIfLive();
  }

  /** DRAFT or REJECTED → PENDING_REVIEW; never straight to ACTIVE (REQ-002 rule 1). */
  public void submit() {
    requireSubmittable();
    status = PropertyStatus.PENDING_REVIEW;
  }

  /** Throws unless {@link #submit()} is allowed from the current status. */
  public void requireSubmittable() {
    if (status != PropertyStatus.DRAFT && status != PropertyStatus.REJECTED) {
      throw invalidTransition("submit");
    }
  }

  /** Poster status actions (REQ-002 rule 5). RENEW is not available yet (no expiry flow). */
  public void apply(StatusAction action) {
    status =
        switch (action) {
          case PAUSE -> transition(action, status == PropertyStatus.ACTIVE, PropertyStatus.PAUSED);
          case RESUME -> transition(action, status == PropertyStatus.PAUSED, PropertyStatus.ACTIVE);
          case MARK_SOLD ->
              transition(
                  action,
                  LIVE.contains(status) && transactionType == TransactionType.SALE,
                  PropertyStatus.SOLD);
          case MARK_RENTED ->
              transition(
                  action,
                  LIVE.contains(status) && transactionType == TransactionType.RENT,
                  PropertyStatus.RENTED);
          case RENEW -> throw invalidTransition(action.name());
        };
  }

  public void softDelete(Instant now) {
    if (deletedAt == null) {
      deletedAt = now;
    }
  }

  public boolean isPostedBy(Long userId) {
    return postedByUserId.equals(userId);
  }

  public boolean isDeleted() {
    return deletedAt != null;
  }

  /** Current non-price fields, comparable with an edit. */
  public ListingContent content() {
    return new ListingContent(
        transactionType,
        propertyType,
        title,
        description,
        cityId,
        localityId,
        addressLine,
        landmark,
        pincode,
        latitude,
        longitude,
        showExactLocation,
        areaValue,
        areaUnit,
        areaSqft,
        bedrooms,
        bathrooms,
        floorNumber,
        totalFloors,
        furnishing,
        facing,
        possessionStatus,
        availableFrom,
        ownershipType,
        amenityIds,
        attributes);
  }

  public Pricing pricing() {
    return new Pricing(price, priceNegotiable, maintenanceMonthly, securityDeposit);
  }

  private PropertyStatus transition(StatusAction action, boolean allowed, PropertyStatus target) {
    if (!allowed) {
      throw invalidTransition(action.name());
    }
    return target;
  }

  private void requireEditable() {
    if (!EDITABLE.contains(status)) {
      throw new ConflictException(
          ListingErrors.LISTING_NOT_EDITABLE, "A " + status + " listing cannot be edited");
    }
  }

  private void backToReviewIfLive() {
    if (LIVE.contains(status)) {
      status = PropertyStatus.PENDING_REVIEW;
    }
  }

  private ConflictException invalidTransition(String action) {
    return new ConflictException(
        ListingErrors.INVALID_STATUS_TRANSITION, "Cannot " + action + " a " + status + " listing");
  }

  private void assign(ListingContent c, Pricing p, String newSlug) {
    slug = newSlug;
    transactionType = c.transactionType();
    propertyType = c.propertyType();
    title = c.title();
    description = c.description();
    cityId = c.cityId();
    localityId = c.localityId();
    addressLine = c.addressLine();
    landmark = c.landmark();
    pincode = c.pincode();
    latitude = c.latitude();
    longitude = c.longitude();
    showExactLocation = c.showExactLocation();
    areaValue = c.areaValue();
    areaUnit = c.areaUnit();
    areaSqft = c.areaSqft();
    bedrooms = c.bedrooms();
    bathrooms = c.bathrooms();
    floorNumber = c.floorNumber();
    totalFloors = c.totalFloors();
    furnishing = c.furnishing();
    facing = c.facing();
    possessionStatus = c.possessionStatus();
    availableFrom = c.availableFrom();
    ownershipType = c.ownershipType();
    attributes = c.attributes() == null ? null : new java.util.LinkedHashMap<>(c.attributes());
    if (!amenityIds.equals(c.amenityIds())) {
      amenityIds.clear();
      amenityIds.addAll(c.amenityIds());
    }
    price = p.price();
    priceNegotiable = p.priceNegotiable();
    maintenanceMonthly = p.maintenanceMonthly();
    securityDeposit = p.securityDeposit();
  }

  public String getSlug() {
    return slug;
  }

  public Long getPostedByUserId() {
    return postedByUserId;
  }

  public PosterType getPosterType() {
    return posterType;
  }

  public PropertyStatus getStatus() {
    return status;
  }

  public boolean isFeatured() {
    return featured;
  }

  public Instant getPublishedAt() {
    return publishedAt;
  }

  public Instant getExpiresAt() {
    return expiresAt;
  }

  public Instant getDeletedAt() {
    return deletedAt;
  }

  /** Photos in display order (read-only). */
  public List<PropertyPhoto> getPhotos() {
    return List.copyOf(photos);
  }
}
