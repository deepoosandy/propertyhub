package com.propertyhub.identity.application;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.identity.domain.User;
import com.propertyhub.identity.domain.UserRepository;
import com.propertyhub.identity.domain.UserStatus;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class IdentityApiService implements IdentityApi {

  private final UserRepository users;

  public IdentityApiService(UserRepository users) {
    this.users = users;
  }

  @Override
  public Optional<Long> findActiveUserId(String publicId) {
    return users
        .findByPublicId(publicId)
        .filter(user -> user.getStatus() == UserStatus.ACTIVE)
        .map(User::getId);
  }
}
