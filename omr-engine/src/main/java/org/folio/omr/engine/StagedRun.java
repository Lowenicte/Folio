// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr.engine;

import java.nio.file.*;
import java.util.*;
import org.audiveris.omr.sheet.*;
import org.audiveris.omr.step.*;

/**
 * Runs the unchanged upstream steps and publishes read-only stage artifacts. Loaded with Audiveris
 * -run in both the original and source-built engines.
 */
public final class StagedRun extends RunClass {
  public StagedRun(Book book, SortedSet<Integer> sheetIds) {
    super(book, sheetIds);
  }

  @Override
  public void process() {
    Path destination = Path.of(System.getProperty("folio.omr.trace"));
    OmrStep target = OmrStep.valueOf(System.getProperty("folio.omr.target", "PAGE"));
    try (PageAnalysisReport report = new PageAnalysisReport()) {
      Files.createDirectories(destination);
      for (SheetStub stub : Book.getValidStubs(book.getStubs(sheetIds))) {
        report.begin();
        for (OmrStep step : OmrStep.values()) {
          if (step.compareTo(target) > 0) break;
          long start = System.nanoTime();
          try {
            stub.reachStep(step, false);
          } catch (java.util.concurrent.ExecutionException failure) {
            if (!stub.isValid()
                && Boolean.getBoolean("folio.omr.allowNonMusicPages")
                && failure.getCause() instanceof StepException) {
              report.emit(stub.getNumber(), step.name(), false, failure);
              break;
            }
            report.emit(stub.getNumber(), step.name(), false, failure);
            throw failure;
          }
          // Only the original engine may declare a page non-musical. Keep its page number,
          // while allowing an Android book with a cover/blank page to continue.
          if (!stub.isValid() && Boolean.getBoolean("folio.omr.allowNonMusicPages")) {
            report.emit(stub.getNumber(), step.name(), false, null);
            break;
          }
          if (!stub.isDone(step)) throw new IllegalStateException("Step did not complete: " + step);
          long millis = (System.nanoTime() - start) / 1_000_000;
          if (Boolean.parseBoolean(System.getProperty("folio.omr.snapshot", "true")))
            SnapshotWriter.write(stub.getSheet(), step, destination, millis);
          String progress = System.getProperty("folio.omr.progress");
          if (progress != null) {
            Path progressFile = Path.of(progress),
                pending = progressFile.resolveSibling("progress.tmp");
            Files.writeString(
                pending,
                "{\"page\":"
                    + stub.getNumber()
                    + ",\"total\":"
                    + book.getStubs().size()
                    + ",\"stage\":\""
                    + step.name()
                    + "\",\"millis\":"
                    + millis
                    + "}");
            Files.move(
                pending,
                progressFile,
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
          }
        }
        if (stub.isValid()) report.emit(stub.getNumber(), target.name(), true, null);
        stub.swapSheet();
      }
      if (target == OmrStep.PAGE) {
        // Keep the original book-level reduction after all sheet stages.
        if (!book.transcribe(Book.getValidStubs(book.getStubs(sheetIds)), book.getScores(), true))
          throw new IllegalStateException("Book reduction failed");
      }
      book.store(BookManager.getDefaultSavePath(book), false);
      Files.writeString(destination.resolve("COMPLETE"), target.name());
    } catch (Exception error) {
      throw new IllegalStateException("Faithful staged analysis failed", error);
    }
  }
}
