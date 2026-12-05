package com.propertyhub.identity.domain;

import java.util.Optional;
import java.util.regex.Pattern;

/** The one phone format accepted for login: Indian mobile in E.164 ({@code +91} + 10 digits). */
public final class PhoneNumbers {

  public static final String E164_INDIA_MOBILE = "^\\+91[6-9][0-9]{9}$";

  private static final Pattern PATTERN = Pattern.compile(E164_INDIA_MOBILE);

  private PhoneNumbers() {}

  public static boolean isValid(String phone) {
    return phone != null && PATTERN.matcher(phone).matches();
  }

  /**
   * E.164 form of an Indian mobile number typed in a common way ({@code +91 98765 41234}, {@code
   * 919876541234}, {@code 09876541234}, {@code 98765-41234}); empty when it is not one.
   */
  public static Optional<String> normalize(String raw) {
    if (raw == null) {
      return Optional.empty();
    }
    String digits = raw.strip().replaceAll("[\\s\\-().]", "");
    if (digits.startsWith("+")) {
      return isValid(digits) ? Optional.of(digits) : Optional.empty();
    }
    if (digits.length() == 11 && digits.startsWith("0")) {
      digits = digits.substring(1);
    }
    String candidate = digits.length() == 10 ? "+91" + digits : "+" + digits;
    return isValid(candidate) ? Optional.of(candidate) : Optional.empty();
  }
}
