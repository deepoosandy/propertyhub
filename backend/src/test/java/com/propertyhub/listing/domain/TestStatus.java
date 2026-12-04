package com.propertyhub.listing.domain;

import java.lang.reflect.Field;

/** Puts a listing in a status that only moderation (T-008) or jobs can reach. Tests only. */
public final class TestStatus {

  private TestStatus() {}

  public static void force(Property property, PropertyStatus status) {
    try {
      Field field = Property.class.getDeclaredField("status");
      field.setAccessible(true);
      field.set(property, status);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }
}
