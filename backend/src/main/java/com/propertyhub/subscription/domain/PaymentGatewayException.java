package com.propertyhub.subscription.domain;

import com.propertyhub.shared.web.ApiException;
import org.springframework.http.HttpStatus;

/** The payment gateway could not be reached or refused the call (502; nothing was stored). */
public class PaymentGatewayException extends ApiException {

  public PaymentGatewayException(String detail) {
    super(HttpStatus.BAD_GATEWAY, SubscriptionErrors.PAYMENT_GATEWAY_UNAVAILABLE, detail);
  }
}
