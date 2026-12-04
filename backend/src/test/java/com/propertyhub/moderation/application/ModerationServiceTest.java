package com.propertyhub.moderation.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.listing.api.ListingDecision;
import com.propertyhub.listing.api.ListingDecisionType;
import com.propertyhub.listing.api.ListingModerationApi;
import com.propertyhub.listing.api.ModeratedListing;
import com.propertyhub.moderation.domain.ModerationAction;
import com.propertyhub.moderation.domain.ModerationActionRepository;
import com.propertyhub.moderation.domain.ModerationActionType;
import com.propertyhub.moderation.domain.TargetType;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;

class ModerationServiceTest {

  private static final String LISTING = "01JLISTING00000000000000000";
  private static final String BROKER = "01JBROKER000000000000000000";
  private static final CurrentUser MODERATOR =
      new CurrentUser("01MOD", Set.of("USER", "MODERATOR"));
  private static final CurrentUser ADMIN = new CurrentUser("01ADMIN", Set.of("USER", "ADMIN"));
  private static final CurrentUser USER = new CurrentUser("01USER", Set.of("USER", "BROKER"));

  private final ListingModerationApi listings = mock(ListingModerationApi.class);
  private final IdentityApi identity = mock(IdentityApi.class);
  private final ModerationActionRepository actions = mock(ModerationActionRepository.class);
  private final Clock clock = Clock.fixed(Instant.parse("2026-12-04T10:00:00Z"), ZoneOffset.UTC);
  private final ModerationService service =
      new ModerationService(
          listings,
          identity,
          actions,
          new ModerationProperties(List.of("POOR_PHOTOS", "OTHER")),
          clock);

  @BeforeEach
  void setUp() {
    when(identity.findActiveUserId(anyString())).thenReturn(Optional.of(5L));
    when(listings.decide(any())).thenReturn(new ModeratedListing(42L, LISTING, "ACTIVE"));
    when(identity.decideBrokerVerification(any(), anyBoolean(), any())).thenReturn(77L);
  }

  private static DecisionCommand cmd(ModerationActionType action, String reason, String note) {
    return new DecisionCommand(action, reason, note, null);
  }

  private static void assertCode(Runnable call, int status, String code) {
    assertThatThrownBy(call::run)
        .isInstanceOfSatisfying(
            ApiException.class,
            e -> {
              assertThat(e.getCode()).isEqualTo(code);
              assertThat(e.getStatus().value()).isEqualTo(status);
            });
  }

  private ModerationAction savedAudit() {
    ArgumentCaptor<ModerationAction> saved = ArgumentCaptor.forClass(ModerationAction.class);
    verify(actions).save(saved.capture());
    return saved.getValue();
  }

  @Test
  void approveCallsListingAndWritesAudit() {
    service.decideListing(MODERATOR, LISTING, cmd(ModerationActionType.APPROVE, null, " ok "));
    verify(listings)
        .decide(new ListingDecision(LISTING, 5L, ListingDecisionType.APPROVE, null, "ok", null));
    ModerationAction a = savedAudit();
    assertThat(a.getTargetType()).isEqualTo(TargetType.PROPERTY);
    assertThat(a.getTargetId()).isEqualTo(42L);
    assertThat(a.getModeratorUserId()).isEqualTo(5L);
    assertThat(a.getAction()).isEqualTo(ModerationActionType.APPROVE);
    assertThat(a.getNote()).isEqualTo("ok");
    assertThat(a.getCreatedAt()).isEqualTo(clock.instant());
  }

  @Test
  void rejectPassesReasonAndNote() {
    service.decideListing(
        ADMIN, LISTING, cmd(ModerationActionType.REJECT, "POOR_PHOTOS", "Blurry"));
    verify(listings)
        .decide(
            new ListingDecision(
                LISTING, 5L, ListingDecisionType.REJECT, "POOR_PHOTOS", "Blurry", null));
    assertThat(savedAudit().getReasonCode()).isEqualTo("POOR_PHOTOS");
  }

