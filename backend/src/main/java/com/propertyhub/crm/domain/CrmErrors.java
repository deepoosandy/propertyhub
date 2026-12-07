package com.propertyhub.crm.domain;

/** Stable Problem {@code code}s of the crm module. */
public final class CrmErrors {

  public static final String LISTING_NOT_FOUND = "LISTING_NOT_FOUND";
  public static final String ENQUIRY_TOO_SOON = "ENQUIRY_TOO_SOON";
  public static final String OWN_LISTING_ENQUIRY = "OWN_LISTING_ENQUIRY";
  public static final String OTP_REQUIRED = "OTP_REQUIRED";
  public static final String INVALID_PHONE = "INVALID_PHONE";
  public static final String PHONE_REQUIRED = "PHONE_REQUIRED";
  public static final String PHONE_NOT_VERIFIED = "PHONE_NOT_VERIFIED";
  public static final String RATE_LIMITED = "RATE_LIMITED";

  // ---- CRM pipeline (T-012)
  /** 403: the caller is not a broker (or not entitled to the CRM). */
  public static final String CRM_ACCESS_DENIED = "CRM_ACCESS_DENIED";

  /** 403: broker profile not VERIFIED; Problem member {@code verificationStatus}. */
  public static final String CRM_BROKER_NOT_VERIFIED = "CRM_BROKER_NOT_VERIFIED";

  public static final String LEAD_NOT_FOUND = "LEAD_NOT_FOUND";

  /** 409: live lead with this phone exists; Problem member {@code leadId} when known. */
  public static final String LEAD_DUPLICATE = "LEAD_DUPLICATE";

  /** 409: open leads already at the plan's maxOpenLeads (REQ-005 r5); Problem member limit. */
  public static final String LEAD_LIMIT_REACHED = "LEAD_LIMIT_REACHED";

  public static final String LEAD_ARCHIVED = "LEAD_ARCHIVED";
  public static final String ACTIVITY_BODY_REQUIRED = "ACTIVITY_BODY_REQUIRED";
  public static final String ACTIVITY_TYPE_NOT_ALLOWED = "ACTIVITY_TYPE_NOT_ALLOWED";
  public static final String LOST_REASON_REQUIRED = "LOST_REASON_REQUIRED";
  public static final String INVALID_LOST_REASON = "INVALID_LOST_REASON";
  public static final String CITY_NOT_FOUND = "CITY_NOT_FOUND";

  /** 400: the city is not one of the broker's operating cities. */
  public static final String CITY_NOT_SERVED = "CITY_NOT_SERVED";

  /** 400: a visit's property is neither one the lead is interested in nor the broker's listing. */
  public static final String PROPERTY_NOT_ALLOWED = "PROPERTY_NOT_ALLOWED";

  public static final String FOLLOW_UP_NOT_FOUND = "FOLLOW_UP_NOT_FOUND";
  public static final String FOLLOW_UP_CLOSED = "FOLLOW_UP_CLOSED";
  public static final String SITE_VISIT_NOT_FOUND = "SITE_VISIT_NOT_FOUND";
  public static final String SITE_VISIT_CLOSED = "SITE_VISIT_CLOSED";
  public static final String TIME_IN_PAST = "TIME_IN_PAST";
  public static final String INVALID_UPDATE = "INVALID_UPDATE";
  public static final String INVALID_RANGE = "INVALID_RANGE";
  public static final String VERSION_CONFLICT = "VERSION_CONFLICT";

  private CrmErrors() {}
}
