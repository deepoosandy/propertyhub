package com.propertyhub.identity.application;

import com.propertyhub.identity.domain.OtpPurpose;
import com.propertyhub.shared.config.SmsMode;
import com.propertyhub.shared.util.PhoneMasking;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Sends OTPs by SMS through the MSG91 Flow API ({@code POST /api/v5/flow}) using a DLT-approved
 * template. PropertyHub generates and verifies the code itself; MSG91 only delivers it. Active in
 * every profile except {@code local} and {@code test}, and refuses to start without credentials.
 */
@Component
@Profile("!local & !test")
@Conditional(SmsMode.SentViaMsg91.class)
public class Msg91OtpSender implements OtpSender {

  private static final Logger log = LoggerFactory.getLogger(Msg91OtpSender.class);

  private final RestClient client;
  private final Msg91Properties props;

  @Autowired
  public Msg91OtpSender(RestClient.Builder builder, Msg91Properties props) {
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
  Msg91OtpSender(Msg91Properties props, RestClient.Builder builder) {
    requireSet(props.authKey(), "MSG91_AUTH_KEY");
    requireSet(props.otpTemplateId(), "MSG91_OTP_TEMPLATE_ID");
    requireSet(props.otpVariable(), "app.sms.msg91.otp-variable");
    this.props = props;
    this.client =
        builder.baseUrl(props.baseUrl()).defaultHeader("authkey", props.authKey()).build();
  }

  @Override
  public void send(String phone, String code, OtpPurpose purpose) {
    // MSG91 expects country code + number without '+', e.g. 919876543210.
    String mobile = phone.startsWith("+") ? phone.substring(1) : phone;
    Map<String, Object> body =
        Map.of(
            "template_id",
            props.otpTemplateId(),
            "short_url",
            "0",
            "recipients",
            List.of(Map.of("mobiles", mobile, props.otpVariable(), code)));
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
    } catch (RestClientException e) {
      log.error(
          "event=otp_sms_failed provider=msg91 phone={} purpose={} error={}",
          PhoneMasking.mask(phone),
          purpose,
          e.getMessage());
      throw new OtpDeliveryException();
    }
    if (response == null || !"success".equalsIgnoreCase(response.type())) {
      log.error(
          "event=otp_sms_rejected provider=msg91 phone={} purpose={} message={}",
          PhoneMasking.mask(phone),
          purpose,
          response == null ? null : response.message());
      throw new OtpDeliveryException();
    }
    log.info(
        "event=otp_sms_sent provider=msg91 phone={} purpose={}", PhoneMasking.mask(phone), purpose);
  }

  private static void requireSet(String value, String name) {
    if (!StringUtils.hasText(value)) {
      throw new IllegalStateException(name + " must be set to send OTP SMS through MSG91");
    }
  }

  record Msg91Response(String type, String message) {}
}
