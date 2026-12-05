package com.propertyhub.identity.application;

import com.propertyhub.identity.domain.BrokerProfile;
import com.propertyhub.identity.domain.BrokerProfileRepository;
import com.propertyhub.identity.domain.Role;
import com.propertyhub.identity.domain.User;
import com.propertyhub.identity.domain.UserRepository;
import com.propertyhub.location.api.CityRef;
import com.propertyhub.location.api.LocationApi;
import com.propertyhub.shared.web.BadRequestException;
import com.propertyhub.shared.web.ConflictException;
import com.propertyhub.shared.web.NotFoundException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The caller's own profile and broker profile. Every method acts on the caller only. */
@Service
public class ProfileService {

  public static final String USER_NOT_FOUND = "USER_NOT_FOUND";
  public static final String EMAIL_ALREADY_IN_USE = "EMAIL_ALREADY_IN_USE";
  public static final String UNKNOWN_CITY = "UNKNOWN_CITY";
  public static final String AVATAR_NOT_SUPPORTED = "AVATAR_NOT_SUPPORTED";

  private final UserRepository users;
  private final BrokerProfileRepository brokerProfiles;
  private final LocationApi locations;
  private final Clock clock;

  public ProfileService(
      UserRepository users,
      BrokerProfileRepository brokerProfiles,
      LocationApi locations,
      Clock clock) {
    this.users = users;
    this.brokerProfiles = brokerProfiles;
    this.locations = locations;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  public UserProfileView getProfile(String userPublicId) {
    return toView(load(userPublicId));
  }

  @Transactional
  public UserProfileView updateProfile(String userPublicId, UpdateProfileCommand command) {
    User user = load(userPublicId);
    if (command.avatarMediaId() != null) {
      throw new BadRequestException(
          AVATAR_NOT_SUPPORTED, "Avatar upload is not available yet (media module)");
    }
    if (command.fullName() != null) {
      user.changeFullName(command.fullName());
    }
    if (command.email() != null) {
      String email = command.email().trim().toLowerCase(Locale.ROOT);
      if (users.existsByEmailAndIdNot(email, user.getId())) {
        throw new ConflictException(EMAIL_ALREADY_IN_USE, "Email is already in use");
      }
      user.changeEmail(email);
    }
    if (command.preferredCity() != null) {
      user.changePreferredCity(resolveCity(command.preferredCity()).id());
    }
    if (command.preferredLanguage() != null) {
      user.changePreferredLanguage(command.preferredLanguage());
    }
    users.flush();
    return toView(user);
  }

  /**
   * Creates or replaces the caller's broker profile and queues it for verification. Saving it makes
   * the account a BROKER (product owner, 2026-12-05): posting listings and the CRM stay locked
   * until an admin verifies the profile (REQ-002 r2, REQ-003 r1).
   */
  @Transactional
  public BrokerProfileView saveBrokerProfile(String userPublicId, BrokerProfileCommand command) {
    User user = load(userPublicId);
    List<CityRef> cities =
        new LinkedHashSet<>(command.operatingCities()).stream().map(this::resolveCity).toList();
    BrokerProfile profile =
        brokerProfiles.findById(user.getId()).orElseGet(() -> BrokerProfile.create(user.getId()));
    profile.update(
        blankToNull(command.agencyName()),
        blankToNull(command.reraNumber()),
        blankToNull(command.officeAddress()),
        cities.stream().map(CityRef::id).toList(),
        command.yearsExperience(),
        blankToNull(command.bio()));
    profile.requestVerification(clock.instant());
    brokerProfiles.save(profile);
    if (!user.getRoles().contains(Role.BROKER)) {
      user.grantRole(Role.BROKER);
    }
    return toView(profile, cities.stream().map(CityRef::slug).toList());
  }

  /** Maps a user (and broker profile, if any) to the contract UserProfile. */
  @Transactional(readOnly = true)
  public UserProfileView toView(User user) {
    BrokerProfile broker = brokerProfiles.findById(user.getId()).orElse(null);
    List<Long> cityIds = new ArrayList<>();
    if (user.getPreferredCityId() != null) {
      cityIds.add(user.getPreferredCityId());
    }
    if (broker != null) {
      cityIds.addAll(broker.getOperatingCityIds());
    }
    Map<Long, String> slugs =
        locations.findCitiesByIds(cityIds).stream()
            .collect(Collectors.toMap(CityRef::id, CityRef::slug, (a, b) -> a));
    BrokerProfileView brokerView =
        broker == null
            ? null
            : toView(
                broker,
                broker.getOperatingCityIds().stream()
                    .map(slugs::get)
                    .filter(java.util.Objects::nonNull)
                    .toList());
    return new UserProfileView(
        user.getPublicId(),
        user.getFullName(),
        user.getPhone(),
        user.getEmail(),
        user.getRoles().stream().map(Role::name).sorted().toList(),
        user.getPreferredCityId() == null ? null : slugs.get(user.getPreferredCityId()),
        user.getPreferredLanguage(),
        null,
        brokerView);
  }

  static BrokerProfileView toView(BrokerProfile profile, List<String> citySlugs) {
    return new BrokerProfileView(
        profile.getAgencyName(),
        profile.getReraNumber(),
        profile.getOfficeAddress(),
        citySlugs,
        profile.getYearsExperience(),
        profile.getBio(),
        profile.getVerificationStatus().name());
  }

  private User load(String userPublicId) {
    return users
        .findByPublicId(userPublicId)
        .orElseThrow(() -> new NotFoundException(USER_NOT_FOUND, "User not found"));
  }

  private CityRef resolveCity(String slug) {
    return locations
        .findActiveCityBySlug(slug.trim().toLowerCase(Locale.ROOT))
        .orElseThrow(() -> new BadRequestException(UNKNOWN_CITY, "Unknown city: " + slug));
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }
}
