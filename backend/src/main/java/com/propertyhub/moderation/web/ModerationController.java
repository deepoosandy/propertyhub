package com.propertyhub.moderation.web;

import com.propertyhub.listing.api.ListingSummaryViews.PropertySummaryView;
import com.propertyhub.moderation.application.ModerationService;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.ApiPaths;
import com.propertyhub.shared.web.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Admin moderation endpoints (REQ-002): listing review queue/decisions, broker verification. */
@RestController
public class ModerationController {

  private static final String ULID = "^[0-9A-HJKMNP-TV-Z]{26}$";

  private final ModerationService moderation;

  public ModerationController(ModerationService moderation) {
    this.moderation = moderation;
  }

  @GetMapping(ApiPaths.BASE + "/admin/moderation/properties")
  public PageResponse<PropertySummaryView> queue(
      CurrentUser user,
      @RequestParam(required = false) String status,
      @RequestParam(required = false) String city,
      @RequestParam(defaultValue = "0") @Min(0) int page,
      @RequestParam(defaultValue = "" + PageResponse.DEFAULT_SIZE)
          @Min(1)
          @Max(PageResponse.MAX_SIZE)
          int size) {
    return moderation.queue(user, status, city, page, size);
  }

  /** 200 with an empty body (contract: "Applied"). */
  @PostMapping(ApiPaths.BASE + "/admin/moderation/properties/{publicId}/decision")
  public void decideListing(
      CurrentUser user,
      @PathVariable @Pattern(regexp = ULID) String publicId,
      @Valid @RequestBody ModerationDecisionBody body) {
    moderation.decideListing(user, publicId, body.toCommand());
  }

  /** {@code publicId} is the broker's user id. 200 with an empty body. */
  @PostMapping(ApiPaths.BASE + "/admin/brokers/{publicId}/verification")
  public void decideBroker(
      CurrentUser user,
      @PathVariable @Pattern(regexp = ULID) String publicId,
      @Valid @RequestBody ModerationDecisionBody body) {
    moderation.decideBroker(user, publicId, body.toCommand());
  }
}
