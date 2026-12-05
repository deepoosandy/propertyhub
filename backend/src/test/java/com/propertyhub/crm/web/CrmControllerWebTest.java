package com.propertyhub.crm.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.crm.application.CrmAccess;
import com.propertyhub.crm.application.CrmDashboardService;
import com.propertyhub.crm.application.FollowUpService;
import com.propertyhub.crm.application.LeadCommands;
import com.propertyhub.crm.application.LeadService;
import com.propertyhub.crm.application.SiteVisitService;
import com.propertyhub.crm.domain.LeadSearch;
import com.propertyhub.crm.domain.LeadSource;
import com.propertyhub.crm.domain.LeadStage;
import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.shared.web.NotFoundException;
import com.propertyhub.shared.web.PageResponse;
import com.propertyhub.subscription.api.CrmEntitlement;
import com.propertyhub.subscription.api.CrmEntitlement.Decision;
import com.propertyhub.subscription.api.EntitlementApi;
import com.propertyhub.support.WebSecurityTestConfig;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@WebMvcTest(CrmController.class)
@Import({WebSecurityTestConfig.class, CrmAccess.class})
@ActiveProfiles("test")
class CrmControllerWebTest {

  private static final String BASE = "/api/v1/crm";
  private static final String ID = "01JABCDEFGHJKMNPQRSTVWXYZ0";
  private static final long USER_ID = 9L;

  @Autowired private MockMvc mvc;
  @MockitoBean private IdentityApi identity;
  @MockitoBean private EntitlementApi entitlements;
  @MockitoBean private LeadService leads;
  @MockitoBean private FollowUpService followUps;
  @MockitoBean private SiteVisitService visits;
  @MockitoBean private CrmDashboardService dashboard;

  @BeforeEach
  void setUp() {
    when(identity.findActiveUserId("01USER")).thenReturn(Optional.of(USER_ID));
  }

  private static JwtRequestPostProcessor caller(String role) {
    return jwt().jwt(j -> j.subject("01USER")).authorities(new SimpleGrantedAuthority(role));
  }

  private void entitlement(Decision decision, String status) {
    when(entitlements.crmEntitlement(USER_ID)).thenReturn(new CrmEntitlement(decision, status));
  }

