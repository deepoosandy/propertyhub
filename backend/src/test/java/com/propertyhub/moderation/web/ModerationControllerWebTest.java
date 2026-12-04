package com.propertyhub.moderation.web;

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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.listing.api.ModeratedListing;
import com.propertyhub.moderation.application.DecisionCommand;
import com.propertyhub.moderation.application.ModerationService;
import com.propertyhub.moderation.domain.ModerationActionType;
import com.propertyhub.shared.web.ConflictException;
import com.propertyhub.shared.web.PageResponse;
import com.propertyhub.support.WebSecurityTestConfig;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@WebMvcTest(ModerationController.class)
@Import(WebSecurityTestConfig.class)
@ActiveProfiles("test")
class ModerationControllerWebTest {

  private static final String ID = "01JABCDEFGHJKMNPQRSTVWXYZ0";
  private static final String QUEUE = "/api/v1/admin/moderation/properties";
  private static final String DECISION = QUEUE + "/" + ID + "/decision";
  private static final String BROKER = "/api/v1/admin/brokers/" + ID + "/verification";

  @Autowired private MockMvc mvc;
  @MockitoBean private ModerationService moderation;

  private static JwtRequestPostProcessor as(String... roles) {
    return jwt()
        .jwt(j -> j.subject("01STAFF"))
        .authorities(
            Stream.of(roles)
                .map(r -> new SimpleGrantedAuthority("ROLE_" + r))
                .toArray(GrantedAuthority[]::new));
  }

  private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder b, String body) {
    return b.contentType(MediaType.APPLICATION_JSON).content(body);
  }

  static Stream<MockHttpServletRequestBuilder> endpoints() {
    return Stream.of(
        get(QUEUE),
        json(post(DECISION), "{\"action\":\"APPROVE\"}"),
        json(post(BROKER), "{\"action\":\"VERIFY\"}"));
  }

  @ParameterizedTest
  @MethodSource("endpoints")
  void anonymousIsUnauthorized(MockHttpServletRequestBuilder request) throws Exception {
    mvc.perform(request)
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    verifyNoInteractions(moderation);
  }

  @ParameterizedTest
  @MethodSource("endpoints")
  void usersAndBrokersAreForbidden(MockHttpServletRequestBuilder request) throws Exception {
    mvc.perform(request.with(as("USER", "BROKER")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    verifyNoInteractions(moderation);
  }

  @ParameterizedTest
  @ValueSource(strings = {"MODERATOR", "ADMIN"})
  void staffSeesQueueAndDecides(String role) throws Exception {
    when(moderation.queue(any(), isNull(), eq("lucknow"), eq(0), eq(20)))
        .thenReturn(new PageResponse<>(List.of(), 0, 20, 0, 0));
    mvc.perform(get(QUEUE).param("city", "lucknow").with(as("USER", role)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isArray())
        .andExpect(jsonPath("$.totalItems").value(0));

    when(moderation.decideListing(any(), eq(ID), any()))
        .thenReturn(new ModeratedListing(1L, ID, "ACTIVE"));
    mvc.perform(
            json(
                    post(DECISION),
                    "{\"action\":\"REJECT\",\"reasonCode\":\"OTHER\",\"note\":\"n\",\"version\":4}")
                .with(as("USER", role)))
        .andExpect(status().isOk())
        .andExpect(content().string(""));
    verify(moderation)
        .decideListing(
            any(), eq(ID), eq(new DecisionCommand(ModerationActionType.REJECT, "OTHER", "n", 4)));
  }

  @Test
  void brokerVerificationIsAdminOnly() throws Exception {
    mvc.perform(json(post(BROKER), "{\"action\":\"VERIFY\"}").with(as("USER", "MODERATOR")))
        .andExpect(status().isForbidden());
    verifyNoInteractions(moderation);
    mvc.perform(json(post(BROKER), "{\"action\":\"VERIFY\"}").with(as("USER", "ADMIN")))
        .andExpect(status().isOk());
    verify(moderation)
        .decideBroker(
            any(), eq(ID), eq(new DecisionCommand(ModerationActionType.VERIFY, null, null, null)));
  }

  @Test
  void invalidInputIsBadRequest() throws Exception {
    mvc.perform(json(post(DECISION), "{}").with(as("ADMIN"))).andExpect(status().isBadRequest());
    mvc.perform(json(post(DECISION), "{\"action\":\"DELETE\"}").with(as("ADMIN")))
        .andExpect(status().isBadRequest());
    mvc.perform(
            json(post(DECISION), "{\"action\":\"APPROVE\",\"note\":\"" + "x".repeat(1001) + "\"}")
                .with(as("ADMIN")))
        .andExpect(status().isBadRequest());
    mvc.perform(
            json(post(QUEUE + "/not-a-ulid/decision"), "{\"action\":\"APPROVE\"}")
                .with(as("ADMIN")))
        .andExpect(status().isBadRequest());
    mvc.perform(json(post(DECISION), "{\"action\":\"APPROVE\",\"version\":-1}").with(as("ADMIN")))
        .andExpect(status().isBadRequest());
    mvc.perform(get(QUEUE).param("size", "51").with(as("ADMIN")))
        .andExpect(status().isBadRequest());
    verifyNoInteractions(moderation);
  }

  @Test
  void invalidTransitionIsConflict() throws Exception {
    when(moderation.decideListing(any(), eq(ID), any()))
        .thenThrow(new ConflictException("INVALID_STATUS_TRANSITION", "no"));
    mvc.perform(json(post(DECISION), "{\"action\":\"APPROVE\"}").with(as("MODERATOR")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));
  }

  @Test
  void pageSizeDefaultsAndStatusIsPassedThrough() throws Exception {
    when(moderation.queue(any(), eq("ACTIVE"), isNull(), eq(1), anyInt()))
        .thenReturn(new PageResponse<>(List.of(), 1, 20, 0, 0));
    mvc.perform(get(QUEUE).param("status", "ACTIVE").param("page", "1").with(as("MODERATOR")))
        .andExpect(status().isOk());
  }
}
