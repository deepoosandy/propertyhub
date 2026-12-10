package com.propertyhub.notification.application;

import com.propertyhub.shared.config.SmsMode;
import com.propertyhub.shared.util.PhoneMasking;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Sends notification SMS through the MSG91 Flow API ({@code POST /api/v5/flow}) with the template's
 * DLT-approved flow id; payload entries become flow variables. Active outside {@code local} and
 * {@code test}; refuses to start without {@code MSG91_AUTH_KEY}. Same HTTP call as identity's OTP
 * sender, kept separate so the modules stay independent.
 */
@Component
@Profile("!local & !test")
@Conditional(SmsMode.SentViaMsg91.class)
public class Msg91SmsSender implements SmsSender {

  private static final Logger log = LoggerFactory.getLogger(Msg91SmsSender.class);

  private final RestClient client;

  @Autowired
  public Msg91SmsSender(RestClient.Builder builder, Msg91SmsProperties props) {
    this(
        props,
        builder.requestFactory(
            ClientHttpRequestFactoryBuilder.detect()
                .build(
                    HttpClientSettings.defaults()
                        .withConnectTimeout(props.connectTimeout())
                        .withReadTimeout(props.readTimeout()))));
  }

  /** For tests: uses the builder's request factory as-is (e.g. a MockRestServiceServer). */
  Msg91SmsSender(Msg91SmsProperties props, RestClient.Builder builder) {
    if (!StringUtils.hasText(props.authKey())) {
      throw new IllegalStateException("MSG91_AUTH_KEY must be set to send SMS through MSG91");
    }
    this.client =
        builder.baseUrl(props.baseUrl()).defaultHeader("authkey", props.authKey()).build();
  }

  @Override
  public void send(String phone, String templateId, Map<String, String> variables) {
    if (!StringUtils.hasText(templateId)) {
      throw new SmsDeliveryException("SMS_TEMPLATE_NOT_CONFIGURED", true);
    }
    // MSG91 expects country code + number without '+', e.g. 919876543210.
    Map<String, Object> recipient = new LinkedHashMap<>(variables);
    recipient.put("mobiles", phone.startsWith("+") ? phone.substring(1) : phone);
    Map<String, Object> body =
        Map.of("template_id", templateId, "short_url", "0", "recipients", List.of(recipient));
    Msg91Response response;
    try {
      response =
          client
              .post()
              .uri("/api/v5/flow")
              .contentType(MediaType.APPLICATION_JSON)
              .body(body)
              .retrieve()
              .body(Msg91Response.class);
    } catch (RestClientResponseException e) {
      int status = e.getStatusCode().value();
      boolean permanent =
          e.getStatusCode().is4xxClientError() && status != HttpStatus.TOO_MANY_REQUESTS.value();
      log.warn(
          "event=notification_sms_failed provider=msg91 phone={} status={}",
          PhoneMasking.mask(phone),
          status);
      throw new SmsDeliveryException("MSG91_HTTP_" + status, permanent);
    } catch (RestClientException e) {
      log.warn(
          "event=notification_sms_failed provider=msg91 phone={} error={}",
          PhoneMasking.mask(phone),
          e.getClass().getSimpleName());
      throw new SmsDeliveryException(SmsDeliveryException.UNREACHABLE, false);
    }
    if (response == null || !"success".equalsIgnoreCase(response.type())) {
      boolean permanent = response != null && isPermanentRejection(response.message());
      log.warn(
          "event=notification_sms_rejected provider=msg91 phone={} permanent={}",
          PhoneMasking.mask(phone),
          permanent);
      throw new SmsDeliveryException(
          permanent ? "MSG91_REJECTED_PERMANENT" : "MSG91_REJECTED", permanent);
    }
    log.info("event=notification_sms_sent provider=msg91 phone={}", PhoneMasking.mask(phone));
  }

  /**
   * MSG91 answers {@code type=error} with a message; errors about the request itself (template,
   * DLT, auth key, number) do not go away on retry; they are recognised by the specific phrases in
   * {@link #PERMANENT_HINTS}. Anything else (e.g. a provider-side hiccup) is retried. The message
   * itself is never stored or logged (it may echo request data).
   */
  static boolean isPermanentRejection(String message) {
    if (message == null) {
      return false;
    }
    String m = message.toLowerCase(Locale.ROOT);
    return PERMANENT_HINTS.stream().anyMatch(m::contains);
  }

  /**
   * Specific phrases only: broad words ("auth", "mobile", "flow", "invalid") also occur in
   * transient errors such as "authentication service unavailable" or "mobile network busy".
   */
  private static final List<String> PERMANENT_HINTS =
      List.of(
          "template",
          "dlt",
          "invalid mobile",
          "invalid authkey",
          "authentication failure",
          "unauthorized",
          "invalid flow id");

  record Msg91Response(String type, String message) {}
}
