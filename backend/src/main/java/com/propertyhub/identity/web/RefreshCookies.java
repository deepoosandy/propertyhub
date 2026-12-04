package com.propertyhub.identity.web;

import com.propertyhub.identity.application.IdentityProperties;
import com.propertyhub.shared.config.CorsProperties;
import com.propertyhub.shared.web.ApiPaths;
import com.propertyhub.shared.web.ForbiddenException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * Web refresh token cookie (ADR-006): {@code HttpOnly; Secure; SameSite=Strict; Path=/api/v1/auth}.
 * The cookie is only honoured when the request {@code Origin} is allow-listed.
 */
@Component
public class RefreshCookies {

  public static final String PATH = ApiPaths.BASE + "/auth";
  public static final String ORIGIN_NOT_ALLOWED = "ORIGIN_NOT_ALLOWED";

  private final IdentityProperties.RefreshCookie settings;
  private final CorsProperties cors;

  public RefreshCookies(IdentityProperties properties, CorsProperties cors) {
    this.settings = properties.refreshCookie();
    this.cors = cors;
  }

  /** Raw token from the cookie, after checking the Origin; {@code null} if there is no cookie. */
  public String read(HttpServletRequest request) {
    Cookie[] cookies = request.getCookies();
    if (cookies == null) {
      return null;
    }
    for (Cookie cookie : cookies) {
      if (settings.name().equals(cookie.getName())
          && cookie.getValue() != null
          && !cookie.getValue().isBlank()) {
        requireAllowedOrigin(request);
        return cookie.getValue();
      }
    }
    return null;
  }

  public String issue(String rawToken, long maxAgeSeconds) {
    return base(rawToken).maxAge(Duration.ofSeconds(maxAgeSeconds)).build().toString();
  }

  public String clear() {
    return base("").maxAge(Duration.ZERO).build().toString();
  }

  public String headerName() {
    return HttpHeaders.SET_COOKIE;
  }

  private ResponseCookie.ResponseCookieBuilder base(String value) {
    return ResponseCookie.from(settings.name(), value)
        .httpOnly(true)
        .secure(settings.secure())
        .sameSite("Strict")
        .path(PATH);
  }

  private void requireAllowedOrigin(HttpServletRequest request) {
    if (!cors.isAllowed(request.getHeader(HttpHeaders.ORIGIN))) {
      throw new ForbiddenException(ORIGIN_NOT_ALLOWED, "Request origin is not allowed");
    }
  }
}
