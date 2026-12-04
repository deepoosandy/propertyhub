package com.propertyhub.identity.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface UserRepository extends JpaRepository<User, Long> {

  Optional<User> findByPhone(String phone);

  Optional<User> findByPublicId(String publicId);

  boolean existsByEmailAndIdNot(String email, Long id);

  /** Users with their roles in one statement (no per-user role select). */
  @Query("select distinct u from User u left join fetch u.roles where u.id in :ids")
  List<User> findAllWithRoles(Collection<Long> ids);
}
