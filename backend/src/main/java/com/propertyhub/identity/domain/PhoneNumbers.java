package com.propertyhub.identity.domain;

import java.util.regex.Pattern;

/** The one phone format accepted for login: Indian mobile in E.164 ({@code +91} + 10 digits). */
public final class PhoneNumbers {

  public static final String E164_INDIA_MOBILE = "^\\+91[6-9][0-9]{9}$";

  private static final Pattern PATTERN = Pattern.compile(E164_INDIA_MOBILE);

  private PhoneNumbers() {}

  public static boolean isValid(String phone) {
    return phone != null && PATTERN.matcher(phone).matches();
  }
}
