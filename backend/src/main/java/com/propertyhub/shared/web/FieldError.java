package com.propertyhub.shared.web;

/** Entry of the Problem {@code errors} array. */
public record FieldError(String field, String code, String message) {}
