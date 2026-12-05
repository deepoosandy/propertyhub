package com.propertyhub.notification.application;

import java.time.Duration;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code app.notification}: template catalogue and dispatcher settings (REQ-004).
 *
 * @param templates by template code
 * @param smsVariableMaxLength longest SMS template variable value (DLT variables are length
 *     limited); longer values are cut with an ellipsis. In-app items keep the full values.
 */
@ConfigurationProperties("app.notification")
public record NotificationProperties(
    Map<String, Template> templates, Dispatcher dispatcher, Integer smsVariableMaxLength) {

  public static final int DEFAULT_SMS_VARIABLE_MAX_LENGTH = 30;

  public NotificationProperties {
    if (smsVariableMaxLength == null) {
      smsVariableMaxLength = DEFAULT_SMS_VARIABLE_MAX_LENGTH;
    }
    if (smsVariableMaxLength < 2) {
      throw new IllegalArgumentException("app.notification.sms-variable-max-length must be >= 2");
    }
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
