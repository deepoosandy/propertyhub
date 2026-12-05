package com.propertyhub.crm.domain;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;

/**
 * The broker's lead list: optional filters, three sort orders, one select + one count. Uses
 * ix_leads_owner_stage_follow_up, ix_leads_owner_city_stage or ix_leads_owner_follow_up depending
 * on the filters. All values are bind parameters.
 */
@Repository
public class LeadSearch {

  public enum Sort {
    /** Soonest next follow-up first (overdue on top), leads without one last. */
    NEXT_FOLLOW_UP,
    LAST_ACTIVITY,
    CREATED
  }

  public enum Due {
    /** Next follow-up before now. */
    OVERDUE,
    /** From now to the end of the local day. */
    TODAY,
    /** After the end of the local day. */
    UPCOMING
  }

  /**
   * @param phoneDigits digits to match inside the stored E.164 phone (null = no phone match)
   * @param nameLike lower-case LIKE pattern for the name (null = no text filter)
   * @param dayEnd end of the caller's local day (for {@link Due})
   */
  public record Criteria(
      long ownerUserId,
      boolean archived,
      LeadStage stage,
      LeadSource source,
      Long cityId,
      String nameLike,
      String phoneLike,
      Due due,
      Instant now,
      Instant dayEnd,
      Sort sort) {}

  private final EntityManager em;

  public LeadSearch(EntityManager em) {
    this.em = em;
  }

  public Page<Lead> search(Criteria c, int page, int size) {
    Map<String, Object> params = new LinkedHashMap<>();
    StringBuilder where = new StringBuilder(" from Lead l where l.ownerUserId = :owner");
    params.put("owner", c.ownerUserId());
    where.append(c.archived() ? " and l.deletedAt is not null" : " and l.deletedAt is null");
    if (c.stage() != null) {
      where.append(" and l.stage = :stage");
      params.put("stage", c.stage());
    }
    if (c.source() != null) {
      where.append(" and l.source = :source");
      params.put("source", c.source());
    }
    if (c.cityId() != null) {
      where.append(" and l.cityId = :cityId");
      params.put("cityId", c.cityId());
    }
    if (c.nameLike() != null && c.phoneLike() != null) {
      where.append(
          " and (lower(l.contactName) like :name escape '!' or l.contactPhone like :phone)");
      params.put("name", c.nameLike());
      params.put("phone", c.phoneLike());
    } else if (c.nameLike() != null) {
      where.append(" and lower(l.contactName) like :name escape '!'");
      params.put("name", c.nameLike());
    }
    if (c.due() != null) {
      switch (c.due()) {
        case OVERDUE -> where.append(" and l.nextFollowUpAt < :now");
        case TODAY -> where.append(" and l.nextFollowUpAt >= :now and l.nextFollowUpAt < :dayEnd");
        case UPCOMING -> where.append(" and l.nextFollowUpAt >= :dayEnd");
      }
      if (c.due() != Due.UPCOMING) {
        params.put("now", c.now());
      }
      if (c.due() != Due.OVERDUE) {
        params.put("dayEnd", c.dayEnd());
      }
    }
    String order =
        switch (c.sort()) {
          case NEXT_FOLLOW_UP ->
              " order by case when l.nextFollowUpAt is null then 1 else 0 end,"
                  + " l.nextFollowUpAt asc, l.id desc";
          case LAST_ACTIVITY -> " order by l.lastActivityAt desc, l.id desc";
          case CREATED -> " order by l.createdAt desc, l.id desc";
        };

    TypedQuery<Lead> select = em.createQuery("select l" + where + order, Lead.class);
    TypedQuery<Long> count = em.createQuery("select count(l)" + where, Long.class);
    params.forEach((k, v) -> {
      select.setParameter(k, v);
      count.setParameter(k, v);
    });
    long offset = (long) page * size;
    List<Lead> items = List.of();
    if (offset <= Integer.MAX_VALUE - size) {
      select.setFirstResult((int) offset);
      select.setMaxResults(size);
      items = select.getResultList();
    }
    return new PageImpl<>(items, PageRequest.of(page, size), count.getSingleResult());
  }
}
