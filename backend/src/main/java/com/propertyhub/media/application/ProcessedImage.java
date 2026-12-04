package com.propertyhub.media.application;

import java.util.Map;

/**
 * Result of processing an upload: source type, oriented source size and encoded JPEG variants
 * (variant name -> bytes, in configuration order).
 */
public record ProcessedImage(
    String mimeType, int width, int height, Map<String, byte[]> variants) {}
