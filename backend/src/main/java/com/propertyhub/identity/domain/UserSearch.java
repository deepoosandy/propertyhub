package com.propertyhub.identity.domain;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Repository;

/**
 * Admin user search on MySQL. Indexes: {@code ix_users_deleted_created} (default newest-first
 * order), {@code ix_users_phone_reversed} (phone suffix as a prefix of the reversed phone), {@code
 * ix_user_roles_role} (role filter) and {@code ix_broker_profiles_status_requested} (broker
 * verification filter and PENDING queue order by {@code verification_requested_at}). The name
 * filter is a case-insensitive contains match ({@code utf8mb4_0900_ai_ci}) and cannot use an index.
 * Deleted users (status DELETED or {@code deleted_at} set) are never returned. All values are bind
 * parameters.
 */
@Repository
public class UserSearch {

  private final EntityManager em;

  public UserSearch(EntityManager em) {
    this.em = em;
  }

  /** SQL text and its named parameters; public so tests can EXPLAIN the exact statement. */
  public record SqlQuery(String select, String count, Map<String, Object> params) {}

  /** Ordered page of user ids plus the total match count. */
  public record Result(List<Long> ids, long total) {}

  public Result search(UserSearchCriteria criteria, int page, int size) {
    SqlQuery sql = toSql(criteria);
    Query select = bind(em.createNativeQuery(sql.select()), sql.params());
    select.setFirstResult(page * size);
    select.setMaxResults(size);
    List<Long> ids =
        ((List<?>) select.getResultList()).stream().map(o -> ((Number) o).longValue()).toList();
    long total =
        ((Number) bind(em.createNativeQuery(sql.count()), sql.params()).getSingleResult())
            .longValue();
    return new Result(ids, total);
  }

  public static SqlQuery toSql(UserSearchCriteria c) {
    Map<String, Object> params = new LinkedHashMap<>();
    StringBuilder from = new StringBuilder(" from users u");
    StringBuilder where =
        new StringBuilder(" where u.deleted_at is null and u.status <> :deletedStatus");
    params.put("deletedStatus", UserStatus.DELETED.name());
    if (c.brokerVerification() != null) {
      from.append(" join broker_profiles b on b.user_id = u.id");
      where.append(" and b.verification_status = :brokerVerification");
      params.put("brokerVerification", c.brokerVerification().name());
    }
    if (c.role() != null) {
      where.append(
          " and exists (select 1 from user_roles r where r.user_id = u.id and r.role = :role)");
      params.put("role", c.role().name());
    }
    if (c.phoneSuffix() != null) {
      where.append(" and u.phone_reversed like :phoneReversed");
      params.put("phoneReversed", new StringBuilder(c.phoneSuffix()).reverse() + "%");
    } else if (c.nameContains() != null) {
      where.append(" and u.full_name like :name escape '" + LIKE_ESCAPE + "'");
      params.put("name", "%" + escapeLike(c.nameContains()) + "%");
    }
    String order =
        c.brokerVerification() == VerificationStatus.PENDING
            ? " order by b.verification_requested_at asc, b.user_id asc"
            : " order by u.created_at desc, u.id desc";
    String filter = from.toString() + where;
    return new SqlQuery("select u.id" + filter + order, "select count(*)" + filter, params);
  }

  /**
   * Explicit LIKE escape character. Not the backslash: {@code '\\'} means one or two characters
   * depending on the {@code NO_BACKSLASH_ESCAPES} SQL mode, {@code '!'} is the same in both.
   */
  static final char LIKE_ESCAPE = '!';

  static String escapeLike(String value) {
    return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
  }

  private static Query bind(Query query, Map<String, Object> params) {
    params.forEach(query::setParameter);
    return query;
  }
}
