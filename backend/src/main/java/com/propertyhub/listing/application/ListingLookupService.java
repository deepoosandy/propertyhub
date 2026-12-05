package com.propertyhub.listing.application;

import com.propertyhub.listing.api.EnquiryTarget;
import com.propertyhub.listing.api.ListingLookupApi;
import com.propertyhub.listing.api.ListingRef;
import com.propertyhub.listing.api.ListingSummaryViews.PropertySummaryView;
import com.propertyhub.listing.domain.Property;
import com.propertyhub.listing.domain.PropertyRepository;
import com.propertyhub.listing.domain.PropertyStatus;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ListingLookupService implements ListingLookupApi {

  private final PropertyRepository properties;
  private final ListingViewAssembler views;

  public ListingLookupService(PropertyRepository properties, ListingViewAssembler views) {
    this.properties = properties;
    this.views = views;
  }

  @Override
  public Optional<EnquiryTarget> findActiveForEnquiry(String publicId) {
    return properties
        .findByPublicIdAndDeletedAtIsNull(publicId)
        .filter(p -> p.getStatus() == PropertyStatus.ACTIVE)
        .map(p ->
            new EnquiryTarget(
                p.getId(), p.getPublicId(), p.getPostedByUserId(), p.getTitle(), p.getCityId()));
  }

  @Override
  public Map<Long, PropertySummaryView> findSummaries(Collection<Long> propertyIds) {
    if (propertyIds.isEmpty()) {
      return Map.of();
    }
    List<Property> found = properties.findByIdInAndDeletedAtIsNull(propertyIds);
    List<PropertySummaryView> summaries = views.summaries(found);
    Map<Long, PropertySummaryView> byId = new HashMap<>();
    for (int i = 0; i < found.size(); i++) {
      byId.put(found.get(i).getId(), summaries.get(i));
    }
    return byId;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void recordEnquiry(long propertyId) {
    properties.incrementEnquiryCount(propertyId);
  }

  @Override
  public Map<String, ListingRef> findRefsByPublicIds(Collection<String> publicIds) {
    if (publicIds.isEmpty()) {
      return Map.of();
    }
    Map<String, ListingRef> refs = new HashMap<>();
    for (Property p : properties.findByPublicIdInAndDeletedAtIsNull(publicIds)) {
      refs.put(
          p.getPublicId(),
          new ListingRef(
              p.getId(),
              p.getPublicId(),
              p.getPostedByUserId(),
              p.getStatus() == PropertyStatus.ACTIVE));
    }
    return refs;
  }

  @Override
  public long countActiveByPoster(long posterUserId) {
    return properties.countByPostedByUserIdAndStatusInAndDeletedAtIsNull(
        posterUserId, List.of(PropertyStatus.ACTIVE));
  }
}
