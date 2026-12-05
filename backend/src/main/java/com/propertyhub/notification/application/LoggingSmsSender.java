package com.propertyhub.notification.application;

import com.propertyhub.shared.util.PhoneMasking;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Local and test profiles: logs the masked phone and template instead of sending an SMS. */
@Component
@Profile("local | test")
public class LoggingSmsSender implements SmsSender {

  private static final Logger log = LoggerFactory.getLogger(LoggingSmsSender.class);

  @Override
  public void send(String phone, String templateId, Map<String, String> variables) {
    log.info(
        "event=notification_fake_sms phone={} templateId={} variables={}",
        PhoneMasking.mask(phone),
        templateId,
        variables.keySet());
  }
}
