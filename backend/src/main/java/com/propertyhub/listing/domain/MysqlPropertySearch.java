package com.propertyhub.listing.domain;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Repository;

/**
 * {@link PropertySearchPort} on MySQL: structured filters hit {@code idx_search_main} (or {@code
 * idx_search_locality} with a locality filter), free text uses {@code ft_title_desc} in natural
 * language mode. All values are bind parameters.
 */
@Repository
public class MysqlPropertySearch implements PropertySearchPort {

  private static final String MATCH =
      "match(p.title, p.description) against (:text in natural language mode)";

  private final EntityManager em;

  public MysqlPropertySearch(EntityManager em) {
    this.em = em;
  }

  /** SQL text and its named parameters; public so tests can EXPLAIN the exact statement. */
  public record SqlQuery(String select, String count, Map<String, Object> params) {}

  @Override
  public SearchResult search(SearchCriteria criteria, int page, int size) {
    SqlQuery sql = toSql(criteria);
    long offset = (long) page * size;
    List<Long> ids = List.of();
    if (offset <= Integer.MAX_VALUE - size) {
      Query select = bind(em.createNativeQuery(sql.select()), sql.params());
      select.setFirstResult((int) offset);
      select.setMaxResults(size);
      ids = ((List<?>) select.getResultList()).stream().map(o -> ((Number) o).longValue()).toList();
    }
    long total =
        ((Number) bind(em.createNativeQuery(sql.count()), sql.params()).getSingleResult())
            .longValue();
    return new SearchResult(ids, total);
  }

  public static SqlQuery toSql(SearchCriteria c) {
    Map<String, Object> params = new LinkedHashMap<>();
    StringBuilder where =
        new StringBuilder(
            " from properties p where p.city_id = :cityId and p.status = :status"
                + " and p.deleted_at is null");
    params.put("cityId", c.cityId());
    params.put("status", PropertyStatus.ACTIVE.name());
    if (!c.localityIds().isEmpty()) {
      where.append(" and p.locality_id in (:localityIds)");
      params.put("localityIds", List.copyOf(c.localityIds()));
    } else if (!c.hiddenLocalityIds().isEmpty()) {
      where.append(" and (p.locality_id is null or p.locality_id not in (:hiddenLocalityIds))");
      params.put("hiddenLocalityIds", c.hiddenLocalityIds().stream().sorted().toList());
    }
    if (c.transactionType() != null) {
      where.append(" and p.transaction_type = :transactionType");
      params.put("transactionType", c.transactionType().name());
    }
    if (!c.propertyTypes().isEmpty()) {
      where.append(" and p.property_type in (:propertyTypes)");
      params.put("propertyTypes", c.propertyTypes().stream().map(Enum::name).sorted().toList());
    }
    if (c.minPrice() != null) {
      where.append(" and p.price >= :minPrice");
      params.put("minPrice", c.minPrice());
    }
    if (c.maxPrice() != null) {
      where.append(" and p.price <= :maxPrice");
      params.put("maxPrice", c.maxPrice());
    }
    if (!c.bedrooms().isEmpty()) {
      where.append(" and p.bedrooms in (:bedrooms)");
      params.put("bedrooms", c.bedrooms().stream().sorted().toList());
    }
    if (c.minAreaSqft() != null) {
      where.append(" and p.area_sqft >= :minArea");
      params.put("minArea", c.minAreaSqft());
    }
    if (c.maxAreaSqft() != null) {
      where.append(" and p.area_sqft <= :maxArea");
      params.put("maxArea", c.maxAreaSqft());
    }
    if (c.furnishing() != null) {
      where.append(" and p.furnishing = :furnishing");
      params.put("furnishing", c.furnishing().name());
    }
    if (c.posterType() != null) {
      where.append(" and p.poster_type = :posterType");
      params.put("posterType", c.posterType().name());
    }
    boolean text = c.text() != null;
    if (text) {
      where.append(" and ").append(MATCH);
      params.put("text", c.text());
    }
    String newest = "p.published_at desc, p.id desc";
    String order =
        switch (c.sort()) {
          case RELEVANCE -> text ? MATCH + " desc, " + newest : newest;
          case NEWEST -> newest;
          case PRICE_ASC -> "p.price asc, " + newest;
          case PRICE_DESC -> "p.price desc, " + newest;
        };
    return new SqlQuery(
        "select p.id" + where + " order by " + order, "select count(*)" + where, params);
  }

  private static Query bind(Query query, Map<String, Object> params) {
    params.forEach(query::setParameter);
    return query;
  }
}
