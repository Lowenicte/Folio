// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr.engine;

import java.lang.reflect.Field;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.audiveris.omr.CLI;
import org.audiveris.omr.Main;
import org.audiveris.omr.OMR;
import org.audiveris.omr.WellKnowns;
import org.audiveris.omr.log.LogUtil;
import org.audiveris.omr.sheet.*;
import org.audiveris.omr.text.tesseract.TesseractOCR;
import org.audiveris.omr.ui.symbol.MusicFont;
import org.audiveris.omr.util.OmrExecutors;

/**
 * Library entry point around the unchanged recognition pipeline. No GUI launch, Main.main
 * invocation, CLI task dispatch or System.exit. Upstream has process-global
 * configuration/executors, so one session at a time. Android supplies the same Java2D
 * implementation through its embedded OpenJDK child process and the corresponding Android native
 * OCR libraries.
 */
public final class HeadlessEngine {
  // Like upstream Main: configure logging before any OMR class initializes a logger.
  static {
    WellKnowns.ensureLoaded();
  }

  private static final AtomicBoolean BUSY = new AtomicBoolean();

  private HeadlessEngine() {}

  public static Path analyze(Path input, Path output, Path trace, SortedSet<Integer> pages)
      throws Exception {
    if (!Files.isRegularFile(input)) throw new IllegalArgumentException("Input file not found");
    if (!BUSY.compareAndSet(false, true))
      throw new IllegalStateException("An Audiveris session is already active");
    Book book = null;
    String previousTrace = System.getProperty("folio.omr.trace");
    String previousTarget = System.getProperty("folio.omr.target");
    Locale previousLocale = Locale.getDefault();
    try {
      if (OMR.gui != null)
        throw new IllegalStateException(
            "Headless backend cannot share an interactive Audiveris session");
      LogUtil.addFileAppender();
      Files.createDirectories(output);
      Files.createDirectories(trace);
      CLI parameters = new CLI("Audiveris");
      parameters.parseParameters(
          new String[] {
            "-batch",
            "-output",
            output.toAbsolutePath().toString(),
            "--",
            input.toAbsolutePath().toString()
          });
      // Compatibility boundary: upstream constants and BookManager read Main.getCli().
      // Preserve their original parameter interpretation without executing the desktop launcher.
      Field cli = Main.class.getDeclaredField("cli");
      cli.setAccessible(true);
      cli.set(null, parameters);
      Locale.setDefault(Locale.ENGLISH);
      OmrExecutors.restart();
      OMR.engine = BookManager.getInstance();
      if (!TesseractOCR.getInstance().getSupportedLanguages().contains("eng"))
        throw new IllegalStateException(
            "Pinned English OCR data is required; no automatic download");
      if (!MusicFont.checkMusicFont())
        throw new IllegalStateException("Original music fonts are unavailable");
      book = OMR.engine.loadInput(input.toAbsolutePath());
      if (book == null) throw new IllegalStateException("Cannot open score");
      // Folio exposes no font-family override. Keep the original default template family;
      // optional desktop-only legacy fonts are intentionally absent from public packages.
      book.getMusicFamilyParam().setSpecific(org.audiveris.omr.ui.symbol.MusicFamily.Bravura);
      book.createStubs();
      Path omr = BookManager.getDefaultSavePath(book);
      if (Files.exists(omr)) throw new IllegalArgumentException("Output already exists: " + omr);
      book.store(omr, false);
      System.setProperty("folio.omr.trace", trace.toAbsolutePath().toString());
      System.setProperty("folio.omr.target", "PAGE");
      new StagedRun(book, pages).process();
      return omr;
    } finally {
      try {
        if (book != null) book.close(null);
      } finally {
        OmrExecutors.shutdown();
        restore("folio.omr.trace", previousTrace);
        restore("folio.omr.target", previousTarget);
        Locale.setDefault(previousLocale);
        BUSY.set(false);
      }
    }
  }

  private static void restore(String key, String value) {
    if (value == null) System.clearProperty(key);
    else System.setProperty(key, value);
  }

  /** Test/desktop adapter, intentionally separate from the library API. */
  public static void main(String[] args) throws Exception {
    if (args.length < 3) throw new IllegalArgumentException("input output trace [one-based page]");
    SortedSet<Integer> pages =
        args.length > 3 ? new TreeSet<>(Set.of(Integer.parseInt(args[3]))) : null;
    Path result = analyze(Path.of(args[0]), Path.of(args[1]), Path.of(args[2]), pages);
    if (java.awt.Window.getWindows().length != 0)
      throw new AssertionError("Unexpected desktop window");
    System.out.println("Headless engine completed: " + result);
  }
}
