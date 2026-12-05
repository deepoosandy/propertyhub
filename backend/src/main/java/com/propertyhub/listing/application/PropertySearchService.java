package com.propertyhub.listing.application;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.listing.api.ListingSummaryViews.PropertySummaryView;
import com.propertyhub.listing.application.ListingViews.AmenityView;
import com.propertyhub.listing.domain.Amenity;
import com.propertyhub.listing.domain.AmenityRepository;
import com.propertyhub.listing.domain.ListingErrors;
import com.propertyhub.listing.domain.Property;
import com.propertyhub.listing.domain.PropertyRepository;
import com.propertyhub.listing.domain.PropertySearchPort;
import com.propertyhub.listing.domain.PropertySearchPort.SearchResult;
import com.propertyhub.listing.domain.SearchCriteria;
import com.propertyhub.location.api.CityRef;
import com.propertyhub.location.api.LocalityRef;
import com.propertyhub.location.api.LocationApi;
import com.propertyhub.shared.web.BadRequestException;
import com.propertyhub.shared.web.NotFoundException;
import com.propertyhub.shared.web.PageResponse;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Public marketplace search and the amenity catalogue (ADR-007). */
@Service
@Transactional(readOnly = true)
public class PropertySearchService {

  private final PropertySearchPort search;
  private final PropertyRepository properties;
  private final AmenityRepository amenities;
  private final LocationApi location;
  private final IdentityApi identity;
  private final ListingViewAssembler views;

  public PropertySearchService(
      PropertySearchPort search,
      PropertyRepository properties,
      AmenityRepository amenities,
      LocationApi location,
      IdentityApi identity,
      ListingViewAssembler views) {
    this.search = search;
    this.properties = properties;
    this.amenities = amenities;
    this.location = location;
    this.identity = identity;
    this.views = views;
  }

  /**
   * ACTIVE listings of an active city, never in an inactive locality (a locality filter resolves
   * active localities only). Unknown or inactive locality slugs match nothing.
   *
   * @param callerPublicId null for anonymous callers (no {@code isShortlisted})
   */
  public PageResponse<PropertySummaryView> search(
      String callerPublicId, SearchQuery query, int page, int size) {
    requireRange(query.minPrice(), query.maxPrice(), "minPrice", "maxPrice");
    requireRange(query.minAreaSqft(), query.maxAreaSqft(), "minAreaSqft", "maxAreaSqft");
    CityRef city =
        location
            .findActiveCityBySlug(query.city())
            .orElseThrow(
                () -> new NotFoundException(ListingErrors.CITY_NOT_FOUND, "City not found"));
    Set<Long> localityIds = new HashSet<>();
    Set<Long> hiddenLocalityIds = Set.of();
    boolean localityFilter = query.localities() != null && !query.localities().isEmpty();
    if (!localityFilter) {
      hiddenLocalityIds = Set.copyOf(location.findInactiveLocalityIds(city.id()));
    } else {
      for (String slug : new LinkedHashSet<>(query.localities())) {
        location
            .findActiveLocality(city.id(), slug)
            .map(LocalityRef::id)
            .ifPresent(localityIds::add);
      }
      if (localityIds.isEmpty()) {
        return new PageResponse<>(List.of(), page, size, 0, 0);
      }
    }
    SearchCriteria criteria =
        new SearchCriteria(
            city.id(),
            localityIds,
            hiddenLocalityIds,
            query.transactionType(),
            query.propertyTypes() == null ? null : Set.copyOf(query.propertyTypes()),
            query.minPrice(),
            query.maxPrice(),
            query.bedrooms() == null ? null : Set.copyOf(query.bedrooms()),
            query.minAreaSqft(),
            query.maxAreaSqft(),
            query.furnishing(),
            query.posterType(),
            sanitise(query.q()),
            query.sort());
    SearchResult result = search.search(criteria, page, size);
    Long viewer =
        callerPublicId == null ? null : identity.findActiveUserId(callerPublicId).orElse(null);
    List<PropertySummaryView> items = views.summaries(inOrder(result.ids()), viewer);
    int totalPages = (int) ((result.total() + size - 1) / size);
    return new PageResponse<>(items, page, size, result.total(), totalPages);
  }

  /** All amenities, by category (null last), then label. */
  public List<AmenityView> amenities() {
    return amenities.findAll().stream()
        .sorted(
            Comparator.comparing(
                    Amenity::getCategory, Comparator.nullsLast(Comparator.<String>naturalOrder()))
                .thenComparing(Amenity::getLabel)
                .thenComparing(Amenity::getCode))
        .map(a -> new AmenityView(a.getCode(), a.getLabel(), a.getCategory()))
        .toList();
  }

  /**
   * Keeps letters, digits and combining marks only, so the text never carries full-text operators
   * or quotes; null when nothing is left.
   */
  static String sanitise(String q) {
    if (q == null) {
      return null;
    }
    String cleaned = q.replaceAll("[^\\p{L}\\p{M}\\p{N}]+", " ").strip();
    return cleaned.isEmpty() ? null : cleaned;
  }

  private List<Property> inOrder(List<Long> ids) {
    if (ids.isEmpty()) {
      return List.of();
    }
    Map<Long, Property> byId =
        properties.findAllById(ids).stream()
            .collect(Collectors.toMap(Property::getId, Function.identity()));
    return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
  }

  private static <T extends Comparable<? super T>> void requireRange(
      T min, T max, String minName, String maxName) {
    if (min != null && max != null && min.compareTo(max) > 0) {
      throw new BadRequestException(
          ListingErrors.INVALID_RANGE, minName + " must not be greater than " + maxName);
    }
  }
}
