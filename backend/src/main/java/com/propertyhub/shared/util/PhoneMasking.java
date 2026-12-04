package com.propertyhub.shared.util;

/** Masks phone numbers for logs: {@code +919876541234 -> +91******1234}. */
public final class PhoneMasking {

  private PhoneMasking() {}

  public static String mask(String phone) {
    if (phone == null || phone.length() < 7) {
      return "***";
    }
    String prefix = phone.startsWith("+") ? phone.substring(0, 3) : "";
    String last4 = phone.substring(phone.length() - 4);
    int hidden = phone.length() - prefix.length() - 4;
    return prefix + "*".repeat(hidden) + last4;
  }
}
