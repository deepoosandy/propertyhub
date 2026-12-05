package com.propertyhub.notification.application;

import java.time.Duration;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code app.notification}: template catalogue and dispatcher settings (REQ-004).
 *
 * @param templates by template code
 */
@ConfigurationProperties("app.notification")
public record NotificationProperties(Map<String, Template> templates, Dispatcher dispatcher) {

  public NotificationProperties {
    templates = templates == null ? Map.of() : Map.copyOf(templates);
    if (dispatcher == null) {
      dispatcher =
          new Dispatcher(20, 5, Duration.ofMinutes(1), Duration.ofHours(1), Duration.ofMinutes(2));
    }
  }

  /**
   * @param title in-app title pattern with {@code {payloadKey}} placeholders
   * @param body in-app body pattern
   * @param msg91TemplateId DLT-approved MSG91 flow template id for SMS (empty until registered)
   */
  public record Template(String title, String body, String msg91TemplateId) {}

  /**
   * @param batchSize rows locked per transaction
   * @param maxAttempts after this many failed attempts the row becomes FAILED
   * @param initialBackoff delay after the first failure; doubles per attempt
   * @param maxBackoff upper bound of the delay
   * @param lease how long a claimed row stays hidden from other dispatchers; claims not sent within
   *     it are left for the next claim (a crashed send is retried after it)
   */
  public record Dispatcher(
      @DefaultValue("20") int batchSize,
      @DefaultValue("5") int maxAttempts,
      @DefaultValue("1m") Duration initialBackoff,
      @DefaultValue("1h") Duration maxBackoff,
      @DefaultValue("2m") Duration lease) {}
}
