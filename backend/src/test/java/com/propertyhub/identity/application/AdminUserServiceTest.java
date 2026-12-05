package com.propertyhub.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.propertyhub.identity.domain.BrokerProfile;
import com.propertyhub.identity.domain.BrokerProfileRepository;
import com.propertyhub.identity.domain.Role;
import com.propertyhub.identity.domain.User;
import com.propertyhub.identity.domain.UserRepository;
import com.propertyhub.identity.domain.UserSearch;
import com.propertyhub.identity.domain.UserSearchCriteria;
import com.propertyhub.identity.domain.VerificationStatus;
import com.propertyhub.location.api.CityRef;
import com.propertyhub.location.api.LocationApi;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.ForbiddenException;
import com.propertyhub.shared.web.UnauthorizedException;
import com.propertyhub.shared.web.ValidationFailedException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class AdminUserServiceTest {

  private static final CurrentUser MODERATOR = new CurrentUser("01STAFF", Set.of("MODERATOR"));

  private final UserRepository users = mock(UserRepository.class);
  private final BrokerProfileRepository brokerProfiles = mock(BrokerProfileRepository.class);
  private final UserSearch search = mock(UserSearch.class);
  private final LocationApi locations = mock(LocationApi.class);
  private final AdminUserService service =
      new AdminUserService(users, brokerProfiles, search, locations);

  private User staff;

  @BeforeEach
  void setUp() {
    staff = user(1L, "+919800000001");
    when(users.findByPublicId("01STAFF")).thenReturn(Optional.of(staff));
  }

  private static User user(long id, String phone) {
    User user = User.registerWithPhone(phone, Instant.parse("2026-12-01T00:00:00Z"));
    ReflectionTestUtils.setField(user, "id", id);
    return user;
  }

  @Test
  void plainUserIsForbidden() {
    CurrentUser caller = new CurrentUser("01STAFF", Set.of("USER", "BROKER"));
    assertThatThrownBy(() -> service.search(caller, new AdminUserQuery(null, null, null), 0, 20))
        .isInstanceOf(ForbiddenException.class);
    verifyNoInteractions(search);
  }

  @Test
  void blockedStaffIsUnauthorized() {
    staff.block();
    assertThatThrownBy(() -> service.search(MODERATOR, new AdminUserQuery(null, null, null), 0, 20))
        .isInstanceOf(UnauthorizedException.class);
    verifyNoInteractions(search);
  }

  @Test
  void digitsQuerySearchesPhoneSuffixOtherwiseName() {
    assertThat(AdminUserService.toCriteria(new AdminUserQuery("1234", null, null)))
        .isEqualTo(new UserSearchCriteria(null, "1234", null, null));
    assertThat(AdminUserService.toCriteria(new AdminUserQuery(" +919876541234 ", null, null)))
        .isEqualTo(new UserSearchCriteria(null, "919876541234", null, null));
    assertThat(
            AdminUserService.toCriteria(
                new AdminUserQuery(" Asha ", Role.BROKER, VerificationStatus.PENDING)))
        .isEqualTo(new UserSearchCriteria("Asha", null, Role.BROKER, VerificationStatus.PENDING));
    assertThat(AdminUserService.toCriteria(new AdminUserQuery("98-76", null, null)).nameContains())
        .isEqualTo("98-76");
  }

  @Test
  void phoneQueryNeedsThreeDigitsAfterThePlus() {
    assertThatThrownBy(() -> AdminUserService.toCriteria(new AdminUserQuery("+12", null, null)))
        .isInstanceOf(ValidationFailedException.class);
    assertThat(AdminUserService.toCriteria(new AdminUserQuery("+123", null, null)).phoneSuffix())
        .isEqualTo("123");
  }

  @Test
  void blankPaddedQueryShorterThanThreeIsRejected() {
    assertThatThrownBy(() -> AdminUserService.toCriteria(new AdminUserQuery("  a ", null, null)))
        .isInstanceOf(ValidationFailedException.class);
  }

  @Test
  void mapsPageInSearchOrderWithBrokerProfilesAndCitySlugs() {
    User asha = user(10L, "+919876541234");
    asha.changeFullName("Asha");
    asha.changePreferredCity(2L);
    asha.grantRole(Role.BROKER);
    User ravi = user(11L, "+919876549999");
    BrokerProfile broker = BrokerProfile.create(10L);
    broker.update("Awadh Realty", null, null, List.of(1L, 2L), 5, null);
    broker.requestVerification(Instant.parse("2026-12-02T00:00:00Z"));
    when(search.search(any(), anyInt(), anyInt()))
        .thenReturn(new UserSearch.Result(List.of(11L, 10L), 42));
    when(users.findAllWithRoles(List.of(11L, 10L))).thenReturn(List.of(asha, ravi));
    when(brokerProfiles.findAllById(List.of(11L, 10L))).thenReturn(List.of(broker));
    when(locations.findCitiesByIds(any()))
        .thenReturn(
            List.of(
                new CityRef(1L, "C1", "lucknow", "Lucknow", true, "Uttar Pradesh", null, null),
                new CityRef(
                    2L, "C2", "balrampur", "Balrampur", true, "Uttar Pradesh", null, null)));

    var page =
        service.search(
            MODERATOR, new AdminUserQuery(null, null, VerificationStatus.PENDING), 2, 20);

    assertThat(page.page()).isEqualTo(2);
    assertThat(page.totalItems()).isEqualTo(42);
    assertThat(page.totalPages()).isEqualTo(3);
    assertThat(page.items())
        .extracting(AdminUserView::id)
        .containsExactly(ravi.getPublicId(), asha.getPublicId());
    AdminUserView a = page.items().get(1);
    assertThat(a.phone()).isEqualTo("+919876541234");
    assertThat(a.roles()).containsExactly("BROKER", "USER");
    assertThat(a.preferredCity()).isEqualTo("balrampur");
    assertThat(a.active()).isTrue();
    assertThat(a.brokerProfile().operatingCities()).containsExactly("lucknow", "balrampur");
    assertThat(a.brokerProfile().verificationStatus()).isEqualTo("PENDING");
    assertThat(page.items().get(0).brokerProfile()).isNull();
    verify(locations).findCitiesByIds(Set.of(1L, 2L));
  }

  @Test
  void emptyPageSkipsLoading() {
    when(search.search(any(), anyInt(), anyInt())).thenReturn(new UserSearch.Result(List.of(), 0));
    var page = service.search(MODERATOR, new AdminUserQuery(null, null, null), 0, 20);
    assertThat(page.items()).isEmpty();
    assertThat(page.totalPages()).isZero();
    verifyNoInteractions(brokerProfiles, locations);
  }
}
