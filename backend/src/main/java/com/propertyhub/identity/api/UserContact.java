package com.propertyhub.identity.api;

/**
 * Contact details of a user for modules that act on behalf of that user (e.g. an enquiry). {@code
 * id} is internal: store it, never expose it. {@code phone} is E.164 and may be null (e.g. a
 * password-only account); {@code phoneVerified} tells whether it was proven by OTP ({@code
 * users.phone_verified_at}). {@code fullName} and {@code email} may be null.
 */
public record UserContact(
    Long id,
    String publicId,
    String fullName,
    String phone,
    boolean phoneVerified,
    String email,
    boolean active) {}
