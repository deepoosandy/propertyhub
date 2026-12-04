package com.propertyhub.moderation.application;

import jakarta.validation.constraints.NotEmpty;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Moderation settings (application.yml {@code app.moderation}). {@code rejectionReasons}: allowed
 * {@code reasonCode}s for listing REJECT/SUSPEND (provisional list, REQ-002).
 */
@Validated
@ConfigurationProperties("app.moderation")
public record ModerationProperties(@NotEmpty List<String> rejectionReasons) {}
