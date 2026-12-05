package com.propertyhub.crm.web;

import com.propertyhub.crm.application.EnquiryCommand;
import com.propertyhub.crm.domain.EnquiryChannel;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Contract schema {@code EnquiryInput}. */
public record EnquiryBody(
    @Size(max = 100) String name,
    @Size(max = 20) String phone,
    @Pattern(regexp = "^[0-9A-HJKMNP-TV-Z]{26}$") String otpChallengeId,
    @Pattern(regexp = "^[0-9]{6}$") String otpCode,
    @Size(max = 1000) String message,
    EnquiryChannel channel) {

  EnquiryCommand toCommand() {
    return new EnquiryCommand(name, phone, otpChallengeId, otpCode, message, channel);
  }
}
