package com.propertyhub.shared.security;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

/** Issues short-lived access JWTs: {@code sub} = user publicId, {@code roles} claim. */
@Component
public class AccessTokenIssuer {

  private final JwtEncoder encoder;
  private final JwtProperties properties;
  private final Clock clock;

  public AccessTokenIssuer(JwtEncoder encoder, JwtProperties properties, Clock clock) {
    this.encoder = encoder;
    this.properties = properties;
    this.clock = clock;
  }

  public AccessToken issue(String subject, Collection<String> roles) {
    Instant now = Instant.now(clock);
    JwtClaimsSet claims =
        JwtClaimsSet.builder()
            .issuer(properties.issuer())
            .subject(subject)
            .issuedAt(now)
            .expiresAt(now.plus(properties.accessTokenTtl()))
            .claim(SecurityConfig.ROLES_CLAIM, List.copyOf(roles))
            .build();
    JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
    String value = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    return new AccessToken(value, properties.accessTokenTtl().toSeconds());
  }

  public record AccessToken(String value, long expiresInSeconds) {}
}
