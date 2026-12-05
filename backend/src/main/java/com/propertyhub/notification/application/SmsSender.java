package com.propertyhub.notification.application;

import java.util.Map;

/** Delivers one transactional SMS through a DLT-approved provider template. */
public interface SmsSender {

  /**
   * @param phone E.164
   * @param templateId provider template id from the template catalogue (may be empty in dev)
   * @param variables template variables
   * @throws SmsDeliveryException on failure; its message is safe to store (no phone, no secrets)
   */
  void send(String phone, String templateId, Map<String, String> variables);
}
