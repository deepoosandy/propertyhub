package com.propertyhub.subscription.web;

import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.ApiException;
import com.propertyhub.shared.web.ApiPaths;
import com.propertyhub.subscription.application.CheckoutService;
import com.propertyhub.subscription.application.CheckoutService.CheckoutCommand;
import com.propertyhub.subscription.application.CheckoutService.Confirmation;
import com.propertyhub.subscription.application.FeaturedAllowanceService;
import com.propertyhub.subscription.application.PaymentWebhookService;
import com.propertyhub.subscription.application.PlanViews.CheckoutView;
import com.propertyhub.subscription.application.PlanViews.FeatureResultView;
import com.propertyhub.subscription.application.PlanViews.PaymentResultView;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Buying plans and add-ons, the Razorpay webhook and the broker featured allowance (REQ-005). */
@RestController
public class CheckoutController {

  private final CheckoutService checkout;
  private final PaymentWebhookService webhooks;
  private final FeaturedAllowanceService featured;

  public CheckoutController(
      CheckoutService checkout, PaymentWebhookService webhooks, FeaturedAllowanceService featured) {
    this.checkout = checkout;
    this.webhooks = webhooks;
    this.featured = featured;
  }

  /** Contract CheckoutRequest. */
  public record CheckoutBody(
      @NotBlank @Size(max = 40) String planCode,
      Integer billingMonths,
      @Size(max = 26) String propertyId) {}

  /** Contract CheckoutConfirmation. */
  public record ConfirmationBody(
      @NotBlank @Size(max = 64) String razorpayPaymentId,
      @NotBlank @Size(max = 64) String razorpayOrderId,
      @NotBlank @Size(max = 128) String razorpaySignature) {}

  @PostMapping(ApiPaths.BASE + "/subscriptions/checkout")
  @ResponseStatus(HttpStatus.CREATED)
  public CheckoutView checkout(CurrentUser user, @Valid @RequestBody CheckoutBody body) {
    return checkout.checkout(
        user,
        new CheckoutCommand(body.planCode().strip(), body.billingMonths(), body.propertyId()));
  }

  @PostMapping(ApiPaths.BASE + "/subscriptions/checkout/{paymentId}/confirm")
  public PaymentResultView confirm(
      CurrentUser user,
      @PathVariable @Size(max = 26) String paymentId,
      @Valid @RequestBody ConfirmationBody body) {
    return checkout.confirm(
        user,
        paymentId,
        new Confirmation(
            body.razorpayPaymentId(), body.razorpayOrderId(), body.razorpaySignature()));
  }

  @GetMapping(ApiPaths.BASE + "/subscriptions/payments/{paymentId}")
  public PaymentResultView payment(
      CurrentUser user, @PathVariable @Size(max = 26) String paymentId) {
    return checkout.payment(user, paymentId);
  }

  @PostMapping(ApiPaths.BASE + "/me/properties/{id}/feature")
  public FeatureResultView feature(CurrentUser user, @PathVariable @Size(max = 26) String id) {
    return featured.feature(user, id);
  }

  /** Razorpay events are a few KB; anything bigger is refused before it is read in full. */
  static final int WEBHOOK_MAX_BYTES = 64 * 1024;

  /** 413 for an oversized webhook body. */
  static final class WebhookTooLargeException extends ApiException {
    WebhookTooLargeException() {
      super(HttpStatus.PAYLOAD_TOO_LARGE, "PAYLOAD_TOO_LARGE", "Webhook body is too large");
    }
  }

  /** Public, authenticated by the HMAC signature over the raw body. */
  @PostMapping(ApiPaths.BASE + "/payments/webhook/{gateway}")
  public ResponseEntity<Void> webhook(
      @PathVariable @Size(max = 16) String gateway,
      @RequestHeader(name = "X-Razorpay-Signature", required = false) String signature,
      @RequestHeader(name = "X-Razorpay-Event-Id", required = false) String eventId,
      HttpServletRequest request)
      throws IOException {
    if (request.getContentLengthLong() > WEBHOOK_MAX_BYTES) {
      throw new WebhookTooLargeException();
    }
    byte[] body = request.getInputStream().readNBytes(WEBHOOK_MAX_BYTES + 1);
    if (body.length > WEBHOOK_MAX_BYTES) {
      throw new WebhookTooLargeException();
    }
    webhooks.handle(gateway, body, signature, eventId);
    return ResponseEntity.ok().build();
  }
}
