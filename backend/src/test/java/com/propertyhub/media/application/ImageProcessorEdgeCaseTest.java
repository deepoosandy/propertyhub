package com.propertyhub.media.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.propertyhub.media.TestImages;
import com.propertyhub.shared.web.ApiException;
import com.twelvemonkeys.imageio.metadata.jpeg.JPEGSegment;
import com.twelvemonkeys.imageio.metadata.jpeg.JPEGSegmentUtil;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import javax.imageio.stream.ImageInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

/** QA edge cases for ADR-009 (amended 2026-12-04): metadata, upscaling, bombs. */
class ImageProcessorEdgeCaseTest {

  static final String GPS_MARKER = "GPSMARKER-26.8467N-80.9462E";
  static final String XMP_MARKER = "XMPMARKER-secret-owner";
  static final String COMMENT_MARKER = "COMMENTMARKER-camera-serial";
  static final String PNG_TEXT_MARKER = "PNGTEXTMARKER-location";

  private final ImageProcessor processor = new ImageProcessor(MediaTestProperties.defaults());

  /**
   * JPEG with real GPS data (lat/long rationals + an ASCII GPS tag), XMP APP1 and a COM segment.
   */
  static byte[] jpegWithGpsXmpAndComment(int width, int height) {
    byte[] jpeg = TestImages.jpeg(width, height);
    byte[] marker = GPS_MARKER.getBytes(StandardCharsets.ISO_8859_1);
    // Big-endian TIFF: IFD0 {GPSInfo -> GPS IFD}; GPS IFD {LatRef 'N', Lat 3 rationals, MapDatum}.
    int ifd0 = 8;
    int gpsIfd = ifd0 + 2 + 12 + 4;
    int gpsEntries = 3;
    int latData = gpsIfd + 2 + gpsEntries * 12 + 4;
    int datumData = latData + 24;
    ByteBuffer tiff = ByteBuffer.allocate(datumData + marker.length + 1);
    tiff.put(new byte[] {'M', 'M', 0, 42}).putInt(ifd0);
    tiff.putShort((short) 1);
    tiff.putShort((short) 0x8825).putShort((short) 4).putInt(1).putInt(gpsIfd);
    tiff.putInt(0);
    tiff.putShort((short) gpsEntries);
    tiff.putShort((short) 0x0001).putShort((short) 2).putInt(2).put(new byte[] {'N', 0, 0, 0});
    tiff.putShort((short) 0x0002).putShort((short) 5).putInt(3).putInt(latData);
    tiff.putShort((short) 0x0012).putShort((short) 2).putInt(marker.length + 1).putInt(datumData);
    tiff.putInt(0);
    tiff.putInt(26).putInt(1).putInt(50).putInt(1).putInt(4812).putInt(100);
    tiff.put(marker).put((byte) 0);

    ByteArrayOutputStream out = new ByteArrayOutputStream();
    out.write(jpeg, 0, 2);
    writeSegment(out, 0xE1, concat("Exif\0\0".getBytes(StandardCharsets.ISO_8859_1), tiff.array()));
    writeSegment(
        out,
        0xE1,
        ("http://ns.adobe.com/xap/1.0/\0<x:xmpmeta>" + XMP_MARKER + "</x:xmpmeta>")
            .getBytes(StandardCharsets.ISO_8859_1));
    writeSegment(out, 0xFE, COMMENT_MARKER.getBytes(StandardCharsets.ISO_8859_1));
    out.write(jpeg, 2, jpeg.length - 2);
    return out.toByteArray();
  }

  private static void writeSegment(ByteArrayOutputStream out, int marker, byte[] payload) {
    int length = payload.length + 2;
    out.write(0xFF);
    out.write(marker);
    out.write(length >> 8);
    out.write(length & 0xFF);
    out.writeBytes(payload);
  }

  private static byte[] concat(byte[] a, byte[] b) {
    byte[] result = new byte[a.length + b.length];
    System.arraycopy(a, 0, result, 0, a.length);
    System.arraycopy(b, 0, result, a.length, b.length);
    return result;
  }

