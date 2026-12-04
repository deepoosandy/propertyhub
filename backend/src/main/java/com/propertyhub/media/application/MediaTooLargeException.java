package com.propertyhub.media.application;

import com.propertyhub.shared.web.ApiException;
import org.springframework.http.HttpStatus;

/** File bigger than the upload limit, or too many pixels to decode safely (413). */
public class MediaTooLargeException extends ApiException {

  public static final String CODE = "MEDIA_TOO_LARGE";

  public MediaTooLargeException(String detail) {
    super(HttpStatus.PAYLOAD_TOO_LARGE, CODE, detail);
  }
}
