package com.propertyhub.media.application;

import com.propertyhub.shared.web.ApiException;
import com.propertyhub.shared.web.BadRequestException;
import com.twelvemonkeys.imageio.metadata.Directory;
import com.twelvemonkeys.imageio.metadata.Entry;
import com.twelvemonkeys.imageio.metadata.jpeg.JPEG;
import com.twelvemonkeys.imageio.metadata.jpeg.JPEGSegment;
import com.twelvemonkeys.imageio.metadata.jpeg.JPEGSegmentUtil;
import com.twelvemonkeys.imageio.metadata.tiff.TIFF;
import com.twelvemonkeys.imageio.metadata.tiff.TIFFReader;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import org.springframework.stereotype.Component;

/**
 * Turns an uploaded JPEG/PNG/WebP into resized JPEG variants: applies the EXIF orientation,
 * flattens transparency onto white and re-encodes, so no source metadata (EXIF, GPS, ICC, XMP)
 * survives.
 */
@Component
public class ImageProcessor {

  public static final String INVALID_IMAGE = "MEDIA_INVALID_IMAGE";

  private final MediaProperties properties;

  public ImageProcessor(MediaProperties properties) {
    this.properties = properties;
  }

  public ProcessedImage process(byte[] bytes) {
    ImageFormat format = ImageFormat.detect(bytes).orElseThrow(UnsupportedMediaException::new);
    ImageReader reader = readerFor(format);
    try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
      reader.setInput(in, true, true);
      // Header only: reject decompression bombs before allocating pixels.
      int width = reader.getWidth(0);
      int height = reader.getHeight(0);
      if (width <= 0 || height <= 0) {
        throw invalidImage();
      }
      if ((long) width * height > properties.maxPixels()) {
        throw new MediaTooLargeException(
            "Image has more than " + properties.maxPixels() + " pixels");
      }
      int orientation = format == ImageFormat.JPEG ? exifOrientation(bytes) : 1;
      boolean swapsAxes = orientation >= 5;
      int orientedWidth = swapsAxes ? height : width;
      int orientedHeight = swapsAxes ? width : height;

      ImageReadParam param = reader.getDefaultReadParam();
      int subsampling = subsampling(width, height, properties.variants().large());
      if (subsampling > 1) {
        param.setSourceSubsampling(subsampling, subsampling, 0, 0);
      }
      BufferedImage decoded = reader.read(0, param);
      BufferedImage oriented = orientToRgb(decoded, orientation);

      Map<String, byte[]> variants = new LinkedHashMap<>();
      MediaProperties.Variants widths = properties.variants();
      double aspect = (double) orientedHeight / orientedWidth;
      variants.put("thumb", encodeJpeg(scaleToWidth(oriented, widths.thumb(), aspect)));
      variants.put("card", encodeJpeg(scaleToWidth(oriented, widths.card(), aspect)));
      variants.put("large", encodeJpeg(scaleToWidth(oriented, widths.large(), aspect)));
      return new ProcessedImage(format.mimeType, orientedWidth, orientedHeight, variants);
    } catch (ApiException e) {
      throw e;
    } catch (IOException | RuntimeException e) {
      // Corrupt or truncated data behind a valid signature (decoders throw various exceptions).
      throw invalidImage();
    } finally {
      reader.dispose();
    }
  }

  /**
   * Decode no larger than needed: each decoded side stays at most 2x the largest variant width
   * (quality downscaling headroom). Using the longer side bounds memory for tall or narrow images
   * too (a 2559x19538 image decodes at 1/8, about 320x2442 px, instead of 50 megapixels).
   */
  static int subsampling(int width, int height, int largestVariant) {
    int budget = 2 * largestVariant;
    int longest = Math.max(width, height);
    return Math.max(1, (longest + budget - 1) / budget);
  }

  private static ImageReader readerFor(ImageFormat format) {
    Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(format.readerFormatName);
    if (!readers.hasNext()) {
      throw new IllegalStateException("No ImageIO reader for " + format.readerFormatName);
    }
    return readers.next();
  }

  private static BadRequestException invalidImage() {
    return new BadRequestException(INVALID_IMAGE, "The image could not be decoded");
  }

  /** EXIF orientation 1-8 from the JPEG APP1 segment; 1 (as stored) when absent or unreadable. */
  static int exifOrientation(byte[] jpeg) {
    try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(jpeg))) {
      List<JPEGSegment> segments = JPEGSegmentUtil.readSegments(in, JPEG.APP1, "Exif");
      for (JPEGSegment segment : segments) {
        byte[] data = segment.data().readAllBytes();
        int tiffStart = tiffHeaderOffset(data);
        if (tiffStart < 0) {
          continue;
        }
        try (ImageInputStream exif =
            ImageIO.createImageInputStream(
                new ByteArrayInputStream(data, tiffStart, data.length - tiffStart))) {
          Directory directory = new TIFFReader().read(exif);
          Entry entry = directory.getEntryById(TIFF.TAG_ORIENTATION);
          if (entry != null && entry.getValue() instanceof Number value) {
            int orientation = value.intValue();
            return orientation >= 1 && orientation <= 8 ? orientation : 1;
          }
        }
      }
    } catch (IOException | RuntimeException e) {
      // Broken EXIF must not block an otherwise valid image.
    }
    return 1;
  }

  /** The segment payload may still start with the "Exif\0" id and/or a pad byte. */
  private static int tiffHeaderOffset(byte[] data) {
    for (int i = 0; i + 4 <= data.length && i <= 8; i++) {
      boolean intel = data[i] == 'I' && data[i + 1] == 'I' && data[i + 2] == 42 && data[i + 3] == 0;
      boolean motorola =
          data[i] == 'M' && data[i + 1] == 'M' && data[i + 2] == 0 && data[i + 3] == 42;
      if (intel || motorola) {
        return i;
      }
    }
    return -1;
  }

  /** Applies EXIF orientation and draws onto an opaque RGB canvas (white behind transparency). */
  static BufferedImage orientToRgb(BufferedImage source, int orientation) {
    int w = source.getWidth();
    int h = source.getHeight();
    AffineTransform transform =
        switch (orientation) {
          case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);
          case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);
          case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);
          case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
          case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);
          case 7 -> new AffineTransform(0, -1, -1, 0, h, w);
          case 8 -> new AffineTransform(0, -1, 1, 0, 0, w);
          default -> new AffineTransform();
        };
    boolean swapsAxes = orientation >= 5;
    BufferedImage target =
        new BufferedImage(swapsAxes ? h : w, swapsAxes ? w : h, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = target.createGraphics();
    try {
      g.setColor(Color.WHITE);
      g.fillRect(0, 0, target.getWidth(), target.getHeight());
      g.drawImage(source, transform, null);
    } finally {
      g.dispose();
    }
    return target;
  }

  /** Keeps the aspect ratio and never upscales; halves stepwise for smoother downscaling. */
  static BufferedImage scaleToWidth(BufferedImage source, int maxWidth) {
    return scaleToWidth(source, maxWidth, (double) source.getHeight() / source.getWidth());
  }

  /**
   * @param aspect height/width of the original image, so subsampled decodes keep exact proportions
   */
  static BufferedImage scaleToWidth(BufferedImage source, int maxWidth, double aspect) {
    if (source.getWidth() <= maxWidth) {
      return source;
    }
    int targetHeight = Math.max(1, (int) Math.round(aspect * maxWidth));
    BufferedImage current = source;
    while (current.getWidth() / 2 >= maxWidth) {
      current =
          resize(current, current.getWidth() / 2, Math.max(targetHeight, current.getHeight() / 2));
    }
    return current.getWidth() == maxWidth ? current : resize(current, maxWidth, targetHeight);
  }

  private static BufferedImage resize(BufferedImage source, int width, int height) {
    BufferedImage target = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = target.createGraphics();
    try {
      g.setRenderingHint(
          RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
      g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
      g.drawImage(source, 0, 0, width, height, null);
    } finally {
      g.dispose();
    }
    return target;
  }

  private byte[] encodeJpeg(BufferedImage image) {
    ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
    ImageWriteParam param = writer.getDefaultWriteParam();
    param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
    param.setCompressionQuality(properties.jpegQuality());
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
      writer.setOutput(ios);
      // No metadata passed: only a minimal JFIF header is written.
      writer.write(null, new IIOImage(image, null, null), param);
    } catch (IOException e) {
      throw new UncheckedIOException("JPEG encoding failed", e);
    } finally {
      writer.dispose();
    }
    return out.toByteArray();
  }
}
