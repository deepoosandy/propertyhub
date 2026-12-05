package com.propertyhub.identity.application;

import com.propertyhub.identity.domain.BrokerProfile;
import com.propertyhub.identity.domain.BrokerProfileRepository;
import com.propertyhub.identity.domain.Role;
import com.propertyhub.identity.domain.User;
import com.propertyhub.identity.domain.UserRepository;
import com.propertyhub.identity.domain.UserSearch;
import com.propertyhub.identity.domain.UserSearchCriteria;
import com.propertyhub.location.api.CityRef;
import com.propertyhub.location.api.LocationApi;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.ForbiddenException;
import com.propertyhub.shared.web.PageResponse;
import com.propertyhub.shared.web.UnauthorizedException;
import com.propertyhub.shared.web.ValidationFailedException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Staff user search (MODERATOR / ADMIN). Full phone numbers are returned to staff but never logged;
 * the query text is not logged either (it may be phone digits). Constant statement count per page:
 * caller check, ids, count, users + roles, broker profiles, cities.
 */
@Service
public class AdminUserService {

  public static final int MIN_QUERY_LENGTH = 3;

  /** Optional leading '+', then digits only: matched against the end of the phone number. */
  private static final Pattern PHONE_QUERY = Pattern.compile("^\\+?(\\d+)$");

  private final UserRepository users;
  private final BrokerProfileRepository brokerProfiles;
  private final UserSearch search;
  private final LocationApi locations;

  public AdminUserService(
      UserRepository users,
      BrokerProfileRepository brokerProfiles,
      UserSearch search,
      LocationApi locations) {
    this.users = users;
    this.brokerProfiles = brokerProfiles;
    this.search = search;
    this.locations = locations;
  }

  @Transactional(readOnly = true)
  public PageResponse<AdminUserView> search(
      CurrentUser caller, AdminUserQuery query, int page, int size) {
    if (!caller.hasRole(Role.MODERATOR.name()) && !caller.hasRole(Role.ADMIN.name())) {
      throw new ForbiddenException("FORBIDDEN", "Not allowed");
    }
    users
        .findByPublicId(caller.publicId())
        .filter(User::isActive)
        .orElseThrow(UnauthorizedException::authenticationRequired);

    UserSearch.Result result = search.search(toCriteria(query), page, size);
    List<AdminUserView> items = load(result.ids());
    int totalPages = (int) ((result.total() + size - 1) / size);
    return new PageResponse<>(items, page, size, result.total(), totalPages);
  }

  static UserSearchCriteria toCriteria(AdminUserQuery query) {
    String q = query.q() == null ? null : query.q().strip();
    if (q != null && q.length() < MIN_QUERY_LENGTH) {
      throw new ValidationFailedException(
          "q", "SIZE", "q must have at least " + MIN_QUERY_LENGTH + " non-blank characters");
    }
    String phoneSuffix = null;
    String name = null;
    if (q != null) {
      var phone = PHONE_QUERY.matcher(q);
      if (phone.matches()) {
        phoneSuffix = phone.group(1);
        if (phoneSuffix.length() < MIN_QUERY_LENGTH) {
          throw new ValidationFailedException(
              "q", "SIZE", "A phone search needs at least " + MIN_QUERY_LENGTH + " digits");
        }
      } else {
        name = q;
      }
    }
    return new UserSearchCriteria(name, phoneSuffix, query.role(), query.brokerVerification());
  }

  private List<AdminUserView> load(List<Long> ids) {
    if (ids.isEmpty()) {
      return List.of();
    }
    Map<Long, User> byId =
        users.findAllWithRoles(ids).stream()
            .collect(Collectors.toMap(User::getId, Function.identity()));
    Map<Long, BrokerProfile> brokers =
        brokerProfiles.findAllById(ids).stream()
            .collect(Collectors.toMap(BrokerProfile::getUserId, Function.identity()));
    Set<Long> cityIds = new HashSet<>();
    byId.values().stream()
        .map(User::getPreferredCityId)
        .filter(Objects::nonNull)
        .forEach(cityIds::add);
    brokers.values().forEach(b -> cityIds.addAll(b.getOperatingCityIds()));
    Map<Long, String> slugs =
        cityIds.isEmpty()
            ? Map.of()
            : locations.findCitiesByIds(cityIds).stream()
                .collect(Collectors.toMap(CityRef::id, CityRef::slug, (a, b) -> a));
    return ids.stream()
        .map(byId::get)
        .filter(Objects::nonNull)
        .map(user -> toView(user, brokers.get(user.getId()), slugs))
        .toList();
  }

  private static AdminUserView toView(User user, BrokerProfile broker, Map<Long, String> slugs) {
    BrokerProfileView brokerView =
        broker == null
            ? null
            : ProfileService.toView(
                broker,
                broker.getOperatingCityIds().stream()
                    .map(slugs::get)
                    .filter(Objects::nonNull)
                    .toList());
    return new AdminUserView(
        user.getPublicId(),
        user.getFullName(),
        user.getPhone(),
        user.getEmail(),
        user.getRoles().stream().map(Role::name).sorted().toList(),
        user.getPreferredCityId() == null ? null : slugs.get(user.getPreferredCityId()),
        user.getPreferredLanguage(),
        null,
        brokerView,
        user.isActive(),
        user.getCreatedAt());
  }
}
