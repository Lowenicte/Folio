// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import javax.imageio.*;
import org.audiveris.omr.image.ImageUtil;
import org.folio.omr.protocol.ImageLimits;

/**
 * File-protocol entry: Android prepares original-orientation PNG pages; OMR stays in this process.
 */
public final class AndroidJob {
  public static void main(String[] args) throws Exception {
    System.err.println("FOLIO_BOOT stage=java_main");
    // Configure upstream logging before ImageUtil or any other class first touches SLF4J.
    // Otherwise Logback installs its default DEBUG console and misses Audiveris' config.
    org.audiveris.omr.WellKnowns.ensureLoaded();
    System.err.println(
        "FOLIO_BOOT stage=logging_ready level="
            + ((ch.qos.logback.classic.Logger)
                    org.slf4j.LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME))
                .getEffectiveLevel());
    Path job = Path.of(args[0]).toRealPath();
    try {
      var manifest = new ObjectMapper().readTree(job.resolve("job.json").toFile());
      if (manifest.path("schema").asInt() != 1)
        throw new IllegalArgumentException("Unsupported job");
      int pages = manifest.path("pages").asInt();
      if (pages < 1 || pages > 100)
        throw new IllegalArgumentException("Expected 1–100 input pages");
      Path input = job.resolve("input.tiff");
      var writers = ImageIO.getImageWritersByFormatName("TIFF");
      if (!writers.hasNext()) throw new IllegalStateException("Missing TIFF writer");
      var writer = writers.next();
      var compression = writer.getDefaultWriteParam();
      compression.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
      compression.setCompressionType("Deflate");
      try (var output = ImageIO.createImageOutputStream(input.toFile())) {
        writer.setOutput(output);
        writer.prepareWriteSequence(null);
        for (int page = 0; page < pages; page++) {
          BufferedImage image =
              ImageIO.read(job.resolve(String.format(Locale.ROOT, "page-%04d.png", page)).toFile());
          if (image == null || (long) image.getWidth() * image.getHeight() > ImageLimits.MAX_PIXELS)
            throw new IllegalArgumentException("Invalid page image");
          System.err.printf(
              Locale.ROOT,
              "FOLIO_INPUT page=%d width=%d height=%d%n",
              page + 1,
              image.getWidth(),
              image.getHeight());
          BufferedImage gray =
              switch (image.getRaster().getNumBands()) {
                case 1 -> image;
                case 3 -> ImageUtil.maxRgbToGray(image);
                case 4 -> ImageUtil.maxRgbaToGray(image);
                default -> throw new IllegalArgumentException("Unsupported page bands");
              };
          writer.writeToSequence(new IIOImage(gray, null, null), compression);
          image.flush();
          if (gray != image) gray.flush();
        }
        writer.endWriteSequence();
      } finally {
        writer.dispose();
      }
      System.setProperty(
          "folio.omr.snapshot", manifest.path("audit").asBoolean(false) ? "true" : "false");
      System.setProperty("folio.omr.progress", job.resolve("progress.json").toString());
      System.setProperty("folio.omr.allowNonMusicPages", "true");
      Path omr = HeadlessEngine.analyze(input, job.resolve("output"), job.resolve("trace"), null);
      FolioStructureWriter.write(omr, job.resolve("result.json"));
      Files.writeString(job.resolve("SUCCESS"), "audiveris-5.11.0");
    } catch (Throwable failure) {
      // Machine-readable codes are owned by this adapter, independent of exception text.
      Files.writeString(
          job.resolve("failure-code"),
          failure instanceof FolioStructureWriter.NoMeasuresException
              ? "NO_MEASURES"
              : "ENGINE_FAILURE");
      failure.printStackTrace();
      Files.writeString(
          job.resolve("ERROR"),
          failure.getClass().getSimpleName() + ": " + String.valueOf(failure.getMessage()));
      throw failure;
    }
  }
}
