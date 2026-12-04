package com.propertyhub.location.application;

public record AdminLocalityView(
    String id, String name, String slug, String pincode, boolean active) {}
