package com.propertyhub.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class PhoneNumbersTest {

  @ParameterizedTest
  @ValueSource(
      strings = {
        "+919876541234",
        "919876541234",
        "9876541234",
        "09876541234",
        "+91 98765 41234",
        "98765-41234",
        " (+91) 98765.41234 "
      })
  void normalisesCommonIndianMobileFormats(String raw) {
    assertThat(PhoneNumbers.normalize(raw)).contains("+919876541234");
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(
      strings = {"", "12345", "+9876541234", "5876541234", "+919876541", "+449876541234", "abc"})
  void rejectsOtherInput(String raw) {
    assertThat(PhoneNumbers.normalize(raw)).isEmpty();
  }
}
