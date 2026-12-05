package com.propertyhub.crm.application;

import com.propertyhub.listing.api.ListingSummaryViews.PropertySummaryView;
import java.time.Instant;

/**
 * Contract {@code Enquiry}. {@code buyerPhone} is set only for the poster (inbox); {@code property}
 * is null when the listing has been deleted since. {@code leadId} (the lead's public id) is set
 * only in the poster's inbox.
 */
public record EnquiryView(
    String id,
    PropertySummaryView property,
    String buyerName,
    String buyerPhone,
    String message,
    String channel,
    Instant createdAt,
    String leadId) {}
