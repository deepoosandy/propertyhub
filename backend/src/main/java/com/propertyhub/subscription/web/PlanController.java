package com.propertyhub.subscription.web;

import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.ApiPaths;
import com.propertyhub.subscription.application.PlanService;
import com.propertyhub.subscription.application.PlanViews.AdminPlanView;
import com.propertyhub.subscription.application.PlanViews.PlanView;
import com.propertyhub.subscription.application.PlanViews.SubscriptionView;
import com.propertyhub.subscription.domain.PlanAudience;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Plans and the caller's effective plan (REQ-005); plan administration for ADMIN. */
@RestController
public class PlanController {

  private final PlanService plans;

  public PlanController(PlanService plans) {
    this.plans = plans;
  }

  @GetMapping(ApiPaths.BASE + "/plans")
  public List<PlanView> catalogue(@RequestParam(required = false) PlanAudience audience) {
    return plans.catalogue(audience);
  }

  @GetMapping(ApiPaths.BASE + "/me/subscription")
  public SubscriptionView mySubscription(CurrentUser user) {
    return plans.mySubscription(user);
  }

  @GetMapping(ApiPaths.BASE + "/admin/plans")
  public List<AdminPlanView> adminList(CurrentUser user) {
    return plans.adminList(user);
  }

  @PutMapping(ApiPaths.BASE + "/admin/plans/{code}")
  public AdminPlanView update(
      CurrentUser user,
      @PathVariable @Size(max = 40) String code,
      @Valid @RequestBody PlanUpdateBody body) {
    return plans.update(user, code, body.toTerms(), body.version());
  }
}
