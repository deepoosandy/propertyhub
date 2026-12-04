package com.propertyhub.media.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.propertyhub.media.TestImages;
import com.propertyhub.media.api.MediaApi;
import com.propertyhub.media.api.MediaAssetRef;
import com.propertyhub.media.application.MediaProperties;
import com.propertyhub.media.domain.MediaAsset;
import com.propertyhub.media.domain.MediaAssetRepository;
import com.propertyhub.media.domain.MediaStatus;
import com.propertyhub.support.AbstractIntegrationTest;
import com.propertyhub.support.IntegrationTestConfig.CapturingOtpSender;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Full upload against MySQL: auth, processing, local storage, dedup and the MediaApi facade. */
@Testcontainers(disabledWithoutDocker = true)
class MediaUploadIntegrationTest extends AbstractIntegrationTest {

  private static final String PHONE = "+919822200001";

  @Autowired private MockMvc mvc;
  @Autowired private ObjectMapper json;
  @Autowired private CapturingOtpSender otpSender;
  @Autowired private MediaAssetRepository assets;
  @Autowired private MediaApi mediaApi;
  @Autowired private MediaProperties properties;

  private String login() throws Exception {
    JsonNode challenge =
        json.readTree(
            mvc.perform(
                    post("/api/v1/auth/otp/request")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + PHONE + "\",\"purpose\":\"LOGIN\"}"))
                .andExpect(status().isAccepted())
                .andReturn()
                .getResponse()
                .getContentAsString());
    JsonNode tokens =
        json.readTree(
            mvc.perform(
                    post("/api/v1/auth/otp/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                            "{\"challengeId\":\""
                                + challenge.get("challengeId").asText()
                                + "\",\"code\":\""
                                + otpSender.lastCode(PHONE)
                                + "\"}"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString());
    return "Bearer " + tokens.get("accessToken").asText();
  }

  private static MockMultipartFile file(String name, byte[] bytes) {
    // Declared type deliberately wrong: detection must use the content.
    return new MockMultipartFile("file", name, "application/octet-stream", bytes);
  }

  @Test
  void uploadStoresOrientedVariantsAndDeduplicates() throws Exception {
    mvc.perform(multipart("/api/v1/media").file(file("a.jpg", TestImages.jpeg(10, 10))))
        .andExpect(status().isUnauthorized());

    String bearer = login();
    byte[] upload = TestImages.withExif(TestImages.jpeg(1600, 800), 6);

    JsonNode created =
        json.readTree(
            mvc.perform(
                    multipart("/api/v1/media")
                        .file(file("photo.heic", upload))
                        .header("Authorization", bearer))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.width").value(800))
                .andExpect(jsonPath("$.height").value(1600))
                .andReturn()
                .getResponse()
                .getContentAsString());
    String id = created.get("id").asText();

    MediaAsset asset = assets.findByPublicIdInAndStatus(List.of(id), MediaStatus.PROCESSED).get(0);
    assertThat(asset.getMimeType()).isEqualTo("image/jpeg");
    assertThat(asset.getSizeBytes()).isEqualTo(upload.length);
    assertThat(asset.getStorageKey()).matches("\\d{4}/\\d{2}/" + id);
    assertThat(asset.getVariants()).containsOnlyKeys("thumb", "card", "large");
    assertThat(created.get("urls").get("large").asText())
        .isEqualTo("/media/" + asset.getStorageKey() + "/large.jpg");

    Path root = Path.of(properties.storageRoot());
    BufferedImage large =
        ImageIO.read(
            new ByteArrayInputStream(
                Files.readAllBytes(root.resolve(asset.getVariants().get("large")))));
    assertThat(large.getWidth()).isEqualTo(800);
    assertThat(large.getHeight()).isEqualTo(1600);
    BufferedImage thumb = ImageIO.read(root.resolve(asset.getVariants().get("thumb")).toFile());
    assertThat(thumb.getWidth()).isEqualTo(320);
    try (var stored = Files.list(root.resolve(asset.getStorageKey()))) {
      assertThat(stored.map(p -> p.getFileName().toString()))
          .containsExactlyInAnyOrder("thumb.jpg", "card.jpg", "large.jpg");
    }

    mvc.perform(
            multipart("/api/v1/media")
                .file(file("again.jpg", upload))
                .header("Authorization", bearer))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.id").value(id));
    assertThat(
            assets.findAll().stream()
                .filter(a -> a.getChecksumSha256().equals(asset.getChecksumSha256())))
        .hasSize(1);

    List<MediaAssetRef> refs = mediaApi.findByPublicIds(List.of(id, "01UNKNOWN0000000000000000X"));
    assertThat(refs)
        .singleElement()
        .satisfies(ref -> {
          assertThat(ref.ownerUserId()).isEqualTo(asset.getOwnerUserId());
          assertThat(ref.urls().thumb()).endsWith("/thumb.jpg");
        });
    assertThat(mediaApi.findByIds(List.of(asset.getId()))).hasSize(1);

    mvc.perform(
            multipart("/api/v1/media")
                .file(file("photo.jpg", TestImages.HEIC_HEADER))
                .header("Authorization", bearer))
        .andExpect(status().isUnsupportedMediaType())
        .andExpect(jsonPath("$.code").value("MEDIA_UNSUPPORTED_TYPE"));
  }
}
