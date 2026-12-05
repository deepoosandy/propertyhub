package com.propertyhub.crm.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.crm.application.EnquiryCommand;
import com.propertyhub.crm.application.EnquiryService;
import com.propertyhub.crm.application.EnquiryView;
import com.propertyhub.crm.domain.CrmErrors;
import com.propertyhub.crm.domain.EnquiryChannel;
import com.propertyhub.shared.web.PageResponse;
import com.propertyhub.shared.web.TooManyRequestsException;
import com.propertyhub.support.WebSecurityTestConfig;
import java.time.Instant;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@WebMvcTest(EnquiryController.class)
@Import(WebSecurityTestConfig.class)
@ActiveProfiles("test")
class EnquiryControllerWebTest {

  private static final String ID = "01JABCDEFGHJKMNPQRSTVWXYZ0";
  private static final String CREATE = "/api/v1/properties/" + ID + "/enquiries";
  private static final String RECEIVED = "/api/v1/me/enquiries/received";
  private static final String SENT = "/api/v1/me/enquiries/sent";

  @Autowired private MockMvc mvc;
  @MockitoBean private EnquiryService enquiries;

  private static JwtRequestPostProcessor user() {
    return jwt().jwt(j -> j.subject("01USER")).authorities(new SimpleGrantedAuthority("ROLE_USER"));
  }

  private static MockHttpServletRequestBuilder create(String body) {
    return post(CREATE).contentType(MediaType.APPLICATION_JSON).content(body);
  }

  private static EnquiryView view(String phone) {
    return new EnquiryView(
        "01JENQUIRY0000000000000000",
        null,
        "Ravi",
        phone,
        "Hi",
        "FORM",
        Instant.parse("2026-12-05T10:00:00Z"),
        phone == null ? null : "01JLEAD0000000000000000000");
  }

  @Test
  void anonymousMayCreateAnEnquiry() throws Exception {
    when(enquiries.create(isNull(), eq(ID), any(), any())).thenReturn(view(null));
    mvc.perform(
            create(
                "{\"name\":\"Ravi\",\"phone\":\"+919876541234\",\"otpChallengeId\":\"01JABCDEFGHJKMNPQRSTVWXYZ1\","
                    + "\"otpCode\":\"123456\",\"message\":\"Hi\",\"channel\":\"WHATSAPP_CLICK\"}"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.id").value("01JENQUIRY0000000000000000"))
        .andExpect(jsonPath("$.buyerPhone").doesNotExist())
        .andExpect(jsonPath("$.createdAt").value("2026-12-05T10:00:00Z"));
    verify(enquiries)
        .create(
            isNull(),
            eq(ID),
            eq(
                new EnquiryCommand(
                    "Ravi",
                    "+919876541234",
                    "01JABCDEFGHJKMNPQRSTVWXYZ1",
                    "123456",
                    "Hi",
                    EnquiryChannel.WHATSAPP_CLICK)),
            any());
  }

  @Test
  void bearerTokenIdentifiesTheBuyer() throws Exception {
    when(enquiries.create(eq("01USER"), eq(ID), any(), any())).thenReturn(view(null));
    mvc.perform(create("{}").with(user())).andExpect(status().isCreated());
    verify(enquiries)
        .create(
            eq("01USER"),
            eq(ID),
            eq(new EnquiryCommand(null, null, null, null, null, null)),
            any());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"message\":\"%s\"}",
        "{\"name\":\"%s\"}",
        "{\"otpCode\":\"12345\"}",
        "{\"otpChallengeId\":\"nope\"}",
        "{\"channel\":\"EMAIL\"}"
      })
  void invalidInputIsBadRequest(String template) throws Exception {
    String body = template.formatted("x".repeat(1001));
    mvc.perform(create(body)).andExpect(status().isBadRequest());
    verifyNoInteractions(enquiries);
  }

  @Test
  void invalidListingIdIsBadRequest() throws Exception {
    mvc.perform(
            post("/api/v1/properties/not-a-ulid/enquiries")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isBadRequest());
    verifyNoInteractions(enquiries);
  }

  @Test
  void tooSoonIs429WithRetryAfter() throws Exception {
    when(enquiries.create(any(), any(), any(), any()))
        .thenThrow(new TooManyRequestsException(CrmErrors.ENQUIRY_TOO_SOON, "x", 120));
    mvc.perform(create("{}").with(user()))
        .andExpect(status().isTooManyRequests())
        .andExpect(header().string("Retry-After", "120"))
        .andExpect(jsonPath("$.code").value(CrmErrors.ENQUIRY_TOO_SOON));
  }

  @ParameterizedTest
  @ValueSource(strings = {RECEIVED, SENT})
  void listsNeedAuthentication(String path) throws Exception {
    mvc.perform(get(path))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    verifyNoInteractions(enquiries);
  }

  @Test
  void receivedAndSentPageTheCallersEnquiries() throws Exception {
    when(enquiries.received("01USER", 1, 5))
        .thenReturn(new PageResponse<>(List.of(view("+919876541234")), 1, 5, 6, 2));
    mvc.perform(get(RECEIVED).param("page", "1").param("size", "5").with(user()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].buyerPhone").value("+919876541234"))
        .andExpect(jsonPath("$.items[0].leadId").value("01JLEAD0000000000000000000"))
        .andExpect(jsonPath("$.totalItems").value(6))
        .andExpect(jsonPath("$.totalPages").value(2));
    when(enquiries.sent("01USER", 0, 20))
        .thenReturn(new PageResponse<>(List.of(view(null)), 0, 20, 1, 1));
    mvc.perform(get(SENT).with(user()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].buyerPhone").doesNotExist())
        .andExpect(jsonPath("$.items[0].leadId").doesNotExist());
  }

  @ParameterizedTest
  @ValueSource(strings = {"size=0", "size=51", "page=-1"})
  void invalidPagingIsBadRequest(String query) throws Exception {
    mvc.perform(get(RECEIVED + "?" + query).with(user())).andExpect(status().isBadRequest());
    mvc.perform(get(SENT + "?" + query).with(user())).andExpect(status().isBadRequest());
    verify(enquiries, org.mockito.Mockito.never()).received(any(), anyInt(), anyInt());
  }
}
