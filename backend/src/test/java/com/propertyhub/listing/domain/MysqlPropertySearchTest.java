package com.propertyhub.listing.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.propertyhub.listing.domain.MysqlPropertySearch.SqlQuery;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class MysqlPropertySearchTest {

  private static SearchCriteria criteria(String text, SearchSort sort) {
    return new SearchCriteria(
        1L, null, Set.of(5L, 4L), null, null, null, null, null, null, null, null, null, text, sort);
  }

  @Test
  void onlyCityActiveAndNotInInactiveLocalitiesByDefault() {
    SqlQuery sql = MysqlPropertySearch.toSql(criteria(null, null));
    assertThat(sql.select())
        .isEqualTo(
            "select p.id from properties p where p.city_id = :cityId and p.status = :status"
                + " and p.deleted_at is null"
                + " and (p.locality_id is null or p.locality_id not in (:hiddenLocalityIds))"
                + " order by p.published_at desc, p.id desc");
    assertThat(sql.count())
        .startsWith("select count(*) from properties p where")
        .doesNotContain("order");
    assertThat(sql.params())
        .containsOnlyKeys("cityId", "status", "hiddenLocalityIds")
        .containsEntry("status", "ACTIVE")
        .containsEntry("hiddenLocalityIds", List.of(4L, 5L));
  }

  @Test
  void everyFilterIsABindParameter() {
    SearchCriteria c =
        new SearchCriteria(
            1L,
            Set.of(10L),
            Set.of(4L),
            TransactionType.RENT,
            Set.of(PropertyType.VILLA, PropertyType.APARTMENT),
            100L,
            200L,
            Set.of(3, 2),
            new BigDecimal("500"),
            new BigDecimal("900"),
            Furnishing.FURNISHED,
            PosterType.OWNER,
            "corner flat",
            SearchSort.PRICE_ASC);
    SqlQuery sql = MysqlPropertySearch.toSql(c);
    assertThat(sql.select())
        .contains(
            "p.locality_id in (:localityIds)",
            "p.transaction_type = :transactionType",
            "p.property_type in (:propertyTypes)",
            "p.price >= :minPrice",
            "p.price <= :maxPrice",
            "p.bedrooms in (:bedrooms)",
            "p.area_sqft >= :minArea",
            "p.area_sqft <= :maxArea",
            "p.furnishing = :furnishing",
            "p.poster_type = :posterType",
            "against (:text in natural language mode)")
        .endsWith("order by p.price asc, p.published_at desc, p.id desc")
        .doesNotContain("corner", "like", "hiddenLocalityIds");
    assertThat(sql.params())
        .containsEntry("propertyTypes", List.of("APARTMENT", "VILLA"))
        .containsEntry("bedrooms", List.of(2, 3))
        .containsEntry("text", "corner flat");
  }

  @Test
  void relevanceUsesTextScoreOnlyWithText() {
    assertThat(MysqlPropertySearch.toSql(criteria("flat", SearchSort.RELEVANCE)).select())
        .endsWith(
            "order by match(p.title, p.description) against (:text in natural language mode)"
                + " desc, p.published_at desc, p.id desc");
    assertThat(MysqlPropertySearch.toSql(criteria(null, SearchSort.RELEVANCE)).select())
        .endsWith("order by p.published_at desc, p.id desc");
    assertThat(MysqlPropertySearch.toSql(criteria(null, SearchSort.PRICE_DESC)).select())
        .endsWith("order by p.price desc, p.published_at desc, p.id desc");
  }
}
