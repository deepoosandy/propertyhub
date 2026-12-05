package com.propertyhub.listing.domain;

/** Stable Problem Details codes of the listing module (clients rely on them). */
public final class ListingErrors {

  public static final String LISTING_NOT_FOUND = "LISTING_NOT_FOUND";
  public static final String INVALID_STATUS_TRANSITION = "INVALID_STATUS_TRANSITION";
  public static final String LISTING_NOT_EDITABLE = "LISTING_NOT_EDITABLE";
  public static final String LISTING_LIMIT_REACHED = "LISTING_LIMIT_REACHED";
  public static final String BROKER_NOT_VERIFIED = "BROKER_NOT_VERIFIED";
  public static final String VERSION_REQUIRED = "VERSION_REQUIRED";
  public static final String VERSION_CONFLICT = "VERSION_CONFLICT";
  public static final String CITY_NOT_FOUND = "CITY_NOT_FOUND";
  public static final String LOCALITY_NOT_FOUND = "LOCALITY_NOT_FOUND";
  public static final String AREA_UNIT_NOT_SUPPORTED = "AREA_UNIT_NOT_SUPPORTED";
  public static final String AREA_OUT_OF_RANGE = "AREA_OUT_OF_RANGE";
  public static final String INVALID_AMENITY = "INVALID_AMENITY";
  public static final String MEDIA_NOT_OWNED = "MEDIA_NOT_OWNED";
  public static final String DUPLICATE_MEDIA = "DUPLICATE_MEDIA";
  public static final String MULTIPLE_COVERS = "MULTIPLE_COVERS";
  public static final String INVALID_ATTRIBUTES = "INVALID_ATTRIBUTES";
  public static final String SELF_MODERATION_NOT_ALLOWED = "SELF_MODERATION_NOT_ALLOWED";
  public static final String INVALID_RANGE = "INVALID_RANGE";
  public static final String SHORTLIST_FULL = "SHORTLIST_FULL";

  private ListingErrors() {}
}
