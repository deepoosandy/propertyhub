package com.propertyhub.media.application;

import com.propertyhub.shared.web.ApiException;
import org.springframework.http.HttpStatus;

/** All image-processing slots stayed busy for the whole wait timeout (503, safe to retry). */
public class MediaBusyException extends ApiException {

  public static final String CODE = "MEDIA_BUSY";

  public MediaBusyException() {
    super(HttpStatus.SERVICE_UNAVAILABLE, CODE, "Image processing is busy; try again shortly");
  }
}
