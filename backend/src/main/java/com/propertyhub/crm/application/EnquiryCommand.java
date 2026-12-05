package com.propertyhub.crm.application;

import com.propertyhub.crm.domain.EnquiryChannel;

/**
 * Contract {@code EnquiryInput}. {@code phone}, {@code otpChallengeId} and {@code otpCode} are used
 * only for anonymous buyers; a signed-in buyer's phone comes from their profile. {@code channel}
 * null = FORM.
 */
public record EnquiryCommand(
    String name,
    String phone,
    String otpChallengeId,
    String otpCode,
    String message,
    EnquiryChannel channel) {}
