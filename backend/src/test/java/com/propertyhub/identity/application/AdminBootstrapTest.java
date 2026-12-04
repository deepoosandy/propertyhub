package com.propertyhub.identity.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.propertyhub.identity.domain.Role;
import com.propertyhub.identity.domain.User;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class AdminBootstrapTest {

  private static final Instant NOW = Instant.parse("2026-12-04T10:00:00Z");

  @Test
  void listedPhoneGetsAdminAndModeratorOnceAndOthersNothing() {
    AdminBootstrap bootstrap = new AdminBootstrap(List.of(" +919800000001", "+919800000002 "));
    User admin = User.registerWithPhone("+919800000001", NOW);
    assertThat(bootstrap.apply(admin)).isTrue();
    assertThat(admin.getRoles()).containsExactlyInAnyOrder(Role.USER, Role.ADMIN, Role.MODERATOR);
    assertThat(bootstrap.apply(admin)).isFalse();
    assertThat(admin.getRoles()).hasSize(3);

    User other = User.registerWithPhone("+919800000003", NOW);
    assertThat(bootstrap.apply(other)).isFalse();
    assertThat(other.getRoles()).containsExactly(Role.USER);
  }

  @Test
  void emptyOrBlankConfigGrantsNothing() {
    User user = User.registerWithPhone("+919800000001", NOW);
    assertThat(new AdminBootstrap(List.of()).apply(user)).isFalse();
    assertThat(new AdminBootstrap(List.of("", " ")).apply(user)).isFalse();
    assertThat(new AdminBootstrap(null).apply(user)).isFalse();
    assertThat(user.getRoles()).containsExactly(Role.USER);
  }

  @Test
  void entriesMustMatchTheOtpLoginRuleAndInvalidOnesAreIgnored() {
    AdminBootstrap bootstrap =
        new AdminBootstrap(
            List.of("9800000001", "+91 9800000002", "+915800000003", "+919800000004"));
    for (String phone : List.of("+919800000001", "+919800000002", "+915800000003")) {
      User user = User.registerWithPhone(phone, NOW);
      assertThat(bootstrap.apply(user)).as(phone).isFalse();
    }
    assertThat(bootstrap.apply(User.registerWithPhone("+919800000004", NOW))).isTrue();
  }
}
