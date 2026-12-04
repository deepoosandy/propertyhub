package com.propertyhub.shared.security;

import com.propertyhub.shared.web.Problems;
import com.propertyhub.shared.web.UnauthorizedException;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/** 401/403 from the security filter chain as Problem Details. */
@Component
public class ProblemSecurityHandlers {

  private final ObjectMapper objectMapper;

  public ProblemSecurityHandlers(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  public AuthenticationEntryPoint entryPoint() {
    return (request, response, ex) -> {
      String code =
          ex instanceof InvalidBearerTokenException
              ? "ACCESS_TOKEN_INVALID"
              : UnauthorizedException.UNAUTHORIZED;
      response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
      write(response, HttpStatus.UNAUTHORIZED, code, "Authentication required");
    };
  }

  public AccessDeniedHandler accessDeniedHandler() {
    return (request, response, ex) ->
        write(response, HttpStatus.FORBIDDEN, "FORBIDDEN", "Not allowed");
  }

  private void write(HttpServletResponse response, HttpStatus status, String code, String detail)
      throws IOException {
    response.setStatus(status.value());
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    objectMapper.writeValue(response.getOutputStream(), Problems.of(status, code, detail));
  }
}
