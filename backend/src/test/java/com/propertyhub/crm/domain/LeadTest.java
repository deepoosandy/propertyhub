package com.propertyhub.crm.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class LeadTest {

  private static final Instant NOW = Instant.parse("2026-12-05T10:00:00Z");

  private static Lead lead(LeadStage stage) {
    Lead lead = Lead.manual(7L, 1L, "Ravi", "+919876500001", null, LeadSource.MANUAL, NOW);
    if (stage == LeadStage.LOST) {
      lead.changeStage(stage, "OTHER", null, NOW);
    } else if (stage != LeadStage.NEW) {
      lead.changeStage(stage, null, null, NOW);
    }
    return lead;
  }

  @ParameterizedTest
  @EnumSource(LeadStage.class)
  void anyMoveIsAllowedIncludingReopening(LeadStage from) {
    for (LeadStage to : LeadStage.values()) {
      Lead lead = lead(from);
      assertThat(lead.changeStage(to, to == LeadStage.LOST ? "OTHER" : null, null, NOW))
          .isEqualTo(from);
      assertThat(lead.getStage()).isEqualTo(to);
    }
  }

  @Test
  void lostNeedsAReasonAndLeavingLostClearsIt() {
    Lead lead = lead(LeadStage.NEGOTIATION);
    assertThatThrownBy(() -> lead.changeStage(LeadStage.LOST, null, null, NOW))
        .isInstanceOf(IllegalArgumentException.class);
    lead.changeStage(LeadStage.LOST, "BUDGET_MISMATCH", "Too costly", NOW);
    assertThat(lead.getLostReason()).isEqualTo("BUDGET_MISMATCH");
    assertThat(lead.getLostNote()).isEqualTo("Too costly");
    lead.changeStage(LeadStage.CONTACTED, null, null, NOW);
    assertThat(lead.getLostReason()).isNull();
    assertThat(lead.getLostNote()).isNull();
  }

  @ParameterizedTest
  @EnumSource(LeadStage.class)
  void siteVisitOnlyMovesNewOrContactedForward(LeadStage from) {
    Lead lead = lead(from);
    boolean moved = lead.advanceForSiteVisit(NOW);
    boolean early = from == LeadStage.NEW || from == LeadStage.CONTACTED;
    assertThat(moved).isEqualTo(early);
    assertThat(lead.getStage()).isEqualTo(early ? LeadStage.SITE_VISIT_SCHEDULED : from);
  }

  @Test
  void manualLeadCannotClaimEnquirySourceAndArchiveClearsNextFollowUp() {
    assertThatThrownBy(
            () -> Lead.manual(7L, 1L, "R", "+919876500001", null, LeadSource.ENQUIRY, NOW))
        .isInstanceOf(IllegalArgumentException.class);
    Lead lead = lead(LeadStage.NEW);
    lead.archive(NOW);
    assertThat(lead.isArchived()).isTrue();
    assertThat(lead.getNextFollowUpAt()).isNull();
    lead.unarchive();
    assertThat(lead.isArchived()).isFalse();
  }
}
