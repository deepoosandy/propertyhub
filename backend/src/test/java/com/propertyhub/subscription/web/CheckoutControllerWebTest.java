package com.propertyhub.subscription.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.shared.web.BadRequestException;
import com.propertyhub.subscription.application.CheckoutService;
import com.propertyhub.subscription.application.CheckoutService.CheckoutCommand;
import com.propertyhub.subscription.application.FeaturedAllowanceService;
import com.propertyhub.subscription.application.PaymentWebhookService;
import com.propertyhub.subscription.application.PlanViews.CheckoutView;
import com.propertyhub.subscription.application.PlanViews.FeatureResultView;
import com.propertyhub.support.WebSecurityTestConfig;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(CheckoutController.class)
@Import(WebSecurityTestConfig.class)
@ActiveProfiles("test")
class CheckoutControllerWebTest {

  @Autowired private MockMvc mvc;
  @MockitoBean private CheckoutService checkout;
  @MockitoBean private PaymentWebhookService webhooks;
  @MockitoBean private FeaturedAllowanceService featured;

  private static JwtRequestPostProcessor as(String role) {
    return jwt()
        .jwt(j -> j.subject("01USER"))
        .authorities(new SimpleGrantedAuthority("ROLE_" + role));
  }

  @Test
  void checkoutConfirmAndFeatureNeedLogin() throws Exception {
    mvc.perform(
            post("/api/v1/subscriptions/checkout")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}"))
        .andExpect(status().isUnauthorized());
    mvc.perform(
            post("/api/v1/subscriptions/checkout/01PAY/confirm")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"razorpayPaymentId\":\"p\",\"razorpayOrderId\":\"o\",\"razorpaySignature\":\"s\"}"))
        .andExpect(status().isUnauthorized());
    mvc.perform(post("/api/v1/me/properties/01P/feature")).andExpect(status().isUnauthorized());
    verifyNoInteractions(checkout, featured);
  }

  @Test
  void checkoutReturnsCreatedWithTheOrder() throws Exception {
    when(checkout.checkout(any(), eq(new CheckoutCommand("BROKER_PRO", 3, null))))
        .thenReturn(
            new CheckoutView(
                "PAYMENT_REQUIRED",
                "BROKER_PRO",
                3,
                269_700,
                0,
                0,
                "INR",
                "01PAY",
                "RAZORPAY",
                "order_1",
                "rzp_test_key"));
    mvc.perform(
            post("/api/v1/subscriptions/checkout")
                .with(as("BROKER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"planCode\":\"BROKER_PRO\",\"billingMonths\":3}"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.result").value("PAYMENT_REQUIRED"))
        .andExpect(jsonPath("$.amountPaise").value(269_700))
        .andExpect(jsonPath("$.gatewayOrderId").value("order_1"))
        .andExpect(jsonPath("$.propertyId").doesNotExist());
  }

  @Test
  void invalidBodiesAreRejectedBeforeTheService() throws Exception {
    mvc.perform(
            post("/api/v1/subscriptions/checkout")
                .with(as("USER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"billingMonths\":1}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    mvc.perform(
            post("/api/v1/subscriptions/checkout/01PAY/confirm")
                .with(as("USER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"razorpayPaymentId\":\"p\",\"razorpayOrderId\":\"o\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    verifyNoInteractions(checkout);
  }

  @Test
  void paymentPollNeedsLoginAndReturnsThePaymentResult() throws Exception {
    mvc.perform(get("/api/v1/subscriptions/payments/01PAY")).andExpect(status().isUnauthorized());
    verifyNoInteractions(checkout);
    when(checkout.payment(any(), eq("01PAY")))
        .thenReturn(
            new com.propertyhub.subscription.application.PlanViews.PaymentResultView(
                "01PAY", "PAID", "BROKER_PRO", null));
    mvc.perform(get("/api/v1/subscriptions/payments/01PAY").with(as("USER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.paymentId").value("01PAY"))
        .andExpect(jsonPath("$.paymentStatus").value("PAID"))
        .andExpect(jsonPath("$.planCode").value("BROKER_PRO"));
    mvc.perform(get("/api/v1/subscriptions/payments/" + "X".repeat(27)).with(as("USER")))
        .andExpect(status().isBadRequest());
  }

  @Test
  void featureUsesTheAllowance() throws Exception {
    when(featured.feature(any(), eq("01P")))
        .thenReturn(new FeatureResultView("01P", Instant.parse("2026-12-21T10:00:00Z"), 1, 2));
    mvc.perform(post("/api/v1/me/properties/01P/feature").with(as("BROKER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.propertyId").value("01P"))
        .andExpect(jsonPath("$.usedThisMonth").value(1))
        .andExpect(jsonPath("$.featuredPerMonth").value(2));
  }

  @Test
  void webhookIsPublicAndPassesTheRawBodyAndHeaders() throws Exception {
    String body = "{\"event\":\"payment.captured\"}";
    mvc.perform(
            post("/api/v1/payments/webhook/razorpay")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Razorpay-Signature", "sig")
                .header("X-Razorpay-Event-Id", "evt_1")
                .content(body))
        .andExpect(status().isOk());
    verify(webhooks).handle("razorpay", body.getBytes(), "sig", "evt_1");
  }

  @Test
  void badWebhookSignatureIsBadRequest() throws Exception {
    doThrow(new BadRequestException("WEBHOOK_SIGNATURE_INVALID", "bad"))
        .when(webhooks)
        .handle(eq("razorpay"), any(), any(), any());
    mvc.perform(
            post("/api/v1/payments/webhook/razorpay")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("WEBHOOK_SIGNATURE_INVALID"));
  }

  @Test
  void oversizedWebhookBodyIsRefusedUnread() throws Exception {
    mvc.perform(
            post("/api/v1/payments/webhook/razorpay")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Razorpay-Signature", "sig")
                .content(new byte[64 * 1024 + 1]))
        .andExpect(status().isPayloadTooLarge())
        .andExpect(jsonPath("$.code").value("PAYLOAD_TOO_LARGE"));
    verifyNoInteractions(webhooks);
  }

  @Test
  void rateLimitedCheckoutIs429() throws Exception {
    when(checkout.checkout(any(), any()))
        .thenThrow(
            new com.propertyhub.shared.web.TooManyRequestsException("RATE_LIMITED", "slow", 60));
    mvc.perform(
            post("/api/v1/subscriptions/checkout")
                .with(as("USER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}"))
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
  }
}
