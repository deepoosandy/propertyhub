package com.propertyhub.location.application;

public record AdminCityView(
    String id,
    String name,
    String slug,
    String state,
    boolean active,
    long localityCount,
    long activeLocalityCount) {}
