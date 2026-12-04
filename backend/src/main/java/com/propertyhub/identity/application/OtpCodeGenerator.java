package com.propertyhub.identity.application;

import java.security.SecureRandom;
import org.springframework.stereotype.Component;

/** Six-digit numeric OTPs from a CSPRNG. */
@Component
public class OtpCodeGenerator {

  private final SecureRandom random = new SecureRandom();

  public String generate() {
    return String.format("%06d", random.nextInt(1_000_000));
  }
}
