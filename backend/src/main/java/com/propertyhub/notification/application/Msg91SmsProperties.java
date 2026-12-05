package com.propertyhub.notification.application;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The MSG91 connection settings shared with OTP delivery ({@code app.sms.msg91}); bound separately
 * here so notification does not depend on identity internals. {@code authKey} comes from {@code
 * MSG91_AUTH_KEY}.
 */
@ConfigurationProperties("app.sms.msg91")
public record Msg91SmsProperties(
    String baseUrl, String authKey, Duration connectTimeout, Duration readTimeout) {

  @Override
  public String toString() {
    return "Msg91SmsProperties[baseUrl="
        + baseUrl
        + ", authKey="
        + (authKey == null || authKey.isEmpty() ? "<unset>" : "***")
        + ", connectTimeout="
        + connectTimeout
        + ", readTimeout="
        + readTimeout
        + "]";
  }
}
