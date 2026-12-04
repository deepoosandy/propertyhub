package com.propertyhub.identity.application;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * MSG91 SMS settings (application.yml {@code app.sms.msg91}). {@code authKey} and {@code
 * otpTemplateId} come from the environment ({@code MSG91_AUTH_KEY}, {@code MSG91_OTP_TEMPLATE_ID});
 * {@code otpVariable} is the variable name used in the DLT-approved MSG91 flow template.
 */
@ConfigurationProperties("app.sms.msg91")
public record Msg91Properties(
    String baseUrl,
    String authKey,
    String otpTemplateId,
    String otpVariable,
    Duration connectTimeout,
    Duration readTimeout) {}
