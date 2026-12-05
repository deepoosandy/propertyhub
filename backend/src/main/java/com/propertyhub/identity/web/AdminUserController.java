package com.propertyhub.identity.web;

import com.propertyhub.identity.application.AdminUserQuery;
import com.propertyhub.identity.application.AdminUserService;
import com.propertyhub.identity.application.AdminUserView;
import com.propertyhub.identity.domain.Role;
import com.propertyhub.identity.domain.VerificationStatus;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.ApiPaths;
import com.propertyhub.shared.web.PageResponse;
import com.propertyhub.shared.web.ValidationFailedException;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Staff user search (MODERATOR / ADMIN): URL rule in {@link IdentitySecurityRules}. */
@RestController
public class AdminUserController {

  /** Deepest offset (page * size) served, as for property search. */
  static final long MAX_RESULT_WINDOW = 10_000;

  private final AdminUserService adminUsers;

  public AdminUserController(AdminUserService adminUsers) {
    this.adminUsers = adminUsers;
  }

  @GetMapping(ApiPaths.BASE + "/admin/users")
  public PageResponse<AdminUserView> search(
      CurrentUser user,
      @RequestParam(required = false) @Size(min = 3, max = 100) String q,
      @RequestParam(required = false) Role role,
      @RequestParam(required = false) VerificationStatus brokerVerification,
      @RequestParam(defaultValue = "0") @Min(0) int page,
      @RequestParam(defaultValue = "" + PageResponse.DEFAULT_SIZE)
          @Min(1)
          @Max(PageResponse.MAX_SIZE)
          int size) {
    if ((long) page * size > MAX_RESULT_WINDOW) {
      throw new ValidationFailedException(
          "page",
          "MAX_RESULT_WINDOW",
          "page * size must not exceed " + MAX_RESULT_WINDOW + "; narrow the filters instead");
    }
    return adminUsers.search(user, new AdminUserQuery(q, role, brokerVerification), page, size);
  }
}
