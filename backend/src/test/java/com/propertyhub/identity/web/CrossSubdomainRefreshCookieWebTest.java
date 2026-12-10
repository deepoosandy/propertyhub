package com.propertyhub.identity.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.identity.application.AuthResult;
import com.propertyhub.identity.application.AuthService;
import com.propertyhub.identity.application.IdentityConfig;
import com.propertyhub.identity.application.UserProfileView;
import com.propertyhub.identity.domain.ClientType;
import com.propertyhub.support.WebSecurityTestConfig;
import jakarta.servlet.http.Cookie;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Web on https://example.in (Cloudflare Pages), API on https://api.example.in (deploy.md): the two
 * origins are same-site, so the host-only {@code SameSite=Strict} refresh cookie set by the API is
 * sent on credentialed fetches from either web origin.
 */
@WebMvcTest(AuthController.class)
@Import({WebSecurityTestConfig.class, IdentityConfig.class, RefreshCookies.class})
@ActiveProfiles("test")
@TestPropertySource(
    properties = "app.cors.allowed-origins=https://example.in,https://www.example.in")
class CrossSubdomainRefreshCookieWebTest {

  private static final String REFRESH = "/api/v1/auth/refresh";

  @Autowired private MockMvc mvc;
  @MockitoBean private AuthService auth;

  @Test
  void preflightFromBothWebOriginsAllowsCredentials() throws Exception {
    for (String origin : List.of("https://example.in", "https://www.example.in")) {
      mvc.perform(
              options(REFRESH)
                  .header("Origin", origin)
                  .header("Access-Control-Request-Method", "POST")
                  .header("Access-Control-Request-Headers", "content-type"))
          .andExpect(status().isOk())
          .andExpect(header().string("Access-Control-Allow-Origin", origin))
          .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
    }
  }

  @Test
  void refreshFromWebOriginRotatesHostOnlyStrictSecureCookie() throws Exception {
    when(auth.refresh(eq("raw-cookie"), anyString(), any()))
        .thenReturn(
            new AuthResult(
                "access-jwt",
                900,
                "raw-refresh",
                2_592_000,
                ClientType.WEB,
                new UserProfileView(
                    "01USER",
                    null,
                    "+919876541234",
                    null,
                    List.of("USER"),
                    null,
                    "en",
                    null,
                    null)));

    String setCookie =
        mvc.perform(
                post(REFRESH)
                    .header("Origin", "https://www.example.in")
                    .cookie(new Cookie("refresh_token", "raw-cookie")))
            .andExpect(status().isOk())
            .andExpect(header().string("Access-Control-Allow-Origin", "https://www.example.in"))
            .andExpect(header().string("Access-Control-Allow-Credentials", "true"))
            .andReturn()
            .getResponse()
            .getHeader("Set-Cookie");

    // No Domain attribute: the cookie stays on the API host, which is the only one that reads it.
    assertThat(setCookie)
        .contains("HttpOnly", "Secure", "SameSite=Strict", "Path=/api/v1/auth")
        .doesNotContainIgnoringCase("Domain=");
  }

  @Test
  void cookieFromAnotherSiteIsRejected() throws Exception {
    mvc.perform(
            post(REFRESH)
                .header("Origin", "https://propertyhub.pages.dev")
                .cookie(new Cookie("refresh_token", "raw-cookie")))
        .andExpect(status().isForbidden());
    // Rejected by the CORS filter already (403), before the refresh cookie is read.
    verifyNoInteractions(auth);
  }
}
