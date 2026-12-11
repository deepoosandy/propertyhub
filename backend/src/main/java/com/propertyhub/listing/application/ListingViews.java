package com.propertyhub.listing.application;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.propertyhub.listing.api.ListingSummaryViews.AreaView;
import com.propertyhub.listing.api.ListingSummaryViews.CityView;
import com.propertyhub.listing.api.ListingSummaryViews.LocalityView;
import com.propertyhub.listing.domain.PosterType;
import com.propertyhub.listing.domain.PropertyStatus;
import com.propertyhub.listing.domain.PropertyType;
import com.propertyhub.listing.domain.TransactionType;
import java.time.Instant;
import java.util.List;

/** Response records matching the contract schemas of the listing endpoints. */
public final class ListingViews {

  private ListingViews() {}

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

  /**
   * Contract {@code PropertyDetail} (PropertySummary fields flattened plus details). {@code
   * rejectionReason}/{@code rejectionNote} only for the poster and staff, while REJECTED. {@code
   * isShortlisted} only for authenticated callers (null, omitted, otherwise).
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
      Instant featuredUntil,
      Instant publishedAt,
      String description,
      List<ImageView> images,
      List<AmenityView> amenities,
      PropertyInput details,
      PosterView poster,
      String rejectionReason,
      String rejectionNote,
      Instant expiresAt,
      int version,
      @JsonProperty("isShortlisted") @JsonInclude(JsonInclude.Include.NON_NULL)
          Boolean isShortlisted) {}
}
