package com.propertyhub.identity.domain;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, Long> {

  Optional<User> findByPhone(String phone);

  Optional<User> findByPublicId(String publicId);

  boolean existsByEmailAndIdNot(String email, Long id);
}
