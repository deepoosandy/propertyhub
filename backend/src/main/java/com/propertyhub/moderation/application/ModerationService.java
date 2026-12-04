package com.propertyhub.moderation.application;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.listing.api.ListingDecision;
import com.propertyhub.listing.api.ListingDecisionType;
import com.propertyhub.listing.api.ListingModerationApi;
import com.propertyhub.listing.api.ListingSummaryViews.PropertySummaryView;
import com.propertyhub.listing.api.ModeratedListing;
import com.propertyhub.moderation.domain.ModerationAction;
import com.propertyhub.moderation.domain.ModerationActionRepository;
import com.propertyhub.moderation.domain.ModerationActionType;
import com.propertyhub.moderation.domain.ModerationErrors;
import com.propertyhub.moderation.domain.TargetType;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.BadRequestException;
import com.propertyhub.shared.web.ForbiddenException;
import com.propertyhub.shared.web.PageResponse;
import com.propertyhub.shared.web.UnauthorizedException;
import java.time.Clock;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Moderator/admin decisions (REQ-002): the target module applies its own state change through its
 * {@code api}; the audit row is written in the same transaction.
 */
@Service
@Transactional
public class ModerationService {

  static final String MODERATOR = "MODERATOR";
  static final String ADMIN = "ADMIN";

  private final ListingModerationApi listings;
  private final IdentityApi identity;
  private final ModerationActionRepository actions;
  private final Set<String> reasonCodes;
  private final Clock clock;

  public ModerationService(
      ListingModerationApi listings,
      IdentityApi identity,
      ModerationActionRepository actions,
      ModerationProperties settings,
      Clock clock) {
    this.listings = listings;
    this.identity = identity;
    this.actions = actions;
    this.reasonCodes = Set.copyOf(settings.rejectionReasons());
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  public PageResponse<PropertySummaryView> queue(
      CurrentUser caller, String status, String citySlug, int page, int size) {
    requireAnyRole(caller, MODERATOR, ADMIN);
    return listings.reviewQueue(status, citySlug, page, size);
  }

  /** APPROVE, REJECT, SUSPEND or REINSTATE a listing; VERIFY is for broker profiles only. */
  public ModeratedListing decideListing(
      CurrentUser caller, String propertyPublicId, DecisionCommand decision) {
    requireAnyRole(caller, MODERATOR, ADMIN);
    Long moderatorId = moderatorId(caller);
    String reason = blankToNull(decision.reasonCode());
    String note = blankToNull(decision.note());
    ModerationActionType action = decision.action();
    if (action == ModerationActionType.VERIFY) {
      throw new BadRequestException(
          ModerationErrors.ACTION_NOT_APPLICABLE,
          "VERIFY applies to broker profiles, not listings");
    }
    if (reason != null
        || action == ModerationActionType.REJECT
        || action == ModerationActionType.SUSPEND) {
      requireListedReason(reason);
    }
    ListingDecisionType type = ListingDecisionType.valueOf(action.name());
    ModeratedListing result =
        listings.decide(
            new ListingDecision(
                propertyPublicId, moderatorId, type, reason, note, decision.version()));
    audit(TargetType.PROPERTY, result.id(), moderatorId, decision.action(), reason, note);
    return result;
  }

  /** Admin only: VERIFY or REJECT (reason required) a broker profile. */
  public void decideBroker(CurrentUser caller, String userPublicId, DecisionCommand decision) {
    requireAnyRole(caller, ADMIN);
    Long moderatorId = moderatorId(caller);
    if (caller.publicId().equals(userPublicId)) {
      throw new ForbiddenException(
          ModerationErrors.SELF_MODERATION_NOT_ALLOWED,
          "Another admin must verify your own broker profile");
    }
    String reason = blankToNull(decision.reasonCode());
    String note = blankToNull(decision.note());
    boolean verify =
        switch (decision.action()) {
          case VERIFY -> true;
          case REJECT -> {
            if (reason == null) {
              throw reasonRequired();
            }
            yield false;
          }
          default ->
              throw new BadRequestException(
                  ModerationErrors.ACTION_NOT_APPLICABLE,
                  decision.action() + " does not apply to broker profiles; use VERIFY or REJECT");
        };
    Long profileId = identity.decideBrokerVerification(userPublicId, verify, clock.instant());
    audit(TargetType.BROKER_PROFILE, profileId, moderatorId, decision.action(), reason, note);
  }

  /** Reason codes of listing REJECT/SUSPEND must be one of the configured codes. */
  String requireListedReason(String reason) {
    if (reason == null) {
      throw reasonRequired();
    }
    if (!reasonCodes.contains(reason)) {
      throw new BadRequestException(
          ModerationErrors.INVALID_REASON_CODE, "Unknown reasonCode " + reason);
    }
    return reason;
  }

  private void audit(
      TargetType type,
      Long targetId,
      Long moderatorId,
      ModerationActionType action,
      String reason,
      String note) {
    actions.save(
        ModerationAction.record(
            type, targetId, moderatorId, action, reason, note, clock.instant()));
  }

  private Long moderatorId(CurrentUser caller) {
    return identity
        .findActiveUserId(caller.publicId())
        .orElseThrow(() -> new UnauthorizedException("UNAUTHORIZED", "Authentication required"));
  }

  private static void requireAnyRole(CurrentUser caller, String... roles) {
    for (String role : roles) {
      if (caller.hasRole(role)) {
        return;
      }
    }
    throw new ForbiddenException("FORBIDDEN", "Not allowed");
  }

  private static BadRequestException reasonRequired() {
    return new BadRequestException(
        ModerationErrors.REASON_CODE_REQUIRED, "reasonCode is required for this action");
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.strip();
  }
}
