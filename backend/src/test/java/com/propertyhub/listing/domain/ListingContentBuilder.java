package com.propertyhub.listing.domain;

import java.math.BigDecimal;

/** Copy-and-change helper for ListingContent in tests. */
final class ListingContentBuilder {

  private TransactionType transactionType;
  private PropertyType propertyType;
  private String title;
  private String description;
  private Long localityId;
  private String addressLine;
  private BigDecimal areaValue;
  private BigDecimal areaSqft;
  private final ListingContent base;

  ListingContentBuilder(ListingContent base) {
    this.base = base;
    this.transactionType = base.transactionType();
    this.propertyType = base.propertyType();
    this.title = base.title();
    this.description = base.description();
    this.localityId = base.localityId();
    this.addressLine = base.addressLine();
    this.areaValue = base.areaValue();
    this.areaSqft = base.areaSqft();
  }

  ListingContentBuilder transactionType(TransactionType v) {
    transactionType = v;
    return this;
  }

  ListingContentBuilder propertyType(PropertyType v) {
    propertyType = v;
    return this;
  }

  ListingContentBuilder title(String v) {
    title = v;
    return this;
  }

  ListingContentBuilder description(String v) {
    description = v;
    return this;
  }

  ListingContentBuilder localityId(Long v) {
    localityId = v;
    return this;
  }

  ListingContentBuilder addressLine(String v) {
    addressLine = v;
    return this;
  }

  ListingContentBuilder area(BigDecimal value, BigDecimal sqft) {
    areaValue = value;
    areaSqft = sqft;
    return this;
  }

  ListingContent build() {
    ListingContent b = base;
    return new ListingContent(
        transactionType,
        propertyType,
        title,
        description,
        b.cityId(),
        localityId,
        addressLine,
        b.landmark(),
        b.pincode(),
        b.latitude(),
        b.longitude(),
        b.showExactLocation(),
        areaValue,
        b.areaUnit(),
        areaSqft,
        b.bedrooms(),
        b.bathrooms(),
        b.floorNumber(),
        b.totalFloors(),
        b.furnishing(),
        b.facing(),
        b.possessionStatus(),
        b.availableFrom(),
        b.ownershipType(),
        b.amenityIds(),
        b.attributes());
  }
}
