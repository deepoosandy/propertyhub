package com.propertyhub.identity.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.identity.application.AuthResult;
import com.propertyhub.identity.application.AuthService;
import com.propertyhub.identity.application.IdentityConfig;
import com.propertyhub.identity.application.OtpChallengeResult;
import com.propertyhub.identity.application.RefreshTokenService;
import com.propertyhub.identity.application.UserProfileView;
import com.propertyhub.identity.domain.ClientType;
import com.propertyhub.identity.domain.OtpPurpose;
import com.propertyhub.shared.web.TooManyRequestsException;
import com.propertyhub.shared.web.UnauthorizedException;
import com.propertyhub.support.WebSecurityTestConfig;
import jakarta.servlet.http.Cookie;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(AuthController.class)
@Import({WebSecurityTestConfig.class, IdentityConfig.class, RefreshCookies.class})
@ActiveProfiles("test")
class AuthControllerWebTest {

  private static final String BASE = "/api/v1/auth";
  private static final String ORIGIN = "http://localhost:5173";

  @Autowired private MockMvc mvc;
  @MockitoBean private AuthService auth;

  private static AuthResult result(ClientType client) {
    return new AuthResult(
        "access-jwt",
        900,
        "raw-refresh",
        2_592_000,
        client,
        new UserProfileView(
            "01USER", null, "+919876541234", null, List.of("USER"), null, "en", null, null));
  }

