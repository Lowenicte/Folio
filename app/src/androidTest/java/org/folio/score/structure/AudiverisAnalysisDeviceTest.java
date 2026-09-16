// SPDX-License-Identifier: Apache-2.0
package org.folio.score.structure;

import static org.junit.Assert.*;

import android.content.Context;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.*;
import org.folio.score.data.Score;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class AudiverisAnalysisDeviceTest {
  private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

  @Test
  public void blankCoverPreservesFollowingPageIndex() throws Exception {
    File directory = fixture();
    try {
      Score score = score(directory);
      android.graphics.Bitmap music;
      try (var source = new org.folio.score.reader.PageSource(directory, score)) {
        music = source.render(0, 1600, 3_600_000);
      }
      assertTrue(new File(directory, "source.pdf").delete());
      var document = new android.graphics.pdf.PdfDocument();
      try {
        var cover = document.startPage(new android.graphics.pdf.PdfDocument.PageInfo.Builder(595, 842, 1).create());
        cover.getCanvas().drawColor(android.graphics.Color.WHITE);
        document.finishPage(cover);
        var page = document.startPage(new android.graphics.pdf.PdfDocument.PageInfo.Builder(595, 842, 2).create());
        page.getCanvas().drawBitmap(music, null, new android.graphics.Rect(0, 0, 595, 842), null);
        document.finishPage(page);
        try (var output = new FileOutputStream(new File(directory, "source.pdf"))) { document.writeTo(output); }
      } finally { document.close(); music.recycle(); }
      score.pages = 2;
      ScoreStructure result = AudiverisAnalysis.run(context, directory, score, 0, 2, () -> false, text -> {});
      assertFalse(result.measures.isEmpty());
      for (var measure : result.measures) assertEquals("Blank cover must not shift page numbers", 1, measure.page);
      try {
        AudiverisAnalysis.run(context, directory, score, 0, 1, () -> false, text -> {});
        fail("An entirely blank score must not replace existing measures");
      } catch (IOException expected) { assertTrue(expected.getMessage().contains("原小节配置保留")); }
    } finally { new File(directory, "source.pdf").delete(); directory.delete(); }
  }

  private File fixture() throws Exception {
    File directory = new File(context.getCacheDir(), "native-test-" + UUID.randomUUID());
    assertTrue(directory.mkdir());
    try (var in =
        new ParcelFileDescriptor.AutoCloseInputStream(
            InstrumentationRegistry.getInstrumentation()
                .getUiAutomation()
                .executeShellCommand("cat /data/local/tmp/folio-native-pdf.pdf"))) {
      Files.copy(in, new File(directory, "source.pdf").toPath());
    }
    assertTrue(
        "Supply the private PDF fixture before this test",
        new File(directory, "source.pdf").length() > 1000);
    return directory;
  }

  private Score score(File directory) throws Exception {
    Score score = new Score("native-test", "Native recognition fixture");
    try (var pdf =
        new PdfRenderer(
            ParcelFileDescriptor.open(
                new File(directory, "source.pdf"), ParcelFileDescriptor.MODE_READ_ONLY))) {
      score.pages = pdf.getPageCount();
    }
    return score;
  }

  @Test
  public void realPdfUsesAndroidRenderingAndOriginalOnDeviceEngine() throws Exception {
    File directory = fixture();
    try {
      Score score = score(directory);
      ScoreStructure result =
          AudiverisAnalysis.run(context, directory, score, 0, score.pages, () -> false, text -> {});
      assertEquals("audiveris-5.11.0", result.method);
      assertTrue("Real corpus must contain measures", result.measures.size() > 100);
      assertFalse(result.reviewed);
      assertFalse(result.enabled);
      assertEquals(score.pages - 1, result.measures.get(result.measures.size() - 1).page);
      Files.write(
          new File(context.getExternalFilesDir(null), "native-pdf-result.json").toPath(),
          result.json().getBytes(StandardCharsets.UTF_8));
    } finally {
      new File(directory, "source.pdf").delete();
      directory.delete();
    }
  }

  @Test
  public void cancellationTerminatesActiveEngineAndCleansImages() throws Exception {
    File directory = fixture();
    AtomicBoolean cancel = new AtomicBoolean();
    AtomicLong requested = new AtomicLong();
    try {
      Score score = score(directory);
      try {
        AudiverisAnalysis.run(
            context,
            directory,
            score,
            0,
            1,
            cancel::get,
            text -> {
              if (text.contains("图像预处理")) {
                requested.compareAndSet(0, SystemClock.elapsedRealtime());
                cancel.set(true);
              }
            });
        fail("An active job must honor cancellation");
      } catch (CancellationException expected) {
        assertTrue("Must cancel during engine execution", requested.get() > 0);
        assertTrue(
            "Cancellation must not wait for the entire page",
            SystemClock.elapsedRealtime() - requested.get() < 7000);
      }
      File[] leftovers =
          context.getCacheDir().listFiles((parent, name) -> name.startsWith("audiveris-"));
      assertNotNull(leftovers);
      assertEquals("Rendered score pages must be removed", 0, leftovers.length);
    } finally {
      new File(directory, "source.pdf").delete();
      directory.delete();
    }
  }
}
