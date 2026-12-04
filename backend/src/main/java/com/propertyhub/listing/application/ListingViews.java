package com.propertyhub.listing.application;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.propertyhub.listing.domain.AreaUnit;
import com.propertyhub.listing.domain.PosterType;
import com.propertyhub.listing.domain.PropertyStatus;
import com.propertyhub.listing.domain.PropertyType;
import com.propertyhub.listing.domain.TransactionType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Response records matching the contract schemas of the listing endpoints. */
public final class ListingViews {

  private ListingViews() {}

  /** Contract {@code Area}. */
  public record AreaView(BigDecimal value, AreaUnit unit, BigDecimal sqft) {}

  /** Contract {@code City}. */
  public record CityView(String id, String name, String slug, String state) {}

  /** Contract {@code Locality}. */
  public record LocalityView(String id, String name, String slug, String pincode) {}

  /** Contract {@code Amenity}. */
  public record AmenityView(String code, String label, String category) {}

  public record UrlsView(String thumb, String card, String large) {}

  /** Contract {@code MediaAsset} placed on a listing. */
  public record ImageView(
      String id,
      UrlsView urls,
      Integer width,
      Integer height,
      @JsonProperty("isCover") boolean isCover,
      String caption) {}

  /** {@code PropertyDetail.poster}. */
  public record PosterView(
      String name, PosterType type, Boolean brokerVerified, String agencyName) {}

  /** Contract {@code PropertySummary} ({@code isShortlisted} arrives with shortlists). */
  public record PropertySummaryView(
      String id,
      String slug,
      String title,
      TransactionType transactionType,
      PropertyType propertyType,
      PropertyStatus status,
      long price,
      AreaView area,
      Integer bedrooms,
      CityView city,
      LocalityView locality,
      String coverImageUrl,
      PosterType posterType,
      @JsonProperty("isFeatured") boolean isFeatured,
      Instant publishedAt) {}

  /**
   * Contract {@code PropertyDetail} (PropertySummary fields flattened plus details). {@code
   * rejectionReason} is not stored yet (moderation, T-008), so it is never present.
   */
  public record PropertyDetailView(
      String id,
      String slug,
      String title,
      TransactionType transactionType,
      PropertyType propertyType,
      PropertyStatus status,
      long price,
      AreaView area,
      Integer bedrooms,
      CityView city,
      LocalityView locality,
      String coverImageUrl,
      PosterType posterType,
      @JsonProperty("isFeatured") boolean isFeatured,
      Instant publishedAt,
      String description,
      List<ImageView> images,
      List<AmenityView> amenities,
      PropertyInput details,
      PosterView poster,
      Instant expiresAt,
      int version) {}
}