  /** Every marker segment of a JPEG (APPn, COM, DQT, ...). */
  static List<JPEGSegment> allSegments(byte[] jpeg) throws IOException {
    try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(jpeg))) {
      return JPEGSegmentUtil.readSegments(in, JPEGSegmentUtil.ALL_SEGMENTS);
    }
  }

  /** Asserts no metadata survives: only APP0 (JFIF) is allowed, no APP1-15, no COM, no markers. */
  static void assertNoMetadata(String name, byte[] jpeg) throws IOException {
    for (JPEGSegment segment : allSegments(jpeg)) {
      int marker = segment.marker();
      assertThat(marker >= 0xFFE1 && marker <= 0xFFEF)
          .as("%s has APPn segment %x", name, marker)
          .isFalse();
      assertThat(marker).as("%s has COM segment", name).isNotEqualTo(0xFFFE);
    }
    assertThat(new String(jpeg, StandardCharsets.ISO_8859_1))
        .as(name)
        .doesNotContain(GPS_MARKER)
        .doesNotContain(XMP_MARKER)
        .doesNotContain(COMMENT_MARKER)
        .doesNotContain(PNG_TEXT_MARKER)
        .doesNotContain("Exif")
        .doesNotContain("http://ns.adobe.com/xap");
  }

  private static void assertDimensions(byte[] jpeg, int width, int height) throws IOException {
    BufferedImage image = ImageIO.read(new ByteArrayInputStream(jpeg));
    assertThat(image.getWidth()).isEqualTo(width);
    assertThat(image.getHeight()).isEqualTo(height);
  }

  private void assertRejected(byte[] bytes, HttpStatus status, String code) {
    assertThatThrownBy(() -> processor.process(bytes))
        .isInstanceOfSatisfying(
            ApiException.class,
            e -> {
              assertThat(e.getStatus()).isEqualTo(status);
              assertThat(e.getCode()).isEqualTo(code);
            });
  }

  @Test
  void gpsXmpAndCommentAreAbsentFromEveryVariant() throws IOException {
    byte[] upload = jpegWithGpsXmpAndComment(1600, 900);
    // Fixture sanity: the input really carries the metadata the variants must not.
    assertThat(new String(upload, StandardCharsets.ISO_8859_1))
        .contains(GPS_MARKER)
        .contains(XMP_MARKER)
        .contains(COMMENT_MARKER);

    ProcessedImage result = processor.process(upload);

    assertThat(result.variants()).containsOnlyKeys("thumb", "card", "large");
    for (Map.Entry<String, byte[]> variant : result.variants().entrySet()) {
      assertNoMetadata(variant.getKey(), variant.getValue());
    }
  }

  @Test
  void pngTextChunksAreNotCarriedIntoVariants() throws IOException {
    byte[] png = withTextChunk(TestImages.png(TestImages.split(400, 200)), PNG_TEXT_MARKER);
    assertThat(new String(png, StandardCharsets.ISO_8859_1)).contains(PNG_TEXT_MARKER);

    ProcessedImage result = processor.process(png);

    assertThat(result.mimeType()).isEqualTo("image/png");
    for (Map.Entry<String, byte[]> variant : result.variants().entrySet()) {
      assertThat(variant.getValue()).startsWith(0xFF, 0xD8, 0xFF);
      assertNoMetadata(variant.getKey(), variant.getValue());
    }
  }

  @Test
  void imageNarrowerThanThumbIsNeverUpscaled() throws IOException {
    ProcessedImage result = processor.process(TestImages.jpeg(200, 100));

    assertThat(result.width()).isEqualTo(200);
    assertThat(result.height()).isEqualTo(100);
    assertDimensions(result.variants().get("thumb"), 200, 100);
    assertDimensions(result.variants().get("card"), 200, 100);
    assertDimensions(result.variants().get("large"), 200, 100);
  }

  @Test
  void imageBetweenCardAndLargeKeepsItsOwnWidthForLarge() throws IOException {
    ProcessedImage result = processor.process(TestImages.jpeg(1000, 500));

    assertDimensions(result.variants().get("thumb"), 320, 160);
    assertDimensions(result.variants().get("card"), 640, 320);
    assertDimensions(result.variants().get("large"), 1000, 500);
  }

  @Test
  void exactWidthsAreKeptAsIs() throws IOException {
    ProcessedImage result = processor.process(TestImages.jpeg(1280, 640));

    assertDimensions(result.variants().get("large"), 1280, 640);
    assertDimensions(result.variants().get("thumb"), 320, 160);
  }

  @Test
  void veryLargeButAllowedImageIsSubsampledAndStillProducesFullWidthVariants() throws IOException {
    // 6000 px wide triggers source subsampling; large must still be exactly 1280 wide.
    ProcessedImage result = processor.process(TestImages.jpeg(6000, 1000));

    assertThat(result.width()).isEqualTo(6000);
    assertDimensions(result.variants().get("large"), 1280, 213);
  }

  @Test
  void pixelCountExactlyAtLimitIsNotRejectedAsTooLarge() {
    // 50_000_000 = 10_000 x 5_000; header-only file, so it fails later as undecodable (400).
    assertRejected(
        TestImages.pngHeaderOnly(10_000, 5_000), HttpStatus.BAD_REQUEST, "MEDIA_INVALID_IMAGE");
  }

  @Test
  void pixelCountOneOverLimitIsTooLarge() {
    // 50_000_001 is prime-ish; use 1 x 50_000_001.
    assertRejected(
        TestImages.pngHeaderOnly(1, 50_000_001), HttpStatus.PAYLOAD_TOO_LARGE, "MEDIA_TOO_LARGE");
  }

  @Test
  void maximumPngDimensionsDoNotOverflowThePixelCheck() {
    assertRejected(
        TestImages.pngHeaderOnly(Integer.MAX_VALUE, Integer.MAX_VALUE),
        HttpStatus.PAYLOAD_TOO_LARGE,
        "MEDIA_TOO_LARGE");
  }

  @Test
  void jpegDecompressionBombIsRejectedFromTheHeader() {
    // A tiny JPEG whose SOF claims 65535 x 65535 pixels (4.3 gigapixels).
    assertRejected(
        withJpegDimensions(TestImages.jpeg(16, 16), 65_535, 65_535),
        HttpStatus.PAYLOAD_TOO_LARGE,
        "MEDIA_TOO_LARGE");
  }

  @ParameterizedTest
  @ValueSource(ints = {2, 3, 4, 5, 7, 8})
  void everyExifOrientationKeepsOrSwapsTheAxes(int orientation) {
    ProcessedImage result =
        processor.process(TestImages.withExif(TestImages.jpeg(40, 20), orientation));

    boolean swapped = orientation >= 5;
    assertThat(result.width()).isEqualTo(swapped ? 20 : 40);
    assertThat(result.height()).isEqualTo(swapped ? 40 : 20);
  }

  @Test
  void invalidExifOrientationFallsBackToAsStored() {
    byte[] upload = TestImages.withExif(TestImages.jpeg(40, 20), 99);

    assertThat(ImageProcessor.exifOrientation(upload)).isEqualTo(1);
    assertThat(processor.process(upload).width()).isEqualTo(40);
  }

  @Test
  void emptyAndSignatureOnlyInputsAreRejected() {
    assertRejected(new byte[0], HttpStatus.UNSUPPORTED_MEDIA_TYPE, "MEDIA_UNSUPPORTED_TYPE");
    assertRejected(
        new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF},
        HttpStatus.BAD_REQUEST,
        "MEDIA_INVALID_IMAGE");
  }

  @Test
  void gifAndSvgAreUnsupported() {
    assertRejected(
        "GIF89a\1\0\1\0".getBytes(StandardCharsets.ISO_8859_1),
        HttpStatus.UNSUPPORTED_MEDIA_TYPE,
        "MEDIA_UNSUPPORTED_TYPE");
    assertRejected(
        "<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes(StandardCharsets.UTF_8),
        HttpStatus.UNSUPPORTED_MEDIA_TYPE,
        "MEDIA_UNSUPPORTED_TYPE");
  }

  /** Inserts a PNG tEXt chunk right after IHDR. */
  static byte[] withTextChunk(byte[] png, String text) {
    byte[] body =
        concat(
            "tEXtComment\0".getBytes(StandardCharsets.ISO_8859_1),
            text.getBytes(StandardCharsets.ISO_8859_1));
    CRC32 crc = new CRC32();
    crc.update(body);
    ByteBuffer chunk = ByteBuffer.allocate(4 + body.length + 4);
    chunk.putInt(body.length - 4).put(body).putInt((int) crc.getValue());
    int afterIhdr = 8 + 4 + 4 + 13 + 4;
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    out.write(png, 0, afterIhdr);
    out.writeBytes(chunk.array());
    out.write(png, afterIhdr, png.length - afterIhdr);
    return out.toByteArray();
  }

  /** Rewrites the dimensions in the first SOFn segment. */
  static byte[] withJpegDimensions(byte[] jpeg, int width, int height) {
    byte[] copy = jpeg.clone();
    int i = 2;
    while (i + 9 < copy.length) {
      int marker = copy[i + 1] & 0xFF;
      int length = ((copy[i + 2] & 0xFF) << 8) | (copy[i + 3] & 0xFF);
      if (marker >= 0xC0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
        copy[i + 5] = (byte) (height >> 8);
        copy[i + 6] = (byte) height;
        copy[i + 7] = (byte) (width >> 8);
        copy[i + 8] = (byte) width;
        return copy;
      }
      i += 2 + length;
    }
    throw new IllegalStateException("No SOF segment");
  }
}
