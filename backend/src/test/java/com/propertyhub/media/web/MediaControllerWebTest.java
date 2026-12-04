package com.propertyhub.media.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.media.api.MediaAssetRef;
import com.propertyhub.media.api.MediaUrls;
import com.propertyhub.media.application.MediaService;
import com.propertyhub.media.application.UnsupportedMediaException;
import com.propertyhub.support.WebSecurityTestConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(MediaController.class)
@Import(WebSecurityTestConfig.class)
@ActiveProfiles("test")
class MediaControllerWebTest {

  private static final MockMultipartFile FILE =
      new MockMultipartFile("file", "house.jpg", "image/jpeg", new byte[] {1, 2, 3});
  private static final MediaAssetRef REF =
      new MediaAssetRef(
          7L,
          "01MEDIA",
          42L,
          new MediaUrls("/media/a/thumb.jpg", "/media/a/card.jpg", "/media/a/large.jpg"),
          800,
          600);

  @Autowired private MockMvc mvc;
  @MockitoBean private MediaService media;

  private static JwtRequestPostProcessor as(String role) {
    return jwt()
        .jwt(j -> j.subject("01USER"))
        .authorities(new SimpleGrantedAuthority("ROLE_" + role));
  }

  @Test
  void anonymousIsUnauthorized() throws Exception {
    mvc.perform(multipart("/api/v1/media").file(FILE))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    verifyNoInteractions(media);
  }

  @ParameterizedTest
  @ValueSource(strings = {"USER", "BROKER", "MODERATOR", "ADMIN"})
  void anyAuthenticatedUserCanUpload(String role) throws Exception {
    when(media.uploadImage(eq("01USER"), eq(3L), any())).thenReturn(REF);

    mvc.perform(multipart("/api/v1/media").file(FILE).with(as(role)))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.id").value("01MEDIA"))
        .andExpect(jsonPath("$.urls.thumb").value("/media/a/thumb.jpg"))
        .andExpect(jsonPath("$.urls.card").value("/media/a/card.jpg"))
        .andExpect(jsonPath("$.urls.large").value("/media/a/large.jpg"))
        .andExpect(jsonPath("$.width").value(800))
        .andExpect(jsonPath("$.height").value(600))
        .andExpect(jsonPath("$.ownerUserId").doesNotExist());
  }

  @Test
  void unsupportedTypeIsProblem415() throws Exception {
    when(media.uploadImage(eq("01USER"), anyLong(), any()))
        .thenThrow(new UnsupportedMediaException());

    mvc.perform(multipart("/api/v1/media").file(FILE).with(as("USER")))
        .andExpect(status().isUnsupportedMediaType())
        .andExpect(jsonPath("$.code").value("MEDIA_UNSUPPORTED_TYPE"));
  }

  @Test
  void missingFilePartIsBadRequest() throws Exception {
    mvc.perform(multipart("/api/v1/media").with(as("USER")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("MEDIA_EMPTY"));
    mvc.perform(
            multipart("/api/v1/media")
                .file(new MockMultipartFile("file", "e.jpg", "image/jpeg", new byte[0]))
                .with(as("USER")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("MEDIA_EMPTY"));
    verifyNoInteractions(media);
  }
}
