package com.propertyhub.media.application;

import com.propertyhub.shared.web.ApiException;
import org.springframework.http.HttpStatus;

/** Content is not a JPEG, PNG or WebP image (415). */
public class UnsupportedMediaException extends ApiException {

  public static final String CODE = "MEDIA_UNSUPPORTED_TYPE";

  public UnsupportedMediaException() {
    super(HttpStatus.UNSUPPORTED_MEDIA_TYPE, CODE, "Only JPEG, PNG and WebP images are accepted");
  }
}
