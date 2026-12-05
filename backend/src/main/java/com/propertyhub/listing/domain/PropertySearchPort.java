package com.propertyhub.listing.domain;

import java.util.List;

/**
 * Public listing search (ADR-007). Implemented on MySQL indexes and FULLTEXT today; a search engine
 * can replace the implementation without touching callers.
 */
public interface PropertySearchPort {

  /** One page of matching listing ids in result order, plus the total match count. */
  SearchResult search(SearchCriteria criteria, int page, int size);

  record SearchResult(List<Long> ids, long total) {}
}
