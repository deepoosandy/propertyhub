package com.propertyhub.crm.api;

import java.time.Instant;

/**
 * Domain event: an enquiry was stored and the poster's lead upserted. Published inside the creating
 * transaction; listeners use {@code @TransactionalEventListener(AFTER_COMMIT)}. Ids are internal
 * except {@code enquiryPublicId} and {@code propertyPublicId}; no phone numbers or messages.
 */
public record EnquiryCreated(
    Long enquiryId,
    String enquiryPublicId,
    Long propertyId,
    String propertyPublicId,
    Long cityId,
    Long posterUserId,
    Long buyerUserId,
    Long leadId,
    boolean newLead,
    Instant createdAt) {}
