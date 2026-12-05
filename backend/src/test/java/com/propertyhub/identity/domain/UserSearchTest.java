package com.propertyhub.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import org.junit.jupiter.api.Test;

class UserSearchTest {

  @Test
  void defaultOrderIsNewestFirstWithoutJoins() {
    var sql = UserSearch.toSql(new UserSearchCriteria(null, null, null, null));
    assertThat(sql.select()).endsWith("order by u.created_at desc, u.id desc");
    assertThat(sql.select()).doesNotContain("broker_profiles", "user_roles");
    assertThat(sql.select()).contains("u.deleted_at is null and u.status <> :deletedStatus");
    assertThat(sql.params()).containsOnly(entry("deletedStatus", "DELETED"));
  }

  @Test
  void pendingBrokersSortOldestSubmissionFirst() {
    var sql =
        UserSearch.toSql(
            new UserSearchCriteria(null, null, Role.BROKER, VerificationStatus.PENDING));
    assertThat(sql.select()).endsWith("order by b.verification_requested_at asc, b.user_id asc");
    assertThat(sql.params())
        .containsEntry("brokerVerification", "PENDING")
        .containsEntry("role", "BROKER");
    assertThat(sql.count()).startsWith("select count(*)").doesNotContain("order by");
  }

  @Test
  void phoneSuffixBecomesReversedPrefix() {
    var sql = UserSearch.toSql(new UserSearchCriteria(null, "1234", null, null));
    assertThat(sql.params()).containsEntry("phoneReversed", "4321%");
  }

  @Test
  void nameWildcardsAreEscaped() {
    var sql = UserSearch.toSql(new UserSearchCriteria("50%_a\\b!", null, null, null));
    assertThat(sql.params()).containsEntry("name", "%50!%!_a\\b!!%");
    assertThat(sql.select()).contains("like :name escape '!'");
  }
}