  @ParameterizedTest
  @EnumSource(
      value = ModerationActionType.class,
      names = {"REJECT", "SUSPEND"})
  void rejectAndSuspendNeedAConfiguredReason(ModerationActionType action) {
    assertCode(
        () -> service.decideListing(MODERATOR, LISTING, cmd(action, null, null)),
        400,
        "REASON_CODE_REQUIRED");
    assertCode(
        () -> service.decideListing(MODERATOR, LISTING, cmd(action, " ", null)),
        400,
        "REASON_CODE_REQUIRED");
    assertCode(
        () -> service.decideListing(MODERATOR, LISTING, cmd(action, "WRONG_LOCATION", null)),
        400,
        "INVALID_REASON_CODE");
    verifyNoInteractions(listings);
    verify(actions, never()).save(any());
  }

  @Test
  void suspendWithReasonAndReinstateWithout() {
    service.decideListing(MODERATOR, LISTING, cmd(ModerationActionType.SUSPEND, "OTHER", null));
    verify(listings)
        .decide(new ListingDecision(LISTING, 5L, ListingDecisionType.SUSPEND, "OTHER", null, null));
    service.decideListing(
        MODERATOR, LISTING, new DecisionCommand(ModerationActionType.REINSTATE, null, null, 3));
    verify(listings)
        .decide(new ListingDecision(LISTING, 5L, ListingDecisionType.REINSTATE, null, null, 3));
  }

  @Test
  void optionalReasonOnApproveMustStillBeKnown() {
    assertCode(
        () ->
            service.decideListing(MODERATOR, LISTING, cmd(ModerationActionType.APPROVE, "X", null)),
        400,
        "INVALID_REASON_CODE");
    verifyNoInteractions(listings);
  }

  @Test
  void verifyDoesNotApplyToListings() {
    assertCode(
        () ->
            service.decideListing(MODERATOR, LISTING, cmd(ModerationActionType.VERIFY, null, null)),
        400,
        "ACTION_NOT_APPLICABLE");
    verifyNoInteractions(listings);
  }

  @Test
  void listingDecisionsNeedModeratorOrAdmin() {
    assertCode(
        () -> service.decideListing(USER, LISTING, cmd(ModerationActionType.APPROVE, null, null)),
        403,
        "FORBIDDEN");
    assertCode(() -> service.queue(USER, null, null, 0, 20), 403, "FORBIDDEN");
    verifyNoInteractions(listings);
  }

  @Test
  void brokerVerifyAndRejectAreAdminOnly() {
    assertCode(
        () -> service.decideBroker(MODERATOR, BROKER, cmd(ModerationActionType.VERIFY, null, null)),
        403,
        "FORBIDDEN");
    service.decideBroker(ADMIN, BROKER, cmd(ModerationActionType.VERIFY, null, null));
    verify(identity).decideBrokerVerification(BROKER, true, clock.instant());
    ModerationAction a = savedAudit();
    assertThat(a.getTargetType()).isEqualTo(TargetType.BROKER_PROFILE);
    assertThat(a.getTargetId()).isEqualTo(77L);
  }

  @Test
  void brokerRejectNeedsReasonAndOtherActionsDoNotApply() {
    assertCode(
        () -> service.decideBroker(ADMIN, BROKER, cmd(ModerationActionType.REJECT, null, null)),
        400,
        "REASON_CODE_REQUIRED");
    assertCode(
        () -> service.decideBroker(ADMIN, BROKER, cmd(ModerationActionType.APPROVE, null, null)),
        400,
        "ACTION_NOT_APPLICABLE");
    service.decideBroker(ADMIN, BROKER, cmd(ModerationActionType.REJECT, "RERA_MISMATCH", null));
    verify(identity).decideBrokerVerification(BROKER, false, clock.instant());
  }

  @Test
  void adminCannotDecideOnOwnBrokerProfile() {
    CurrentUser self = new CurrentUser(BROKER, Set.of("USER", "ADMIN", "BROKER"));
    assertCode(
        () -> service.decideBroker(self, BROKER, cmd(ModerationActionType.VERIFY, null, null)),
        403,
        "SELF_MODERATION_NOT_ALLOWED");
    verify(identity, never()).decideBrokerVerification(any(), anyBoolean(), any());
    verify(actions, never()).save(any());
  }

  @Test
  void unknownModeratorIsUnauthorized() {
    when(identity.findActiveUserId(anyString())).thenReturn(Optional.empty());
    assertCode(
        () -> service.decideListing(ADMIN, LISTING, cmd(ModerationActionType.APPROVE, null, null)),
        401,
        "UNAUTHORIZED");
  }
}
