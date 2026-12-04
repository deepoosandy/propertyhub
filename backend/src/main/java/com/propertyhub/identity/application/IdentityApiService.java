package com.propertyhub.identity.application;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.identity.api.UserRef;
import com.propertyhub.identity.domain.BrokerProfile;
import com.propertyhub.identity.domain.BrokerProfileRepository;
import com.propertyhub.identity.domain.Role;
import com.propertyhub.identity.domain.User;
import com.propertyhub.identity.domain.UserRepository;
import com.propertyhub.identity.domain.UserStatus;
import com.propertyhub.shared.web.ConflictException;
import com.propertyhub.shared.web.NotFoundException;
import java.time.Instant;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class IdentityApiService implements IdentityApi {

  public static final String BROKER_PROFILE_NOT_FOUND = "BROKER_PROFILE_NOT_FOUND";
  public static final String INVALID_STATUS_TRANSITION = "INVALID_STATUS_TRANSITION";

  private final UserRepository users;
  private final BrokerProfileRepository brokerProfiles;

  public IdentityApiService(UserRepository users, BrokerProfileRepository brokerProfiles) {
    this.users = users;
    this.brokerProfiles = brokerProfiles;
  }

  @Override
  public Optional<Long> findActiveUserId(String publicId) {
    return users
        .findByPublicId(publicId)
        .filter(user -> user.getStatus() == UserStatus.ACTIVE)
        .map(User::getId);
  }

  @Override
  public Optional<UserRef> findUser(Long userId) {
    return users.findById(userId).map(this::toRef);
  }

  @Override
  @Transactional
  public Long decideBrokerVerification(String userPublicId, boolean verify, Instant now) {
    BrokerProfile profile =
        users
            .findByPublicId(userPublicId)
            .flatMap(user -> brokerProfiles.findForUpdate(user.getId()))
            .orElseThrow(
                () -> new NotFoundException(BROKER_PROFILE_NOT_FOUND, "Broker profile not found"));
    boolean changed = verify ? profile.verify(now) : profile.reject();
    if (!changed) {
      throw new ConflictException(
          INVALID_STATUS_TRANSITION,
          "Broker profile is already " + profile.getVerificationStatus());
    }
    brokerProfiles.flush();
    return profile.getUserId();
  }

  private UserRef toRef(User user) {
    Optional<BrokerProfile> broker = brokerProfiles.findById(user.getId());
    return new UserRef(
        user.getId(),
        user.getPublicId(),
        user.getFullName(),
        user.getStatus() == UserStatus.ACTIVE,
        user.getRoles().stream().map(Role::name).collect(Collectors.toUnmodifiableSet()),
        broker.map(b -> b.getVerificationStatus().name()).orElse(null),
        broker.map(BrokerProfile::getAgencyName).orElse(null));
  }
}
