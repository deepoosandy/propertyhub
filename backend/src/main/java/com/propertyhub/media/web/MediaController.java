package com.propertyhub.media.web;

import com.propertyhub.media.application.MediaService;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.ApiPaths;
import com.propertyhub.shared.web.BadRequestException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping(ApiPaths.BASE + "/media")
public class MediaController {

  static final String MEDIA_EMPTY = "MEDIA_EMPTY";

  private final MediaService media;

  public MediaController(MediaService media) {
    this.media = media;
  }

  /** The declared Content-Type and file name are ignored; the type is detected from the bytes. */
  @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  public MediaAssetResponse upload(
      CurrentUser user, @RequestPart(value = "file", required = false) MultipartFile file) {
    if (file == null || file.isEmpty()) {
      throw new BadRequestException(MEDIA_EMPTY, "The uploaded file is empty");
    }
    return MediaAssetResponse.from(media.uploadImage(user.publicId(), file.getSize(), file));
  }
}
