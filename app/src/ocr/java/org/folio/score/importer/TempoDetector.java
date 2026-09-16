package org.folio.score.importer;

import android.content.Context;
import android.graphics.Bitmap;
import java.io.*;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.folio.omr.mobile.MobileRuntime;

/**
 * Reuses the OMR runtime's open-source Tesseract. Runs on the import worker, never the UI thread.
 * Only the bounded header text is returned; temporary image/text/log files are always removed.
 */
public final class TempoDetector {
  public static boolean available() {
    return true;
  }

  public static int detect(Context context, Bitmap header) {
    return recognize(context, header).bpm;
  }

  public static TempoResult recognize(Context context, Bitmap header) {
    File work = null;
    Process process = null;
    try {
      if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper())
        throw new IllegalStateException("OCR must run on a worker");
      if (header == null || (long) header.getWidth() * header.getHeight() > 10_000_000)
        throw new IOException("Invalid header size");
      var runtime = MobileRuntime.install(context.getApplicationContext());
      work = Files.createTempDirectory(context.getCacheDir().toPath(), "tempo-ocr-").toFile();
      File input = new File(work, "header.png"), output = new File(work, "text.txt");
      try (var stream = new FileOutputStream(input)) {
        if (!header.compress(Bitmap.CompressFormat.PNG, 100, stream))
          throw new IOException("Cannot write OCR input");
      }
      process =
          MobileRuntime.start(
              context,
              runtime,
              work,
              256,
              "org.folio.omr.engine.TempoOcrJob",
              List.of(input.getAbsolutePath(), output.getAbsolutePath()),
              new File(work, "ocr.log"));
      if (!process.waitFor(30, TimeUnit.SECONDS)) throw new IOException("OCR timeout");
      if (process.exitValue() != 0 || !output.isFile() || output.length() > 65536)
        throw new IOException("OCR failed");
      return TempoResult.text(
          new String(Files.readAllBytes(output.toPath()), java.nio.charset.StandardCharsets.UTF_8),
          "本机 Tesseract OCR");
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      return new TempoResult(0, "OCR 已取消，可重新识别", "");
    } catch (Exception ignored) {
      return new TempoResult(0, "OCR 未完成，可重新识别", "");
    } finally {
      if (process != null && process.isAlive()) {
        process.destroyForcibly();
        try {
          process.waitFor(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
      }
      if (work != null) {
        try (var files = Files.walk(work.toPath())) {
          files
              .sorted(java.util.Comparator.reverseOrder())
              .forEach(
                  path -> {
                    try {
                      Files.deleteIfExists(path);
                    } catch (IOException ignored) {
                    }
                  });
        } catch (IOException ignored) {
        }
      }
    }
  }
}
