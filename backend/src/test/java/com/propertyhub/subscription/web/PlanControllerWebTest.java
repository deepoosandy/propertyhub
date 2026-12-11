package com.propertyhub.subscription.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.subscription.application.PlanService;
import com.propertyhub.subscription.application.PlanViews.AdminPlanView;
import com.propertyhub.subscription.application.PlanViews.PlanView;
import com.propertyhub.subscription.application.PlanViews.SubscriptionView;
import com.propertyhub.subscription.application.PlanViews.UsageView;
import com.propertyhub.subscription.domain.PlanAudience;
import com.propertyhub.support.WebSecurityTestConfig;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(PlanController.class)
@Import(WebSecurityTestConfig.class)
@ActiveProfiles("test")
class PlanControllerWebTest {

  static final PlanView STARTER =
      new PlanView(
          "BROKER_STARTER",
          "BROKER",
          "PLAN",
          "Starter",
          0,
          30,
          0,
          0,
          5,
          1,
          50,
          true,
          false,
          false,
          0,
          false);
  static final PlanView PRO =
      new PlanView(
          "BROKER_PRO",
          "BROKER",
          "PLAN",
          "Pro",
          99_900,
          30,
          10,
          20,
          25,
          3,
          null,
          true,
          true,
          true,
          2,
          false);
  static final String UPDATE =
      """
      {"name":"Starter","pricePaise":0,"quarterlyDiscountPct":0,"yearlyDiscountPct":0,
       "maxActiveListings":5,"maxOperatingCities":1,"maxOpenLeads":50,"crmEnabled":true,
       "smsReminders":false,"dailySummarySms":false,"featuredPerMonth":0,"priorityReview":false,
       "isActive":true,"version":0}
      """;

  @Autowired private MockMvc mvc;
  @MockitoBean private PlanService plans;

  private static JwtRequestPostProcessor as(String role) {
    return jwt()
        .jwt(j -> j.subject("01USER"))
        .authorities(new SimpleGrantedAuthority("ROLE_" + role));
  }

  @Test
  void catalogueIsPublicAndOmitsUnlimitedLimits() throws Exception {
    when(plans.catalogue(PlanAudience.BROKER)).thenReturn(List.of(STARTER, PRO));
    mvc.perform(get("/api/v1/plans").param("audience", "BROKER"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].code").value("BROKER_STARTER"))
        .andExpect(jsonPath("$[0].maxOpenLeads").value(50))
        .andExpect(jsonPath("$[1].pricePaise").value(99_900))
        .andExpect(jsonPath("$[1].maxOpenLeads").doesNotExist())
        .andExpect(jsonPath("$[1].smsReminders").value(true));
  }

  @Test
  void unknownAudienceIsBadRequest() throws Exception {
    mvc.perform(get("/api/v1/plans").param("audience", "ALIEN")).andExpect(status().isBadRequest());
    verifyNoInteractions(plans);
  }

  @Test
  void mySubscriptionNeedsLogin() throws Exception {
    mvc.perform(get("/api/v1/me/subscription")).andExpect(status().isUnauthorized());
    when(plans.mySubscription(any()))
        .thenReturn(
            new SubscriptionView(
                STARTER,
                "ACTIVE",
                "FREE",
                null,
                new UsageView(2, 7, 1),
                new com.propertyhub.subscription.application.PlanViews.LastPaidView(
                    "BROKER_PRO", java.time.Instant.parse("2026-12-01T00:00:00Z"))));
    mvc.perform(get("/api/v1/me/subscription").with(as("BROKER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.plan.code").value("BROKER_STARTER"))
        .andExpect(jsonPath("$.status").value("ACTIVE"))
        .andExpect(jsonPath("$.source").value("FREE"))
        .andExpect(jsonPath("$.endsAt").doesNotExist())
        .andExpect(jsonPath("$.usage.activeListings").value(2))
        .andExpect(jsonPath("$.usage.openLeads").value(7))
        .andExpect(jsonPath("$.usage.featuredThisMonth").value(1))
        .andExpect(jsonPath("$.lastPaid.planCode").value("BROKER_PRO"))
        .andExpect(jsonPath("$.lastPaid.endedAt").exists());
  }

  @Test
  void anonymousCannotAdministerPlans() throws Exception {
    mvc.perform(get("/api/v1/admin/plans")).andExpect(status().isUnauthorized());
    mvc.perform(
            put("/api/v1/admin/plans/BROKER_STARTER")
                .contentType(MediaType.APPLICATION_JSON)
                .content(UPDATE))
        .andExpect(status().isUnauthorized());
    verifyNoInteractions(plans);
  }

  @ParameterizedTest
  @ValueSource(strings = {"USER", "BROKER", "MODERATOR"})
  void nonAdminsAreForbidden(String role) throws Exception {
    mvc.perform(get("/api/v1/admin/plans").with(as(role)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    mvc.perform(
            put("/api/v1/admin/plans/BROKER_STARTER")
                .with(as(role))
                .contentType(MediaType.APPLICATION_JSON)
                .content(UPDATE))
        .andExpect(status().isForbidden());
    verifyNoInteractions(plans);
  }

  @Test
  void adminListsAndEditsPlans() throws Exception {
    AdminPlanView admin = new AdminPlanView(STARTER, false, 40, 3);
    when(plans.adminList(any())).thenReturn(List.of(admin));
    mvc.perform(get("/api/v1/admin/plans").with(as("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].code").value("BROKER_STARTER"))
        .andExpect(jsonPath("$[0].isActive").value(false))
        .andExpect(jsonPath("$[0].sortOrder").value(40))
        .andExpect(jsonPath("$[0].version").value(3));

    when(plans.update(any(), eq("BROKER_STARTER"), any(), eq(0))).thenReturn(admin);
    mvc.perform(
            put("/api/v1/admin/plans/BROKER_STARTER")
                .with(as("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(UPDATE))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Starter"));
  }

  @Test
  void invalidEditIsRejectedBeforeTheService() throws Exception {
    mvc.perform(
            put("/api/v1/admin/plans/BROKER_STARTER")
                .with(as("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(UPDATE.replace("\"yearlyDiscountPct\":0", "\"yearlyDiscountPct\":91")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    verifyNoInteractions(plans);
  }
}
