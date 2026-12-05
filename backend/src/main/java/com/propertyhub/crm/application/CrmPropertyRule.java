package com.propertyhub.crm.application;

import com.propertyhub.crm.domain.CrmErrors;
import com.propertyhub.crm.domain.EnquiryRepository;
import com.propertyhub.crm.domain.Lead;
import com.propertyhub.listing.api.ListingLookupApi;
import com.propertyhub.listing.api.ListingRef;
import com.propertyhub.shared.web.BadRequestException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Which listings a broker may attach to a lead (interested properties, site visits): an ACTIVE
 * listing, any of the broker's own listings, a listing this lead enquired about, or one already on
 * the lead's interested list. Anything else, unknown ids included, is the same 400
 * PROPERTY_NOT_ALLOWED, so the answer never reveals whether a listing exists.
 */
@Component
class CrmPropertyRule {

  private final ListingLookupApi listings;
  private final EnquiryRepository enquiries;

  CrmPropertyRule(ListingLookupApi listings, EnquiryRepository enquiries) {
    this.listings = listings;
    this.enquiries = enquiries;
  }

  /** Public ids → internal ids, order kept, duplicates dropped. {@code lead} is null on create. */
  List<Long> resolve(long brokerId, Lead lead, Collection<String> publicIds) {
    List<String> distinct = new ArrayList<>(new LinkedHashSet<>(publicIds));
    Map<String, ListingRef> refs = listings.findRefsByPublicIds(distinct);
    Set<Long> linked = linked(lead);
    List<Long> out = new ArrayList<>(distinct.size());
    for (String publicId : distinct) {
      ListingRef ref = refs.get(publicId);
      if (ref == null || !allowed(brokerId, ref, linked)) {
        throw notAllowed();
      }
      out.add(ref.id());
    }
    return out;
  }

  Long resolveOne(long brokerId, Lead lead, String publicId) {
    return resolve(brokerId, lead, List.of(publicId)).getFirst();
  }

  private Set<Long> linked(Lead lead) {
    if (lead == null) {
      return Set.of();
    }
    Set<Long> ids = new HashSet<>(lead.getInterestedPropertyIds());
    if (lead.getId() != null) {
      ids.addAll(enquiries.findPropertyIdsByLeadId(lead.getId()));
    }
    return ids;
  }

  private static boolean allowed(long brokerId, ListingRef ref, Set<Long> linked) {
    return ref.active()
        || Objects.equals(ref.posterUserId(), brokerId)
        || linked.contains(ref.id());
  }

  private static BadRequestException notAllowed() {
    return new BadRequestException(
        CrmErrors.PROPERTY_NOT_ALLOWED,
        "Pick an active listing, one of your own listings or one the lead enquired about");
  }
}
