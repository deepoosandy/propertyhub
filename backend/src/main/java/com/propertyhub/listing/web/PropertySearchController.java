package com.propertyhub.listing.web;

import com.propertyhub.listing.api.ListingSummaryViews.PropertySummaryView;
import com.propertyhub.listing.application.ListingViews.AmenityView;
import com.propertyhub.listing.application.PropertySearchService;
import com.propertyhub.listing.application.SearchQuery;
import com.propertyhub.listing.domain.Furnishing;
import com.propertyhub.listing.domain.PosterType;
import com.propertyhub.listing.domain.PropertyType;
import com.propertyhub.listing.domain.SearchSort;
import com.propertyhub.listing.domain.TransactionType;
import com.propertyhub.shared.web.ApiPaths;
import com.propertyhub.shared.web.PageResponse;
import com.propertyhub.shared.web.ValidationFailedException;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Public marketplace search and amenity catalogue; a bearer token adds {@code isShortlisted}. */
@RestController
public class PropertySearchController {

  /** Deepest offset (page * size) served; deeper OFFSET scans are expensive and not useful. */
  static final long MAX_RESULT_WINDOW = 10_000;

  private final PropertySearchService search;

  public PropertySearchController(PropertySearchService search) {
    this.search = search;
  }

  @GetMapping(ApiPaths.BASE + "/properties")
  public PageResponse<PropertySummaryView> search(
      @RequestParam @NotBlank @Size(max = 100) String city,
      @RequestParam(required = false) @Size(max = 20)
          List<@NotBlank @Size(max = 150) String> localities,
      @RequestParam(required = false) TransactionType transactionType,
      @RequestParam(required = false) List<PropertyType> propertyTypes,
      @RequestParam(required = false) @Min(0) Long minPrice,
      @RequestParam(required = false) @Min(0) Long maxPrice,
      @RequestParam(required = false) @Size(max = 21) List<@Min(0) @Max(20) Integer> bedrooms,
      @RequestParam(required = false) @DecimalMin("0") BigDecimal minAreaSqft,
      @RequestParam(required = false) @DecimalMin("0") BigDecimal maxAreaSqft,
      @RequestParam(required = false) Furnishing furnishing,
      @RequestParam(required = false) PosterType posterType,
      @RequestParam(required = false) @Size(max = 100) String q,
      @RequestParam(defaultValue = "RELEVANCE") SearchSort sort,
      @RequestParam(defaultValue = "0") @Min(0) int page,
      @RequestParam(defaultValue = "" + PageResponse.DEFAULT_SIZE)
          @Min(1)
          @Max(PageResponse.MAX_SIZE)
          int size,
      Authentication authentication) {
    if ((long) page * size > MAX_RESULT_WINDOW) {
      throw new ValidationFailedException(
          "page",
          "MAX_RESULT_WINDOW",
          "page * size must not exceed " + MAX_RESULT_WINDOW + "; narrow the filters instead");
    }
    SearchQuery query =
        new SearchQuery(
            city,
            localities,
            transactionType,
            propertyTypes,
            minPrice,
            maxPrice,
            bedrooms,
            minAreaSqft,
            maxAreaSqft,
            furnishing,
            posterType,
            q,
            sort);
    return search.search(callerOf(authentication), query, page, size);
  }

  @GetMapping(ApiPaths.BASE + "/amenities")
  public ResponseEntity<List<AmenityView>> amenities() {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePublic())
        .body(search.amenities());
  }

  private static String callerOf(Authentication authentication) {
    return authentication instanceof JwtAuthenticationToken jwt && jwt.isAuthenticated()
        ? jwt.getToken().getSubject()
        : null;
  }
}