  @Test
  void otpRequestIsPublicAndReturns202() throws Exception {
    when(auth.requestOtp(eq("+919876541234"), eq(OtpPurpose.LOGIN), anyString()))
        .thenReturn(new OtpChallengeResult("01CHALLENGE", 300, 30));

    mvc.perform(
            post(BASE + "/otp/request")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"phone\":\"+919876541234\",\"purpose\":\"LOGIN\"}"))
        .andExpect(status().isAccepted())
        .andExpect(jsonPath("$.challengeId").value("01CHALLENGE"))
        .andExpect(jsonPath("$.expiresInSeconds").value(300))
        .andExpect(jsonPath("$.resendAfterSeconds").value(30))
        .andExpect(header().exists("X-Request-Id"));
  }

  @Test
  void invalidPhoneIsAProblemWithFieldErrors() throws Exception {
    mvc.perform(
            post(BASE + "/otp/request")
                .header("X-Request-Id", "req-12345678")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"phone\":\"9876541234\",\"purpose\":\"LOGIN\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.requestId").value("req-12345678"))
        .andExpect(jsonPath("$.errors[0].field").value("phone"))
        .andExpect(jsonPath("$.errors[0].code").value("PATTERN"));
    verifyNoInteractions(auth);
  }

  @Test
  void unknownPurposeIsMalformed() throws Exception {
    mvc.perform(
            post(BASE + "/otp/request")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"phone\":\"+919876541234\",\"purpose\":\"NOPE\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
  }

  @Test
  void rateLimitedRequestHasRetryAfter() throws Exception {
    when(auth.requestOtp(any(), any(), any()))
        .thenThrow(new TooManyRequestsException("RATE_LIMITED", "slow down", 42));

    mvc.perform(
            post(BASE + "/otp/request")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"phone\":\"+919876541234\",\"purpose\":\"LOGIN\"}"))
        .andExpect(status().isTooManyRequests())
        .andExpect(header().string("Retry-After", "42"))
        .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
  }

  @Test
  void webVerifySetsStrictHttpOnlyCookieAndOmitsTokenFromBody() throws Exception {
    when(auth.verifyOtp(eq("01CHALLENGE"), eq("123456"), isNull(), anyString(), any()))
        .thenReturn(result(ClientType.WEB));

    String setCookie =
        mvc.perform(
                post(BASE + "/otp/verify")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"challengeId\":\"01CHALLENGE\",\"code\":\"123456\"}"))
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(jsonPath("$.accessToken").value("access-jwt"))
            .andExpect(jsonPath("$.accessTokenExpiresIn").value(900))
            .andExpect(jsonPath("$.refreshToken").doesNotExist())
            .andExpect(jsonPath("$.otpRequired").value(false))
            .andExpect(jsonPath("$.user.id").value("01USER"))
            .andExpect(jsonPath("$.user.roles[0]").value("USER"))
            .andReturn()
            .getResponse()
            .getHeader("Set-Cookie");

    assertThat(setCookie)
        .startsWith("refresh_token=raw-refresh")
        .contains("Path=/api/v1/auth", "HttpOnly", "Secure", "SameSite=Strict", "Max-Age=2592000");
  }

  @Test
  void mobileVerifyReturnsRefreshTokenInBody() throws Exception {
    when(auth.verifyOtp(any(), any(), eq(ClientType.ANDROID), any(), any()))
        .thenReturn(result(ClientType.ANDROID));

    mvc.perform(
            post(BASE + "/otp/verify")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"challengeId\":\"01CHALLENGE\",\"code\":\"123456\",\"client\":\"ANDROID\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.refreshToken").value("raw-refresh"))
        .andExpect(header().doesNotExist("Set-Cookie"));
  }

  @Test
  void verifyRejectsNonNumericCode() throws Exception {
    mvc.perform(
            post(BASE + "/otp/verify")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"challengeId\":\"01CHALLENGE\",\"code\":\"12a456\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("code"));
  }

  @Test
  void mobileRefreshUsesBody() throws Exception {
    when(auth.refresh(eq("raw-old"), anyString(), any())).thenReturn(result(ClientType.IOS));

    mvc.perform(
            post(BASE + "/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"raw-old\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.refreshToken").value("raw-refresh"));
  }

  @Test
  void webRefreshUsesCookieFromAllowedOrigin() throws Exception {
    when(auth.refresh(eq("raw-cookie"), anyString(), any())).thenReturn(result(ClientType.WEB));

    mvc.perform(
            post(BASE + "/refresh")
                .header("Origin", ORIGIN)
                .cookie(new Cookie("refresh_token", "raw-cookie")))
        .andExpect(status().isOk())
        .andExpect(header().string("Set-Cookie", containsString("refresh_token=raw-refresh")))
        .andExpect(header().string("Access-Control-Allow-Origin", ORIGIN))
        .andExpect(jsonPath("$.refreshToken").doesNotExist());
  }

  @Test
  void cookieWithoutAllowedOriginIsRejected() throws Exception {
    mvc.perform(post(BASE + "/refresh").cookie(new Cookie("refresh_token", "raw-cookie")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(RefreshCookies.ORIGIN_NOT_ALLOWED));
    verifyNoInteractions(auth);
  }

  @Test
  void refreshWithoutTokenIsUnauthorized() throws Exception {
    mvc.perform(post(BASE + "/refresh"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value(RefreshTokenService.REFRESH_TOKEN_INVALID));
  }

  @Test
  void reusedRefreshTokenIsUnauthorized() throws Exception {
    when(auth.refresh(eq("raw-old"), anyString(), any()))
        .thenThrow(
            new UnauthorizedException(RefreshTokenService.REFRESH_TOKEN_REUSED, "already used"));

    mvc.perform(
            post(BASE + "/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"raw-old\"}"))
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("REFRESH_TOKEN_REUSED"));
  }

  @Test
  void logoutRequiresAuthentication() throws Exception {
    mvc.perform(post(BASE + "/logout"))
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    verifyNoInteractions(auth);
  }

  @Test
  void logoutRevokesAndClearsCookie() throws Exception {
    mvc.perform(
            post(BASE + "/logout")
                .with(jwt().jwt(j -> j.subject("01USER")))
                .header("Origin", ORIGIN)
                .cookie(new Cookie("refresh_token", "raw-cookie")))
        .andExpect(status().isNoContent())
        .andExpect(header().string("Set-Cookie", containsString("Max-Age=0")))
        .andExpect(header().string("Set-Cookie", not(containsString("raw-cookie"))));
    verify(auth).logout("01USER", "raw-cookie");
  }

  @Test
  void passwordLoginIsNotPublicYet() throws Exception {
    mvc.perform(
            post(BASE + "/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"a\",\"password\":\"b\"}"))
        .andExpect(status().isUnauthorized());
  }
}
