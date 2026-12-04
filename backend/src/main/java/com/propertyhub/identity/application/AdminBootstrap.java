package com.propertyhub.identity.application;

import com.propertyhub.identity.domain.PhoneNumbers;
import com.propertyhub.identity.domain.Role;
import com.propertyhub.identity.domain.User;
import com.propertyhub.shared.util.PhoneMasking;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Bootstraps staff accounts without hardcoding: users whose phone is listed in {@code
 * app.identity.admin-phones} (env {@code ADMIN_PHONES}, comma-separated E.164) get ADMIN and
 * MODERATOR on OTP login. Idempotent; removing a phone from the list does not revoke roles.
 */
@Component
public class AdminBootstrap {

  private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

  private final Set<String> adminPhones;

  /**
   * Entries are trimmed and must match the OTP login rule ({@link PhoneNumbers}); invalid entries
   * are logged (masked) and ignored, since such a phone could never log in.
   */
  public AdminBootstrap(@Value("${app.identity.admin-phones:}") List<String> adminPhones) {
    Set<String> valid = new HashSet<>();
    if (adminPhones != null) {
      for (String entry : adminPhones) {
        String phone = entry == null ? "" : entry.strip();
        if (phone.isEmpty()) {
          continue;
        }
        if (PhoneNumbers.isValid(phone)) {
          valid.add(phone);
        } else {
          log.warn(
              "event=admin_phone_ignored reason=invalid_format phone={}", PhoneMasking.mask(phone));
        }
      }
    }
    this.adminPhones = Set.copyOf(valid);
  }

  /** Grants ADMIN + MODERATOR when the user's phone is configured; true if roles were added. */
  public boolean apply(User user) {
    if (user.getPhone() == null || !adminPhones.contains(user.getPhone())) {
      return false;
    }
    boolean added = false;
    for (Role role : List.of(Role.ADMIN, Role.MODERATOR)) {
      if (!user.getRoles().contains(role)) {
        user.grantRole(role);
        added = true;
      }
    }
    if (added) {
      log.info(
          "event=admin_bootstrap phone={} roles=ADMIN,MODERATOR",
          PhoneMasking.mask(user.getPhone()));
    }
    return added;
  }
}
