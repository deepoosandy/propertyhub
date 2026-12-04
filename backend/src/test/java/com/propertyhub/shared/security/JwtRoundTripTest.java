package com.propertyhub.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.propertyhub.support.MutableClock;
import java.time.Duration;
import java.util.List;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidationException;

class JwtRoundTripTest {

  private final MutableClock clock = MutableClock.startingAt("2026-12-03T10:00:00Z");
  private final JwtProperties properties =
      new JwtProperties("test-only-secret-key-0123456789-abcdefgh", "propertyhub", null);
  private final SecurityConfig config = new SecurityConfig();
  private final SecretKey key = config.jwtSigningKey(properties);
  private final AccessTokenIssuer issuer =
      new AccessTokenIssuer(config.jwtEncoder(key), properties, clock);
  private final JwtDecoder decoder = config.jwtDecoder(key, properties, clock);

  @Test
  void issuedTokenCarriesSubjectRolesAnd15MinuteExpiry() {
    AccessTokenIssuer.AccessToken token = issuer.issue("01USER", List.of("USER", "BROKER"));

    assertThat(token.expiresInSeconds()).isEqualTo(900);
    Jwt jwt = decoder.decode(token.value());
    assertThat(jwt.getSubject()).isEqualTo("01USER");
    assertThat(jwt.getClaimAsStringList("roles")).containsExactly("USER", "BROKER");
    assertThat(jwt.getClaimAsString("iss")).isEqualTo("propertyhub");
  }

  @Test
  void expiredTokenIsRejected() {
    String token = issuer.issue("01USER", List.of("USER")).value();
    clock.advance(Duration.ofMinutes(17));
    assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtValidationException.class);
  }

  @Test
  void shortSecretFailsFast() {
    assertThatThrownBy(() -> new JwtProperties("too-short", null, null))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("JWT_SECRET");
  }
}
