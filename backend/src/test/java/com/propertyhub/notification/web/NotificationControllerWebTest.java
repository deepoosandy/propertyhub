package com.propertyhub.notification.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.notification.api.NotificationTarget;
import com.propertyhub.notification.application.NotificationService;
import com.propertyhub.notification.application.NotificationView;
import com.propertyhub.shared.web.NotFoundException;
import com.propertyhub.shared.web.PageResponse;
import com.propertyhub.support.WebSecurityTestConfig;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@WebMvcTest(NotificationController.class)
@Import(WebSecurityTestConfig.class)
@ActiveProfiles("test")
class NotificationControllerWebTest {

  private static final String ID = "01JABCDEFGHJKMNPQRSTVWXYZ0";
  private static final String LEAD_ID = "01JABCDEFGHJKMNPQRSTVWXYZ1";
  private static final String BASE = "/api/v1/me/notifications";

  @Autowired private MockMvc mvc;
  @MockitoBean private NotificationService notifications;

  private static JwtRequestPostProcessor user() {
    return jwt().jwt(j -> j.subject("01USER")).authorities(new SimpleGrantedAuthority("ROLE_USER"));
  }

  static Stream<MockHttpServletRequestBuilder> endpoints() {
    return Stream.of(
        get(BASE),
        get(BASE + "/unread-count"),
        post(BASE + "/" + ID + "/read"),
        post(BASE + "/read-all"));
  }

  @ParameterizedTest
  @MethodSource("endpoints")
  void anonymousIsUnauthorized(MockHttpServletRequestBuilder request) throws Exception {
    mvc.perform(request)
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    verifyNoInteractions(notifications);
  }

  @Test
  void listsWithContractShape() throws Exception {
    Instant at = Instant.parse("2026-12-05T10:00:00Z");
    when(notifications.inbox(any(), eq(true), eq(1), eq(5)))
        .thenReturn(
            new PageResponse<>(
                List.of(
                    new NotificationView(
                        ID,
                        "ENQUIRY_RECEIVED",
                        "New enquiry",
                        "Asha",
                        false,
                        at,
                        null,
                        NotificationTarget.lead(LEAD_ID))),
                1,
                5,
                6,
                2));
    mvc.perform(
            get(BASE)
                .param("unreadOnly", "true")
                .param("page", "1")
                .param("size", "5")
                .with(user()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].id").value(ID))
        .andExpect(jsonPath("$.items[0].type").value("ENQUIRY_RECEIVED"))
        .andExpect(jsonPath("$.items[0].title").value("New enquiry"))
        .andExpect(jsonPath("$.items[0].body").value("Asha"))
        .andExpect(jsonPath("$.items[0].read").value(false))
        .andExpect(jsonPath("$.items[0].createdAt").value("2026-12-05T10:00:00Z"))
        .andExpect(jsonPath("$.items[0].readAt").doesNotExist())
        .andExpect(jsonPath("$.items[0].target.type").value("LEAD"))
        .andExpect(jsonPath("$.items[0].target.publicId").value(LEAD_ID))
        .andExpect(jsonPath("$.totalItems").value(6))
        .andExpect(jsonPath("$.totalPages").value(2));
  }

  @Test
  void defaultsToAllItemsFirstPage() throws Exception {
    when(notifications.inbox(any(), eq(false), eq(0), eq(20)))
        .thenReturn(new PageResponse<>(List.of(), 0, 20, 0, 0));
    mvc.perform(get(BASE).with(user())).andExpect(status().isOk());
    verify(notifications).inbox(any(), eq(false), eq(0), eq(20));
  }

  @Test
  void unreadCount() throws Exception {
    when(notifications.unreadCount(any())).thenReturn(3L);
    mvc.perform(get(BASE + "/unread-count").with(user()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.count").value(3));
  }

  @Test
  void markReadAndReadAllReturnNoContent() throws Exception {
    mvc.perform(post(BASE + "/" + ID + "/read").with(user()))
        .andExpect(status().isNoContent())
        .andExpect(content().string(""));
    verify(notifications).markRead(any(), eq(ID));
    mvc.perform(post(BASE + "/read-all").with(user())).andExpect(status().isNoContent());
    verify(notifications).markAllRead(any());
  }

  @Test
  void othersItemIsNotFound() throws Exception {
    doThrow(new NotFoundException("NOTIFICATION_NOT_FOUND", "Notification not found"))
        .when(notifications)
        .markRead(any(), eq(ID));
    mvc.perform(post(BASE + "/" + ID + "/read").with(user()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOTIFICATION_NOT_FOUND"));
  }

  @Test
  void invalidInputIsBadRequest() throws Exception {
    mvc.perform(get(BASE).param("size", "51").with(user())).andExpect(status().isBadRequest());
    mvc.perform(get(BASE).param("size", "0").with(user())).andExpect(status().isBadRequest());
    mvc.perform(get(BASE).param("page", "-1").with(user())).andExpect(status().isBadRequest());
    mvc.perform(get(BASE).param("unreadOnly", "maybe").with(user()))
        .andExpect(status().isBadRequest());
    mvc.perform(post(BASE + "/not-a-ulid/read").with(user())).andExpect(status().isBadRequest());
    verifyNoInteractions(notifications);
  }
}
