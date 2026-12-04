package com.propertyhub.media.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.media.TestImages;
import com.propertyhub.media.application.MediaProperties;
import com.propertyhub.media.domain.MediaAsset;
import com.propertyhub.media.domain.MediaAssetRepository;
import com.propertyhub.media.domain.MediaStatus;
import com.propertyhub.support.AbstractIntegrationTest;
import com.propertyhub.support.IntegrationTestConfig.CapturingOtpSender;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * QA edge cases against MySQL + real migrations: metadata on disk, cross-owner dedup, the 10 MB
 * boundary and schema CHECK constraints of the media and listing tables.
 */
@Testcontainers(disabledWithoutDocker = true)
class MediaEdgeCasesIntegrationTest extends AbstractIntegrationTest {

  private static final int TEN_MB = 10 * 1024 * 1024;
  private static final String GPS_MARKER = "GPSMARKER-26.8467N-80.9462E";

  @Autowired private MockMvc mvc;
  @Autowired private ObjectMapper json;
  @Autowired private CapturingOtpSender otpSender;
  @Autowired private MediaAssetRepository assets;
  @Autowired private MediaProperties properties;
  @Autowired private JdbcTemplate jdbc;

  /**
   * Own client IP so the shared in-memory OTP rate limits of other test classes don't interfere.
   */
  private static RequestPostProcessor ip(String address) {
    return request -> {
      request.setRemoteAddr(address);
      return request;
    };
  }

