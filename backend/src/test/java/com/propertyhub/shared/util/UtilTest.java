package com.propertyhub.shared.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class UtilTest {

  @Test
  void ulidsAreValidUniqueAndTimeOrdered() {
    Set<String> seen = new HashSet<>();
    for (int i = 0; i < 1000; i++) {
      String ulid = Ulid.generate();
      assertThat(Ulid.isValid(ulid)).isTrue();
      seen.add(ulid);
    }
    assertThat(seen).hasSize(1000);
    assertThat(Ulid.generate(1_000L).substring(0, 10))
        .isLessThan(Ulid.generate(2_000L).substring(0, 10));
    assertThat(Ulid.isValid("not-a-ulid")).isFalse();
  }

  @Test
  void masksPhones() {
    assertThat(PhoneMasking.mask("+919876541234")).isEqualTo("+91******1234");
    assertThat(PhoneMasking.mask(null)).isEqualTo("***");
  }

  @Test
  void hashesAndComparesInConstantTime() {
    String hash = Hashing.sha256Hex("abc");
    assertThat(hash).isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    assertThat(Hashing.matches(hash, Hashing.sha256Hex("abc"))).isTrue();
    assertThat(Hashing.matches(hash, Hashing.sha256Hex("abd"))).isFalse();
    assertThat(Hashing.matches(null, hash)).isFalse();
  }
}
