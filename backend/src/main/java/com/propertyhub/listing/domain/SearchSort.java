package com.propertyhub.listing.domain;

/** Search result order (contract {@code GET /properties} {@code sort}). */
public enum SearchSort {
  /** Full-text score when there is a text query, otherwise the same as NEWEST. */
  RELEVANCE,
  NEWEST,
  PRICE_ASC,
  PRICE_DESC
}
