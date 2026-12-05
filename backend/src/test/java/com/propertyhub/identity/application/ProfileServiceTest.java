package com.propertyhub.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.propertyhub.identity.domain.BrokerProfile;
import com.propertyhub.identity.domain.BrokerProfileRepository;
import com.propertyhub.identity.domain.User;
import com.propertyhub.identity.domain.UserRepository;
import com.propertyhub.identity.domain.VerificationStatus;
import com.propertyhub.location.api.CityRef;
import com.propertyhub.location.api.LocationApi;
import com.propertyhub.shared.web.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

class ProfileServiceTest {

  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2026-12-04T10:00:00Z"), ZoneOffset.UTC);

  private static final CityRef LUCKNOW =
      new CityRef(1L, "C1", "lucknow", "Lucknow", true, "Uttar Pradesh", null, null);
  private static final CityRef BALRAMPUR =
      new CityRef(2L, "C2", "balrampur", "Balrampur", true, "Uttar Pradesh", null, null);
  private static final Map<String, CityRef> BY_SLUG =
      Map.of("lucknow", LUCKNOW, "balrampur", BALRAMPUR);

  private final UserRepository users = mock(UserRepository.class);
  private final BrokerProfileRepository brokerProfiles = mock(BrokerProfileRepository.class);
  private final LocationApi locations = mock(LocationApi.class);
  private final ProfileService service =
      new ProfileService(users, brokerProfiles, locations, CLOCK);
  private User user;

  @BeforeEach
  void setUp() {
    user = User.registerWithPhone("+919876541234", Instant.parse("2026-12-01T00:00:00Z"));
    ReflectionTestUtils.setField(user, "id", 7L);
    when(users.findByPublicId(user.getPublicId())).thenReturn(Optional.of(user));
    when(brokerProfiles.findById(7L)).thenReturn(Optional.empty());
    when(locations.findActiveCityBySlug(anyString()))
        .thenAnswer(inv -> Optional.ofNullable(BY_SLUG.get(inv.<String>getArgument(0))));
    when(locations.findCitiesByIds(anyCollection()))
        .thenAnswer(inv ->
            inv.<Collection<Long>>getArgument(0).stream()
                .distinct()
                .map(id -> id == 1L ? LUCKNOW : BALRAMPUR)
                .toList());
  }

  private static String codeOf(Throwable t) {
    return ((ApiException) t).getCode();
  }

  @Test
  void returnsTheCallersProfile() {
    UserProfileView view = service.getProfile(user.getPublicId());

    assertThat(view.id()).isEqualTo(user.getPublicId());
    assertThat(view.phone()).isEqualTo("+919876541234");
    assertThat(view.roles()).containsExactly("USER");
    assertThat(view.preferredLanguage()).isEqualTo("en");
    assertThat(view.preferredCity()).isNull();
    assertThat(view.brokerProfile()).isNull();
  }

  @Test
  void unknownUserIsNotFound() {
    when(users.findByPublicId("ghost")).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.getProfile("ghost"))
        .satisfies(t -> assertThat(codeOf(t)).isEqualTo(ProfileService.USER_NOT_FOUND));
  }

  @Test
  void updatesOnlyProvidedFields() {
    UserProfileView view =
        service.updateProfile(
            user.getPublicId(),
            new UpdateProfileCommand("  Asha Verma ", " Asha@Example.com", "Lucknow", "hi", null));

    assertThat(view.fullName()).isEqualTo("Asha Verma");
    assertThat(view.email()).isEqualTo("asha@example.com");
    assertThat(view.preferredCity()).isEqualTo("lucknow");
    assertThat(view.preferredLanguage()).isEqualTo("hi");
    assertThat(user.getPreferredCityId()).isEqualTo(1L);

    service.updateProfile(
        user.getPublicId(), new UpdateProfileCommand(null, null, null, null, null));
    assertThat(user.getFullName()).isEqualTo("Asha Verma");
    assertThat(user.getEmail()).isEqualTo("asha@example.com");
  }

  @Test
  void emailMustBeUnique() {
    when(users.existsByEmailAndIdNot("taken@example.com", 7L)).thenReturn(true);
    assertThatThrownBy(() ->
            service.updateProfile(
                user.getPublicId(),
                new UpdateProfileCommand(null, "taken@example.com", null, null, null)))
        .satisfies(t -> assertThat(codeOf(t)).isEqualTo(ProfileService.EMAIL_ALREADY_IN_USE));
  }

  @Test
  void preferredCityMustBeAnActiveCity() {
    assertThatThrownBy(() ->
            service.updateProfile(
                user.getPublicId(), new UpdateProfileCommand(null, null, "atlantis", null, null)))
        .satisfies(t -> assertThat(codeOf(t)).isEqualTo(ProfileService.UNKNOWN_CITY));
  }

  @Test
  void avatarIsNotSupportedYet() {
    assertThatThrownBy(() ->
            service.updateProfile(
                user.getPublicId(), new UpdateProfileCommand(null, null, null, null, "M1")))
        .satisfies(t -> assertThat(codeOf(t)).isEqualTo(ProfileService.AVATAR_NOT_SUPPORTED));
  }

  @Test
  void brokerProfileIsCreatedPendingVerification() {
    BrokerProfileView view =
        service.saveBrokerProfile(
            user.getPublicId(),
            new BrokerProfileCommand(
                "Awadh Realty",
                "UPRERAAGT12345",
                " ",
                List.of("lucknow", "balrampur", "lucknow"),
                6,
                "Plots in Lucknow"));

    assertThat(view.verificationStatus()).isEqualTo("PENDING");
    assertThat(view.operatingCities()).containsExactly("lucknow", "balrampur");
    assertThat(view.officeAddress()).isNull();
    ArgumentCaptor<BrokerProfile> saved = ArgumentCaptor.forClass(BrokerProfile.class);
    verify(brokerProfiles).save(saved.capture());
    assertThat(saved.getValue().getUserId()).isEqualTo(7L);
    assertThat(saved.getValue().getOperatingCityIds()).containsExactly(1L, 2L);
    assertThat(saved.getValue().isNew()).isTrue();
    // saving the profile makes the account a BROKER; access stays locked until verified
    assertThat(user.getRoles()).contains(com.propertyhub.identity.domain.Role.BROKER);
  }

  @Test
  void verifiedBrokerStaysVerifiedOnEdit() {
    BrokerProfile existing = BrokerProfile.create(7L);
    ReflectionTestUtils.setField(existing, "verificationStatus", VerificationStatus.VERIFIED);
    when(brokerProfiles.findById(7L)).thenReturn(Optional.of(existing));

    BrokerProfileView view =
        service.saveBrokerProfile(
            user.getPublicId(),
            new BrokerProfileCommand(null, null, null, List.of("balrampur"), null, null));

    assertThat(view.verificationStatus()).isEqualTo("VERIFIED");
    UserProfileView profile = service.getProfile(user.getPublicId());
    assertThat(profile.brokerProfile().operatingCities()).containsExactly("balrampur");
  }

  @Test
  void brokerCitiesMustExist() {
    assertThatThrownBy(() ->
            service.saveBrokerProfile(
                user.getPublicId(),
                new BrokerProfileCommand(null, null, null, List.of("nowhere"), null, null)))
        .satisfies(t -> assertThat(codeOf(t)).isEqualTo(ProfileService.UNKNOWN_CITY));
    verify(brokerProfiles, org.mockito.Mockito.never()).save(any());
  }
}