  private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder r, String body) {
    return r.contentType(MediaType.APPLICATION_JSON).content(body);
  }

  /** Every /crm endpoint with a valid request. */
  static Stream<MockHttpServletRequestBuilder> endpoints() {
    return Stream.of(
        get(BASE + "/leads"),
        json(
            post(BASE + "/leads"),
            "{\"contactName\":\"R\",\"contactPhone\":\"9876500001\",\"city\":\"lucknow\"}"),
        get(BASE + "/leads/" + ID),
        json(patch(BASE + "/leads/" + ID), "{\"stage\":\"CONTACTED\",\"version\":0}"),
        post(BASE + "/leads/" + ID + "/archive"),
        post(BASE + "/leads/" + ID + "/unarchive"),
        get(BASE + "/leads/" + ID + "/activities"),
        json(post(BASE + "/leads/" + ID + "/activities"), "{\"type\":\"CALL\"}"),
        json(post(BASE + "/leads/" + ID + "/follow-ups"), "{\"dueAt\":\"2030-01-01T10:00:00Z\"}"),
        json(patch(BASE + "/follow-ups/" + ID), "{\"status\":\"DONE\"}"),
        json(
            post(BASE + "/leads/" + ID + "/site-visits"),
            "{\"scheduledAt\":\"2030-01-01T10:00:00Z\"}"),
        get(BASE + "/site-visits?from=2030-01-01T00:00:00Z&to=2030-01-08T00:00:00Z"),
        json(patch(BASE + "/site-visits/" + ID), "{\"status\":\"NO_SHOW\"}"),
        get(BASE + "/dashboard"));
  }

  /** Endpoints addressing one lead. */
  static Stream<MockHttpServletRequestBuilder> leadEndpoints() {
    return Stream.of(
        get(BASE + "/leads/" + ID),
        json(patch(BASE + "/leads/" + ID), "{\"stage\":\"CONTACTED\",\"version\":0}"),
        post(BASE + "/leads/" + ID + "/archive"),
        get(BASE + "/leads/" + ID + "/activities"),
        json(post(BASE + "/leads/" + ID + "/activities"), "{\"type\":\"CALL\"}"),
        json(post(BASE + "/leads/" + ID + "/follow-ups"), "{\"dueAt\":\"2030-01-01T10:00:00Z\"}"),
        json(
            post(BASE + "/leads/" + ID + "/site-visits"),
            "{\"scheduledAt\":\"2030-01-01T10:00:00Z\"}"));
  }

  private void noServiceCalls() {
    verifyNoInteractions(leads, followUps, visits, dashboard);
  }

  @ParameterizedTest
  @MethodSource("endpoints")
  void anonymousIsUnauthorized(MockHttpServletRequestBuilder request) throws Exception {
    mvc.perform(request)
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    noServiceCalls();
  }

  @ParameterizedTest
  @MethodSource("endpoints")
  void nonBrokerIsForbidden(MockHttpServletRequestBuilder request) throws Exception {
    entitlement(Decision.NOT_BROKER, null);
    mvc.perform(request.with(caller("ROLE_USER")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CRM_ACCESS_DENIED"));
    noServiceCalls();
  }

  @ParameterizedTest
  @MethodSource("endpoints")
  void unverifiedBrokerIsForbiddenWithItsStatus(MockHttpServletRequestBuilder request)
      throws Exception {
    entitlement(Decision.BROKER_NOT_VERIFIED, "PENDING");
    mvc.perform(request.with(caller("ROLE_BROKER")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CRM_BROKER_NOT_VERIFIED"))
        .andExpect(jsonPath("$.verificationStatus").value("PENDING"));
    noServiceCalls();
  }

  @ParameterizedTest
  @MethodSource("leadEndpoints")
  void anotherBrokersLeadIsNotFound(MockHttpServletRequestBuilder request) throws Exception {
    entitlement(Decision.GRANTED, "VERIFIED");
    NotFoundException notFound = new NotFoundException("LEAD_NOT_FOUND", "Lead not found");
    when(leads.get(anyLong(), anyString())).thenThrow(notFound);
    when(leads.update(anyLong(), anyString(), any())).thenThrow(notFound);
    org.mockito.Mockito.doThrow(notFound).when(leads).archive(anyLong(), anyString());
    when(leads.activities(anyLong(), anyString(), anyInt(), anyInt())).thenThrow(notFound);
    when(leads.addActivity(anyLong(), anyString(), any(), any())).thenThrow(notFound);
    when(followUps.create(anyLong(), anyString(), any(), any())).thenThrow(notFound);
    when(visits.schedule(anyLong(), anyString(), any(), any(), any())).thenThrow(notFound);
    mvc.perform(request.with(caller("ROLE_BROKER")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("LEAD_NOT_FOUND"));
  }

  @Test
  void listPassesFiltersAndDefaults() throws Exception {
    entitlement(Decision.GRANTED, "VERIFIED");
    when(leads.list(eq(USER_ID), any())).thenReturn(new PageResponse<>(List.of(), 0, 20, 0, 0));
    mvc.perform(
            get(BASE + "/leads")
                .param("stage", "LOST")
                .param("source", "WALK_IN")
                .param("city", "lucknow")
                .param("q", "ravi")
                .param("followUpDue", "OVERDUE")
                .with(caller("ROLE_BROKER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalItems").value(0));
    ArgumentCaptor<LeadCommands.ListQuery> q =
        ArgumentCaptor.forClass(LeadCommands.ListQuery.class);
    verify(leads).list(eq(USER_ID), q.capture());
    org.assertj.core.api.Assertions.assertThat(q.getValue())
        .isEqualTo(
            new LeadCommands.ListQuery(
                LeadStage.LOST,
                LeadSource.WALK_IN,
                "lucknow",
                "ravi",
                LeadSearch.Due.OVERDUE,
                false,
                LeadSearch.Sort.NEXT_FOLLOW_UP,
                0,
                20));
  }

  @Test
  void invalidInputIsRejectedBeforeTheService() throws Exception {
    entitlement(Decision.GRANTED, "VERIFIED");
    mvc.perform(get(BASE + "/leads").param("size", "51").with(caller("ROLE_BROKER")))
        .andExpect(status().isBadRequest());
    mvc.perform(
            json(patch(BASE + "/leads/" + ID), "{\"stage\":\"WON\"}").with(caller("ROLE_BROKER")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    mvc.perform(
            json(patch(BASE + "/site-visits/" + ID), "{\"feedbackRating\":6}")
                .with(caller("ROLE_BROKER")))
        .andExpect(status().isBadRequest());
    mvc.perform(get(BASE + "/leads/not-a-ulid").with(caller("ROLE_BROKER")))
        .andExpect(status().isBadRequest());
    for (String body :
        new String[] {
          // ENQUIRY leads only come from enquiries
          "{\"contactName\":\"A\",\"contactPhone\":\"9800000001\",\"city\":\"lucknow\","
              + "\"source\":\"ENQUIRY\"}",
          // null list items
          "{\"contactName\":\"A\",\"contactPhone\":\"9800000001\",\"city\":\"lucknow\","
              + "\"interestedPropertyIds\":[null]}",
          "{\"contactName\":\"A\",\"contactPhone\":\"9800000001\",\"city\":\"lucknow\","
              + "\"requirement\":{\"propertyTypes\":[null]}}"
        }) {
      mvc.perform(json(post(BASE + "/leads"), body).with(caller("ROLE_BROKER")))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }
    mvc.perform(
            json(patch(BASE + "/leads/" + ID), "{\"contactName\":\"   \",\"version\":1}")
                .with(caller("ROLE_BROKER")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    noServiceCalls();
  }
}
