package com.propertyhub.shared.config;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.util.StringUtils;

/**
 * Whether SMS (OTP and notifications) go through MSG91. The {@code staging} profile may run before
 * the MSG91 account and DLT templates exist: with {@code MSG91_AUTH_KEY} empty, staging logs SMS
 * instead (testers sign in with the fixed OTP from the server env). {@code prod} always sends and
 * refuses to start without the key.
 */
public final class SmsMode {

  static final String AUTH_KEY = "app.sms.msg91.auth-key";

  private SmsMode() {}

  static boolean loggedOnStaging(ConditionContext context) {
    return context.getEnvironment().matchesProfiles("staging")
        && !context.getEnvironment().matchesProfiles("prod")
        && !StringUtils.hasText(context.getEnvironment().getProperty(AUTH_KEY));
  }

  /** Staging without MSG91 credentials: SMS are logged, not sent. */
  public static final class LoggedOnStaging implements Condition {
    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
      return loggedOnStaging(context);
    }
  }

  /** Every other case: the MSG91 senders are registered (and fail fast without credentials). */
  public static final class SentViaMsg91 implements Condition {
    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
      return !loggedOnStaging(context);
    }
  }
}
