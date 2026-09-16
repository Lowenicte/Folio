package org.folio.score.structure;

import static org.junit.Assert.*;

import android.content.Context;
import android.graphics.Bitmap;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.folio.omr.protocol.ImageLimits;
import org.folio.score.data.Score;
import org.folio.score.reader.PageSource;
import org.junit.*;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class PrivateScores15DeviceTest {
  private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

  private File external(String name) {
    return new File(context.getExternalFilesDir(null), name);
  }

  @Test
  public void imageHighResolutionRecoversAllElevenPagesWithoutChangingReading() throws Exception {
    File folder = external("barcarolle15");
    Assume.assumeTrue(new File(folder, "page-0000.jpg").exists());
    Score score = new Score("private-barcarolle", "Private image regression");
    score.pages = 11;
    try (PageSource source = new PageSource(folder, score)) {
      Bitmap reading = source.render(0, 2400, ImageLimits.MAX_PIXELS);
      Bitmap analysis = source.renderForAnalysis(0, 2400, ImageLimits.MAX_PIXELS);
      assertEquals(1080, reading.getWidth());
      assertEquals(2400, analysis.getWidth());
      assertTrue((long) analysis.getWidth() * analysis.getHeight() <= ImageLimits.MAX_PIXELS);
      reading.recycle();
      analysis.recycle();
    }
    List<String> progress = new ArrayList<>();
    ScoreStructure result =
        AudiverisAnalysis.run(context, folder, score, 0, 11, () -> false, progress::add);
    assertTrue(progress.stream().anyMatch(p -> p.contains("高清")));
    checkPages(result, 11);
    write("barcarolle15-result.json", result);
  }

  @Test
  public void detailedKeyboardScoreCompletesAllSevenPages() throws Exception {
    File input = external("kizuna15.pdf");
    Assume.assumeTrue(input.exists());
    File dir = new File(context.getCacheDir(), "kizuna15-" + UUID.randomUUID());
    assertTrue(dir.mkdir());
    File pdf = new File(dir, "source.pdf");
    Files.copy(input.toPath(), pdf.toPath());
    try {
      Score score = new Score("private-kizuna", "Private PDF regression");
      score.pages = 7;
      ScoreStructure result =
          AudiverisAnalysis.run(context, dir, score, 0, 7, () -> false, p -> {}, true);
      checkPages(result, 7);
      write("kizuna15-result.json", result);
    } finally {
      pdf.delete();
      dir.delete();
    }
  }

  @Test
  public void existingPdfRasterInputsRemainPixelIdentical() throws Exception {
    String[] names = {"railgun.pdf", "zen.pdf", "spring-shadow.pdf"};
    int[] counts = {7, 9, 5};
    for (int n = 0; n < names.length; n++) {
      File input = external(names[n]);
      Assume.assumeTrue(input.exists());
      File dir = new File(context.getCacheDir(), "raster15-" + UUID.randomUUID());
      assertTrue(dir.mkdir());
      File pdf = new File(dir, "source.pdf");
      Files.copy(input.toPath(), pdf.toPath());
      Score score = new Score("raster15", "PDF equivalence");
      score.pages = counts[n];
      try (PageSource source = new PageSource(dir, score)) {
        for (int p = 0; p < score.pages; p++) {
          Bitmap reading = source.render(p, ImageLimits.HIGH_WIDTH, ImageLimits.MAX_PIXELS);
          Bitmap analysis =
              source.renderForAnalysis(p, ImageLimits.HIGH_WIDTH, ImageLimits.MAX_PIXELS);
          assertTrue(names[n] + " page " + p, reading.sameAs(analysis));
          reading.recycle();
          analysis.recycle();
        }
      } finally {
        pdf.delete();
        dir.delete();
      }
    }
  }

  private void checkPages(ScoreStructure result, int pages) {
    assertEquals("audiveris-5.11.0", result.method);
    for (int p = 0; p < pages; p++) {
      final int page = p;
      assertTrue("Missing page " + p, result.measures.stream().anyMatch(m -> m.page == page));
    }
  }

  private void write(String name, ScoreStructure result) throws Exception {
    Files.write(external(name).toPath(), result.json().getBytes(StandardCharsets.UTF_8));
  }
}