  private String login(String phone) throws Exception {
    JsonNode challenge =
        json.readTree(
            mvc.perform(
                    post("/api/v1/auth/otp/request")
                        .with(ip("10.77.0.1"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + phone + "\",\"purpose\":\"LOGIN\"}"))
                .andExpect(status().isAccepted())
                .andReturn()
                .getResponse()
                .getContentAsString());
    JsonNode tokens =
        json.readTree(
            mvc.perform(
                    post("/api/v1/auth/otp/verify")
                        .with(ip("10.77.0.1"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                            "{\"challengeId\":\""
                                + challenge.get("challengeId").asText()
                                + "\",\"code\":\""
                                + otpSender.lastCode(phone)
                                + "\"}"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString());
    return "Bearer " + tokens.get("accessToken").asText();
  }

  private static MockMultipartFile file(byte[] bytes) {
    return new MockMultipartFile("file", "upload.bin", "application/octet-stream", bytes);
  }

  private JsonNode upload(String bearer, byte[] bytes) throws Exception {
    return json.readTree(
        mvc.perform(multipart("/api/v1/media").file(file(bytes)).header("Authorization", bearer))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString());
  }

  private MediaAsset asset(String publicId) {
    return assets.findByPublicIdInAndStatus(List.of(publicId), MediaStatus.PROCESSED).get(0);
  }

  /** Unique pixels per test so dedup from other tests never kicks in. */
  private static byte[] uniqueJpeg(int width, int height, int seed) {
    BufferedImage image = TestImages.split(width, height);
    image.setRGB(0, 0, 0x010203 * (seed % 80 + 1));
    return TestImages.encode(image, "jpeg");
  }

  @Test
  void identicalBytesFromAnotherUserGetTheirOwnAsset() throws Exception {
    String alice = login("+919822200101");
    String bob = login("+919822200102");
    byte[] bytes = uniqueJpeg(700, 400, 11);

    String aliceId = upload(alice, bytes).get("id").asText();
    String bobId = upload(bob, bytes).get("id").asText();
    String aliceAgain = upload(alice, bytes).get("id").asText();

    assertThat(bobId).isNotEqualTo(aliceId);
    assertThat(aliceAgain).isEqualTo(aliceId);
    MediaAsset a = asset(aliceId);
    MediaAsset b = asset(bobId);
    assertThat(a.getOwnerUserId()).isNotEqualTo(b.getOwnerUserId());
    assertThat(a.getChecksumSha256()).isEqualTo(b.getChecksumSha256());
    assertThat(a.getStorageKey()).isNotEqualTo(b.getStorageKey());
    assertThat(
            assets.findAll().stream()
                .filter(x -> x.getChecksumSha256().equals(a.getChecksumSha256())))
        .hasSize(2);
  }

  @Test
  void storedVariantsCarryNoGpsOrOtherMetadataAndOriginalIsNotKept() throws Exception {
    String bearer = login("+919822200103");
    byte[] upload = withGps(uniqueJpeg(1500, 1000, 12));
    assertThat(new String(upload, StandardCharsets.ISO_8859_1)).contains(GPS_MARKER);

    String id = upload(bearer, upload).get("id").asText();
    MediaAsset asset = asset(id);
    Path dir = Path.of(properties.storageRoot()).resolve(asset.getStorageKey());

    try (var files = Files.list(dir)) {
      List<Path> stored = files.toList();
      assertThat(stored.stream().map(p -> p.getFileName().toString()))
          .containsExactlyInAnyOrder("thumb.jpg", "card.jpg", "large.jpg");
      for (Path p : stored) {
        byte[] content = Files.readAllBytes(p);
        assertThat(Arrays.equals(content, upload)).as("original stored as %s", p).isFalse();
        String text = new String(content, StandardCharsets.ISO_8859_1);
        assertThat(text).as(p.toString()).doesNotContain(GPS_MARKER).doesNotContain("Exif");
        assertThat(hasAppnOrComSegment(content)).as(p.toString()).isFalse();
      }
    }
    assertThat(widthOf(dir.resolve("large.jpg"))).isEqualTo(1280);
    assertThat(widthOf(dir.resolve("card.jpg"))).isEqualTo(640);
    assertThat(widthOf(dir.resolve("thumb.jpg"))).isEqualTo(320);
  }

  @Test
  void smallImageIsStoredAtItsOwnSizeForEveryVariant() throws Exception {
    String bearer = login("+919822200104");
    String id = upload(bearer, uniqueJpeg(240, 120, 13)).get("id").asText();
    MediaAsset asset = asset(id);
    Path dir = Path.of(properties.storageRoot()).resolve(asset.getStorageKey());

    for (String v : List.of("thumb", "card", "large")) {
      assertThat(widthOf(dir.resolve(v + ".jpg"))).as(v).isEqualTo(240);
    }
  }

  @Test
  void exactlyTenMegabytesIsAcceptedAndOneByteMoreIsRejected() throws Exception {
    String bearer = login("+919822200105");
    byte[] exact = padTo(uniqueJpeg(400, 300, 14), TEN_MB);
    assertThat(exact).hasSize(TEN_MB);

    mvc.perform(multipart("/api/v1/media").file(file(exact)).header("Authorization", bearer))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.width").value(400));

    byte[] over = padTo(uniqueJpeg(400, 300, 15), TEN_MB + 1);
    mvc.perform(multipart("/api/v1/media").file(file(over)).header("Authorization", bearer))
        .andExpect(status().isPayloadTooLarge())
        .andExpect(jsonPath("$.code").value("MEDIA_TOO_LARGE"));
  }

  @Test
  void decompressionBombIsRejectedWithoutStoringAnything() throws Exception {
    String bearer = login("+919822200106");
    long before = assets.count();

    mvc.perform(
            multipart("/api/v1/media")
                .file(file(TestImages.pngHeaderOnly(20_000, 20_000)))
                .header("Authorization", bearer))
        .andExpect(status().isPayloadTooLarge())
        .andExpect(jsonPath("$.code").value("MEDIA_TOO_LARGE"));
    assertThat(assets.count()).isEqualTo(before);
  }

  @Test
  void emptyFileIsBadRequest() throws Exception {
    String bearer = login("+919822200107");
    mvc.perform(multipart("/api/v1/media").file(file(new byte[0])).header("Authorization", bearer))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("MEDIA_EMPTY"));
  }

  @Test
  void invalidBearerTokenIsUnauthorized() throws Exception {
    mvc.perform(
            multipart("/api/v1/media")
                .file(file(TestImages.jpeg(10, 10)))
                .header("Authorization", "Bearer not-a-jwt"))
        .andExpect(status().isUnauthorized());
  }

  // ------------------------------------------------------------------ schema CHECK constraints

  private void insertMedia(String publicId, String kind, String status, long size) {
    jdbc.update(
        "INSERT INTO media_assets (public_id, owner_user_id, kind, storage_key, mime_type,"
            + " size_bytes, checksum_sha256, status) VALUES (?, 1, ?, ?, 'image/jpeg', ?, ?, ?)",
        publicId,
        kind,
        "qa/" + publicId,
        size,
        "0".repeat(64),
        status);
  }

  @Test
  void mediaAssetsAcceptValidRowAndDefaultsToUploaded() {
    String id = "01QAVALID0000000000000000A";
    jdbc.update(
        "INSERT INTO media_assets (public_id, owner_user_id, kind, storage_key, mime_type,"
            + " size_bytes, checksum_sha256) VALUES (?, 1, 'IMAGE', ?, 'image/jpeg', 1, ?)",
        id,
        "qa/" + id,
        "0".repeat(64));
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM media_assets WHERE public_id = ?", String.class, id))
        .isEqualTo("UPLOADED");
    jdbc.update("DELETE FROM media_assets WHERE public_id = ?", id);
  }

  @ParameterizedTest
  @ValueSource(strings = {"VIDEO", "AUDIO", ""})
  void mediaKindCheckRejectsUnknownValues(String kind) {
    assertThatThrownBy(
            () -> insertMedia("01QAKIND00000000000000000" + kind.length(), kind, "PROCESSED", 1))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("ck_media_assets_kind");
  }

  @ParameterizedTest
  @ValueSource(strings = {"DELETED", "ACTIVE"})
  void mediaStatusCheckRejectsUnknownValues(String status) {
    assertThatThrownBy(() ->
            insertMedia("01QASTATUS000000000000000" + status.length() % 10, "IMAGE", status, 1))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("ck_media_assets_status");
  }

  @Test
  void mediaSizeMustBePositive() {
    assertThatThrownBy(() -> insertMedia("01QASIZE00000000000000000Z", "IMAGE", "PROCESSED", 0))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("ck_media_assets_size");
  }

  @Test
  void duplicateStorageKeyIsRejected() {
    insertMedia("01QADUPKEY0000000000000001", "IMAGE", "PROCESSED", 1);
    try {
      assertThatThrownBy(() ->
              jdbc.update(
                  "INSERT INTO media_assets (public_id, owner_user_id, kind, storage_key,"
                      + " mime_type, size_bytes, checksum_sha256) VALUES"
                      + " ('01QADUPKEY0000000000000002', 1, 'IMAGE',"
                      + " 'qa/01QADUPKEY0000000000000001', 'image/jpeg', 1, ?)",
                  "0".repeat(64)))
          .isInstanceOf(DataAccessException.class)
          .hasMessageContaining("uk_media_assets_storage_key");
    } finally {
      jdbc.update("DELETE FROM media_assets WHERE public_id LIKE '01QADUPKEY%'");
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "poster_type=AGENT:ck_properties_poster_type",
        "transaction_type=LEASE:ck_properties_transaction_type",
        "property_type=CASTLE:ck_properties_property_type",
        "status=LIVE:ck_properties_status",
        "area_unit=HECTARE:ck_properties_area_unit",
        "furnishing=PARTLY:ck_properties_furnishing",
        "facing=X:ck_properties_facing",
        "possession_status=SOON:ck_properties_possession",
        "price=0:ck_properties_price",
        "area_sqft=0:ck_properties_area",
        "bedrooms=21:ck_properties_rooms",
        "pincode=012345:ck_properties_pincode",
        "pincode=22600A:ck_properties_pincode"
      })
  void propertyChecksRejectBadValues(String spec) {
    String column = spec.substring(0, spec.indexOf('='));
    String value = spec.substring(spec.indexOf('=') + 1, spec.indexOf(':'));
    String constraint = spec.substring(spec.indexOf(':') + 1);
    assertThatThrownBy(() -> insertPropertyOverriding(column, value))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining(constraint);
  }

  @Test
  void propertyValidRowIsAccepted() {
    insertPropertyOverriding("pincode", "226001");
    insertPropertyOverriding("status", "PENDING_REVIEW");
  }

  /** Inserts a minimal valid property with one column overridden, then removes it. */
  private void insertPropertyOverriding(String column, String value) {
    java.util.Map<String, Object> row = new java.util.LinkedHashMap<>();
    row.put("public_id", "01QAPROP000000000000000000");
    row.put("slug", "qa-slug");
    row.put("posted_by_user_id", 1);
    row.put("poster_type", "OWNER");
    row.put("transaction_type", "SALE");
    row.put("property_type", "APARTMENT");
    row.put("title", "QA");
    row.put("city_id", 1);
    row.put("price", 100);
    row.put("area_value", 10);
    row.put("area_unit", "SQFT");
    row.put("area_sqft", 10);
    row.put(column, value);
    String sql =
        "INSERT INTO properties (%s) VALUES (%s)"
            .formatted(
                String.join(", ", row.keySet()),
                String.join(", ", java.util.Collections.nCopies(row.size(), "?")));
    try {
      jdbc.update(sql, row.values().toArray());
    } finally {
      jdbc.update("DELETE FROM properties WHERE public_id = '01QAPROP000000000000000000'");
    }
  }

  // ------------------------------------------------------------------ helpers

  private static int widthOf(Path jpeg) throws IOException {
    return ImageIO.read(jpeg.toFile()).getWidth();
  }

  /** True when the JPEG has any APP1-APP15 or COM marker before the image data. */
  private static boolean hasAppnOrComSegment(byte[] jpeg) {
    int i = 2;
    while (i + 4 <= jpeg.length && (jpeg[i] & 0xFF) == 0xFF) {
      int marker = jpeg[i + 1] & 0xFF;
      if ((marker >= 0xE1 && marker <= 0xEF) || marker == 0xFE) {
        return true;
      }
      if (marker == 0xDA) {
        return false;
      }
      i += 2 + (((jpeg[i + 2] & 0xFF) << 8) | (jpeg[i + 3] & 0xFF));
    }
    return false;
  }

  /** Inserts an EXIF APP1 whose GPS IFD has a GPSMapDatum ASCII value (a recognizable marker). */
  private static byte[] withGps(byte[] jpeg) {
    byte[] marker = GPS_MARKER.getBytes(StandardCharsets.ISO_8859_1);
    int gpsIfd = 8 + 2 + 12 + 4;
    int datum = gpsIfd + 2 + 12 + 4;
    ByteBuffer tiff = ByteBuffer.allocate(datum + marker.length + 1);
    tiff.put(new byte[] {'M', 'M', 0, 42}).putInt(8);
    tiff.putShort((short) 1).putShort((short) 0x8825).putShort((short) 4).putInt(1).putInt(gpsIfd);
    tiff.putInt(0);
    tiff.putShort((short) 1).putShort((short) 0x0012).putShort((short) 2);
    tiff.putInt(marker.length + 1).putInt(datum);
    tiff.putInt(0);
    tiff.put(marker).put((byte) 0);
    byte[] exifId = "Exif\0\0".getBytes(StandardCharsets.ISO_8859_1);
    int length = 2 + exifId.length + tiff.capacity();
    var out = new java.io.ByteArrayOutputStream();
    out.write(jpeg, 0, 2);
    out.write(0xFF);
    out.write(0xE1);
    out.write(length >> 8);
    out.write(length & 0xFF);
    out.writeBytes(exifId);
    out.writeBytes(tiff.array());
    out.write(jpeg, 2, jpeg.length - 2);
    return out.toByteArray();
  }

  /** Pads with trailing bytes after EOI (ignored by decoders) to an exact total size. */
  private static byte[] padTo(byte[] jpeg, int size) throws IOException {
    byte[] padded = Arrays.copyOf(jpeg, size);
    // Sanity: still decodable.
    assertThat(ImageIO.read(new ByteArrayInputStream(padded))).isNotNull();
    return padded;
  }
}
