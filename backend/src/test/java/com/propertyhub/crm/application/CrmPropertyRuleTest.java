package com.propertyhub.crm.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.propertyhub.crm.domain.CrmErrors;
import com.propertyhub.crm.domain.EnquiryRepository;
import com.propertyhub.crm.domain.Lead;
import com.propertyhub.crm.domain.LeadSource;
import com.propertyhub.listing.api.ListingLookupApi;
import com.propertyhub.listing.api.ListingRef;
import com.propertyhub.shared.web.ApiException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class CrmPropertyRuleTest {

  private static final long BROKER = 7L;
  private static final String ACTIVE = "01JACTIVE00000000000000000";
  private static final String OWN_DRAFT = "01JOWNDRAFT000000000000000";
  private static final String FOREIGN_DRAFT = "01JF0RE1GNDRAFT00000000000";
  private static final String FOREIGN_REJECTED = "01JF0RE1GNREJECTED00000000";
  private static final String UNKNOWN = "01JVNKN0WN0000000000000000";

  private final ListingLookupApi listings = mock(ListingLookupApi.class);
  private final EnquiryRepository enquiries = mock(EnquiryRepository.class);
  private final CrmPropertyRule rule = new CrmPropertyRule(listings, enquiries);

  CrmPropertyRuleTest() {
    when(listings.findRefsByPublicIds(anyCollection()))
        .thenReturn(
            Map.of(
                ACTIVE, new ListingRef(1L, ACTIVE, 99L, true),
                OWN_DRAFT, new ListingRef(2L, OWN_DRAFT, BROKER, false),
                FOREIGN_DRAFT, new ListingRef(3L, FOREIGN_DRAFT, 99L, false),
                FOREIGN_REJECTED, new ListingRef(4L, FOREIGN_REJECTED, 99L, false)));
  }

  private static void assertNotAllowed(Runnable call) {
    assertThatThrownBy(call::run)
        .isInstanceOf(ApiException.class)
        .satisfies(t ->
            assertThat(((ApiException) t).getCode()).isEqualTo(CrmErrors.PROPERTY_NOT_ALLOWED));
  }

  @Test
  void activeAndOwnListingsAreAllowedInOrderWithoutDuplicates() {
    assertThat(rule.resolve(BROKER, null, List.of(OWN_DRAFT, ACTIVE, OWN_DRAFT)))
        .containsExactly(2L, 1L);
  }

  @Test
  void foreignNonActiveAndUnknownListingsGiveTheSameError() {
    assertNotAllowed(() -> rule.resolve(BROKER, null, List.of(ACTIVE, FOREIGN_DRAFT)));
    assertNotAllowed(() -> rule.resolve(BROKER, null, List.of(FOREIGN_REJECTED)));
    assertNotAllowed(() -> rule.resolve(BROKER, null, List.of(UNKNOWN)));
  }

  @Test
  void listingsTheLeadEnquiredAboutOrAlreadyHasAreAllowed() {
    Lead lead =
        Lead.manual(BROKER, 1L, "Ravi", "+919876500001", null, LeadSource.MANUAL, Instant.EPOCH);
    ReflectionTestUtils.setField(lead, "id", 55L);
    when(enquiries.findPropertyIdsByLeadId(55L)).thenReturn(List.of(3L));
    lead.setInterestedPropertyIds(List.of(4L));

    assertThat(rule.resolve(BROKER, lead, List.of(FOREIGN_DRAFT, FOREIGN_REJECTED)))
        .containsExactly(3L, 4L);
    assertThat(rule.resolveOne(BROKER, lead, FOREIGN_DRAFT)).isEqualTo(3L);
  }
}
