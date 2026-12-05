package com.propertyhub.listing.api;

import com.propertyhub.listing.api.ListingSummaryViews.PropertySummaryView;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;

/** Read-only listing lookups for other modules (e.g. crm enquiries). */
public interface ListingLookupApi {

  /** The listing if it is ACTIVE and not deleted; empty otherwise. */
  Optional<EnquiryTarget> findActiveForEnquiry(String publicId);

  /**
   * Contract {@code PropertySummary} of each not-deleted listing (any status), keyed by internal
   * id, in a constant number of queries whatever the number of ids. Unknown or deleted ids are
   * absent.
   */
  Map<Long, PropertySummaryView> findSummaries(Collection<Long> propertyIds);

  /**
   * Adds one to the listing's enquiry counter, atomically, in the caller's transaction (propagation
   * MANDATORY), so it rolls back with the enquiry.
   */
  void recordEnquiry(long propertyId);
}
