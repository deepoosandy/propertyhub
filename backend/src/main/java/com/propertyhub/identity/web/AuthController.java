package com.propertyhub.identity.web;

import com.propertyhub.identity.application.AuthResult;
import com.propertyhub.identity.application.AuthService;
import com.propertyhub.identity.application.OtpChallengeResult;
import com.propertyhub.identity.application.RefreshTokenService;
import com.propertyhub.identity.domain.ClientType;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.ApiPaths;
import com.propertyhub.shared.web.UnauthorizedException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(ApiPaths.BASE + "/auth")
public class AuthController {

  private final AuthService auth;
  private final RefreshCookies cookies;

  public AuthController(AuthService auth, RefreshCookies cookies) {
    this.auth = auth;
    this.cookies = cookies;
  }

  @PostMapping("/otp/request")
  public ResponseEntity<OtpChallengeResult> requestOtp(
      @Valid @RequestBody OtpRequestBody body, HttpServletRequest request) {
    OtpChallengeResult result =
        auth.requestOtp(body.phone(), body.purpose(), request.getRemoteAddr());
    return ResponseEntity.status(HttpStatus.ACCEPTED).body(result);
  }

  @PostMapping("/otp/verify")
  public ResponseEntity<AuthTokensResponse> verifyOtp(
      @Valid @RequestBody OtpVerifyBody body, HttpServletRequest request) {
    AuthResult result =
        auth.verifyOtp(
            body.challengeId(),
            body.code(),
            body.client(),
            request.getRemoteAddr(),
            request.getHeader(HttpHeaders.USER_AGENT));
    return tokens(result);
  }

  /** Mobile sends the refresh token in the body; web relies on the HttpOnly cookie. */
  @PostMapping("/refresh")
  public ResponseEntity<AuthTokensResponse> refresh(
      @Valid @RequestBody(required = false) RefreshRequestBody body, HttpServletRequest request) {
    String raw = rawToken(body, request);
    if (raw == null) {
      throw new UnauthorizedException(
          RefreshTokenService.REFRESH_TOKEN_INVALID, "Refresh token is missing");
    }
    AuthResult result =
        auth.refresh(raw, request.getRemoteAddr(), request.getHeader(HttpHeaders.USER_AGENT));
    return tokens(result);
  }

  @PostMapping("/logout")
  public ResponseEntity<Void> logout(
      CurrentUser user,
      @Valid @RequestBody(required = false) RefreshRequestBody body,
      HttpServletRequest request) {
    auth.logout(user.publicId(), rawToken(body, request));
    return ResponseEntity.noContent().header(cookies.headerName(), cookies.clear()).build();
  }

  private String rawToken(RefreshRequestBody body, HttpServletRequest request) {
    if (body != null && body.refreshToken() != null && !body.refreshToken().isBlank()) {
      return body.refreshToken();
    }
    return cookies.read(request);
  }

  private ResponseEntity<AuthTokensResponse> tokens(AuthResult result) {
    boolean web = result.client() == ClientType.WEB;
    AuthTokensResponse body =
        new AuthTokensResponse(
            result.accessToken(),
            result.accessTokenExpiresIn(),
            web ? null : result.refreshToken(),
            false,
            result.user());
    ResponseEntity.BodyBuilder response = ResponseEntity.ok().cacheControl(CacheControl.noStore());
    if (web) {
      response.header(
          cookies.headerName(),
          cookies.issue(result.refreshToken(), result.refreshTokenMaxAgeSeconds()));
    }
    return response.body(body);
  }
}
