package com.propertyhub.listing.application;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.listing.domain.Property;
import com.propertyhub.listing.domain.PropertyRepository;
import com.propertyhub.listing.domain.PropertyStatus;
import com.propertyhub.listing.domain.ShortlistRepository;
import com.propertyhub.shared.web.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class ShortlistServiceTest {

  private static final String LISTING = "01JDZ5B8Y3M2K7Q9W4XRT6VN0A";
  private static final Instant NOW = Instant.parse("2026-12-04T10:00:00Z");

  private final ShortlistRepository shortlists = mock(ShortlistRepository.class);
  private final PropertyRepository properties = mock(PropertyRepository.class);
  private final IdentityApi identity = mock(IdentityApi.class);
  private final ListingViewAssembler views = mock(ListingViewAssembler.class);
  private final ShortlistService service =
      new ShortlistService(
          shortlists,
          properties,
          identity,
          views,
          new ListingProperties(1, 2),
          Clock.fixed(NOW, ZoneOffset.UTC));

  @BeforeEach
  void caller() {
    when(identity.findActiveUserId("01USER")).thenReturn(Optional.of(7L));
  }

  private Property listing(PropertyStatus status) {
    Property p = mock(Property.class);
    when(p.getId()).thenReturn(99L);
    when(p.getStatus()).thenReturn(status);
    when(properties.findByPublicIdAndDeletedAtIsNull(LISTING)).thenReturn(Optional.of(p));
    return p;
  }

  private static void assertProblem(Runnable call, HttpStatus status, String code) {
    assertThatThrownBy(call::run)
        .isInstanceOfSatisfying(
            ApiException.class,
            e -> {
              org.assertj.core.api.Assertions.assertThat(e.getStatus()).isEqualTo(status);
              org.assertj.core.api.Assertions.assertThat(e.getCode()).isEqualTo(code);
            });
  }

  @Test
  void addsActiveListing() {
    listing(PropertyStatus.ACTIVE);
    when(shortlists.countVisible(7L)).thenReturn(1L);
    service.add("01USER", LISTING);
    verify(shortlists).insertIfAbsent(7L, 99L, NOW);
  }

  @Test
  void onlyActiveListingsCanBeAdded() {
    listing(PropertyStatus.SOLD);
    assertProblem(() -> service.add("01USER", LISTING), HttpStatus.NOT_FOUND, "LISTING_NOT_FOUND");
    when(properties.findByPublicIdAndDeletedAtIsNull(LISTING)).thenReturn(Optional.empty());
    assertProblem(() -> service.add("01USER", LISTING), HttpStatus.NOT_FOUND, "LISTING_NOT_FOUND");
    verify(shortlists, never()).insertIfAbsent(anyLong(), anyLong(), any());
  }

  @Test
  void addingAgainIsANoOpEvenWhenFull() {
    listing(PropertyStatus.ACTIVE);
    when(shortlists.existsByUserIdAndPropertyId(7L, 99L)).thenReturn(true);
    when(shortlists.countVisible(7L)).thenReturn(2L);
    service.add("01USER", LISTING);
    verify(shortlists, never()).insertIfAbsent(anyLong(), anyLong(), any());
  }

  @Test
  void fullShortlistIs409() {
    listing(PropertyStatus.ACTIVE);
    when(shortlists.countVisible(7L)).thenReturn(2L);
    assertProblem(() -> service.add("01USER", LISTING), HttpStatus.CONFLICT, "SHORTLIST_FULL");
    verify(shortlists, never()).insertIfAbsent(anyLong(), anyLong(), any());
  }

  @Test
  void removeIsIdempotentForUnknownListings() {
    when(properties.findByPublicIdAndDeletedAtIsNull(LISTING)).thenReturn(Optional.empty());
    service.remove("01USER", LISTING);
    verify(shortlists, never()).deleteEntry(anyLong(), anyLong());
    listing(PropertyStatus.PAUSED);
    service.remove("01USER", LISTING);
    verify(shortlists).deleteEntry(7L, 99L);
  }

  @Test
  void inactiveUserIs401() {
    when(identity.findActiveUserId("01GONE")).thenReturn(Optional.empty());
    assertProblem(() -> service.add("01GONE", LISTING), HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
  }
}
