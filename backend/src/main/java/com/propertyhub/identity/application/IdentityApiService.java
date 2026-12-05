package com.propertyhub.identity.application;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.identity.api.UserContact;
import com.propertyhub.identity.api.UserRef;
import com.propertyhub.identity.domain.BrokerProfile;
import com.propertyhub.identity.domain.BrokerProfileRepository;
import com.propertyhub.identity.domain.PhoneNumbers;
import com.propertyhub.identity.domain.Role;
import com.propertyhub.identity.domain.User;
import com.propertyhub.identity.domain.UserRepository;
import com.propertyhub.identity.domain.UserStatus;
import com.propertyhub.shared.web.BadRequestException;
import com.propertyhub.shared.web.ConflictException;
import com.propertyhub.shared.web.NotFoundException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class IdentityApiService implements IdentityApi {

  public static final String BROKER_PROFILE_NOT_FOUND = "BROKER_PROFILE_NOT_FOUND";
  public static final String INVALID_STATUS_TRANSITION = "INVALID_STATUS_TRANSITION";

  private final UserRepository users;
  private final BrokerProfileRepository brokerProfiles;

  private final AuthService auth;

  public IdentityApiService(
      UserRepository users, BrokerProfileRepository brokerProfiles, AuthService auth) {
    this.users = users;
    this.brokerProfiles = brokerProfiles;
    this.auth = auth;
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
    User user =
        users
            .findByPublicId(userPublicId)
            .orElseThrow(
                () -> new NotFoundException(BROKER_PROFILE_NOT_FOUND, "Broker profile not found"));
    BrokerProfile profile =
        brokerProfiles
            .findForUpdate(user.getId())
            .orElseThrow(
                () -> new NotFoundException(BROKER_PROFILE_NOT_FOUND, "Broker profile not found"));
    boolean changed = verify ? profile.verify(now) : profile.reject();
    if (!changed) {
      throw new ConflictException(
          INVALID_STATUS_TRANSITION,
          "Broker profile is already " + profile.getVerificationStatus());
    }
    if (!verify) {
      // REQ-003 r9: a rejected applicant goes back to being a normal user (can post as an owner)
      // and may re-apply by saving the broker profile again, which grants BROKER (PENDING) anew.
      user.revokeRole(Role.BROKER);
    }
    brokerProfiles.flush();
    return profile.getUserId();
  }

  @Override
  public Optional<UserContact> findActiveContact(String publicId) {
    return users.findByPublicId(publicId).filter(User::isActive).map(IdentityApiService::contact);
  }

  @Override
  public Optional<UserContact> findContact(Long userId) {
    return users.findById(userId).map(IdentityApiService::contact);
  }

  @Override
  public Optional<Long> findActiveUserIdByPhone(String phone) {
    return users.findByPhone(phone).filter(User::isActive).map(User::getId);
  }

  @Override
  public Optional<String> normalizePhone(String raw) {
    return PhoneNumbers.normalize(raw);
  }

  /**
   * Own transaction: a wrong code must stay counted even if the caller's transaction rolls back.
   */
  @Override
  @Transactional(propagation = Propagation.REQUIRES_NEW, noRollbackFor = BadRequestException.class)
  public String verifyEnquiryOtp(String challengeId, String code, String phone, String ip) {
    return auth.verifyEnquiryOtp(challengeId, code, phone, ip);
  }

  private static UserContact contact(User user) {
    return new UserContact(
        user.getId(),
        user.getPublicId(),
        user.getFullName(),
        user.getPhone(),
        user.getPhone() != null && user.getPhoneVerifiedAt() != null,
        user.getEmail(),
        user.isActive());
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

  @Override
  public List<Long> findBrokerOperatingCityIds(Long userId) {
    return brokerProfiles
        .findById(userId)
        .map(BrokerProfile::getOperatingCityIds)
        .orElse(List.of());
  }
}
