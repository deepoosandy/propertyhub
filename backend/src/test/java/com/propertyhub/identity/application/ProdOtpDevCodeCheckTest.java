package com.propertyhub.identity.application;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class ProdOtpDevCodeCheckTest {

  @Test
  void prodStartsWithoutDevCode() {
    assertThatCode(() -> ProdOtpDevCodeCheck.requireNoDevCode("")).doesNotThrowAnyException();
    assertThatCode(() -> ProdOtpDevCodeCheck.requireNoDevCode(null)).doesNotThrowAnyException();
  }

  @Test
  void prodRefusesToStartWithDevCode() {
    assertThatThrownBy(() -> ProdOtpDevCodeCheck.requireNoDevCode("123456"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("OTP_DEV_CODE");
  }
}
