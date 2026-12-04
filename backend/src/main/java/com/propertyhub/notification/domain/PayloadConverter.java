package com.propertyhub.notification.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.util.LinkedHashMap;
import java.util.Map;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Template variables as a JSON object of strings. */
@Converter
public class PayloadConverter implements AttributeConverter<Map<String, String>, String> {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final TypeReference<LinkedHashMap<String, String>> TYPE = new TypeReference<>() {};

  @Override
  public String convertToDatabaseColumn(Map<String, String> payload) {
    return payload == null || payload.isEmpty() ? null : JSON.writeValueAsString(payload);
  }

  @Override
  public Map<String, String> convertToEntityAttribute(String json) {
    return json == null || json.isBlank() ? Map.of() : JSON.readValue(json, TYPE);
  }
}
