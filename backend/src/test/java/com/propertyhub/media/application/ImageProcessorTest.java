package com.propertyhub.media.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.propertyhub.media.TestImages;
import com.propertyhub.shared.web.ApiException;
import com.twelvemonkeys.imageio.metadata.jpeg.JPEG;
import com.twelvemonkeys.imageio.metadata.jpeg.JPEGSegmentUtil;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.imageio.stream.ImageInputStream;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class ImageProcessorTest {

  private final ImageProcessor processor = new ImageProcessor(MediaTestProperties.defaults());

  private static BufferedImage decode(byte[] jpeg) throws IOException {
    assertThat(jpeg).startsWith(0xFF, 0xD8, 0xFF);
    return ImageIO.read(new ByteArrayInputStream(jpeg));
  }

  private static void assertDimensions(byte[] jpeg, int width, int height) throws IOException {
    BufferedImage image = decode(jpeg);
    assertThat(image.getWidth()).isEqualTo(width);
    assertThat(image.getHeight()).isEqualTo(height);
  }

  private static void assertRejected(byte[] bytes, HttpStatus status, String code) {
    assertThatThrownBy(() -> new ImageProcessor(MediaTestProperties.defaults()).process(bytes))
        .isInstanceOfSatisfying(
            ApiException.class,
            e -> {
              assertThat(e.getStatus()).isEqualTo(status);
              assertThat(e.getCode()).isEqualTo(code);
            });
  }

  @Test
  void variantsHaveConfiguredWidthsAndKeepAspectRatio() throws IOException {
    ProcessedImage result = processor.process(TestImages.jpeg(2000, 1000));

    assertThat(result.mimeType()).isEqualTo("image/jpeg");
    assertThat(result.width()).isEqualTo(2000);
    assertThat(result.height()).isEqualTo(1000);
    assertThat(result.variants()).containsOnlyKeys("thumb", "card", "large");
    assertDimensions(result.variants().get("thumb"), 320, 160);
    assertDimensions(result.variants().get("card"), 640, 320);
    assertDimensions(result.variants().get("large"), 1280, 640);
  }

  @Test
  void smallImagesAreNeverUpscaled() throws IOException {
    ProcessedImage result = processor.process(TestImages.jpeg(500, 250));

    assertDimensions(result.variants().get("thumb"), 320, 160);
    assertDimensions(result.variants().get("card"), 500, 250);
    assertDimensions(result.variants().get("large"), 500, 250);
  }

  @Test
  void exifOrientationIsApplied() throws IOException {
    // Stored landscape (left red, right blue); orientation 6 = display rotated 90 degrees
    // clockwise.
    byte[] upload = TestImages.withExif(TestImages.jpeg(40, 20), 6);
    assertThat(ImageProcessor.exifOrientation(upload)).isEqualTo(6);

    ProcessedImage result = processor.process(upload);

    assertThat(result.width()).isEqualTo(20);
    assertThat(result.height()).isEqualTo(40);
    BufferedImage thumb = decode(result.variants().get("thumb"));
    assertThat(thumb.getWidth()).isEqualTo(20);
    assertThat(thumb.getHeight()).isEqualTo(40);
    Color top = new Color(thumb.getRGB(10, 5));
    Color bottom = new Color(thumb.getRGB(10, 35));
    assertThat(top.getRed()).isGreaterThan(200);
    assertThat(top.getBlue()).isLessThan(60);
    assertThat(bottom.getBlue()).isGreaterThan(200);
    assertThat(bottom.getRed()).isLessThan(60);
  }

  @Test
  void allMetadataIsStripped() throws IOException {
    byte[] upload = TestImages.withExif(TestImages.jpeg(64, 32), 1);
    assertThat(exifSegments(upload)).isEqualTo(1);

    ProcessedImage result = processor.process(upload);

    for (Map.Entry<String, byte[]> variant : result.variants().entrySet()) {
      assertThat(exifSegments(variant.getValue())).as(variant.getKey()).isZero();
      assertThat(new String(variant.getValue(), StandardCharsets.ISO_8859_1))
          .doesNotContain("Exif")
          .doesNotContain("MM\0*");
    }
  }

  private static int exifSegments(byte[] jpeg) throws IOException {
    try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(jpeg))) {
      return JPEGSegmentUtil.readSegments(in, JPEG.APP1, "Exif").size();
    }
  }

  @Test
  void pngIsAcceptedAndTransparencyBecomesWhite() throws IOException {
    BufferedImage transparent = new BufferedImage(30, 30, BufferedImage.TYPE_INT_ARGB);

    ProcessedImage result = processor.process(TestImages.png(transparent));

    assertThat(result.mimeType()).isEqualTo("image/png");
    BufferedImage thumb = decode(result.variants().get("thumb"));
    Color pixel = new Color(thumb.getRGB(15, 15));
    assertThat(pixel.getRed()).isGreaterThan(240);
    assertThat(pixel.getGreen()).isGreaterThan(240);
    assertThat(pixel.getBlue()).isGreaterThan(240);
  }

  @Test
  void webpIsAccepted() throws IOException {
    ProcessedImage result = processor.process(TestImages.WEBP_1X1);

    assertThat(result.mimeType()).isEqualTo("image/webp");
    assertThat(result.width()).isEqualTo(1);
    assertDimensions(result.variants().get("large"), 1, 1);
  }

  @Test
  void renamedNonImageIsUnsupported() {
    assertRejected(
        "%PDF-1.7 not an image".getBytes(StandardCharsets.US_ASCII),
        HttpStatus.UNSUPPORTED_MEDIA_TYPE,
        "MEDIA_UNSUPPORTED_TYPE");
  }

  @Test
  void heicIsUnsupported() {
    assertRejected(
        TestImages.HEIC_HEADER, HttpStatus.UNSUPPORTED_MEDIA_TYPE, "MEDIA_UNSUPPORTED_TYPE");
  }

  @Test
  void otherImageFormatsAreUnsupported() {
    BufferedImage image = TestImages.split(10, 10);
    assertRejected(
        TestImages.encode(image, "gif"),
        HttpStatus.UNSUPPORTED_MEDIA_TYPE,
        "MEDIA_UNSUPPORTED_TYPE");
    assertRejected(
        TestImages.encode(image, "bmp"),
        HttpStatus.UNSUPPORTED_MEDIA_TYPE,
        "MEDIA_UNSUPPORTED_TYPE");
  }

  @Test
  void tooManyPixelsIsRejectedFromTheHeaderAlone() {
    // 10000 x 10000 = 100 MP, declared in IHDR without any pixel data.
    assertRejected(
        TestImages.pngHeaderOnly(10_000, 10_000), HttpStatus.PAYLOAD_TOO_LARGE, "MEDIA_TOO_LARGE");
  }

  @Test
  void corruptImageBehindValidSignatureIsInvalid() {
    byte[] jpeg = TestImages.jpeg(100, 100);
    byte[] truncated = java.util.Arrays.copyOf(jpeg, 40);
    assertRejected(truncated, HttpStatus.BAD_REQUEST, "MEDIA_INVALID_IMAGE");
  }
}
