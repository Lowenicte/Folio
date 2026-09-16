package org.folio.score.structure;

import static org.junit.Assert.*;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import org.folio.omr.protocol.ImageLimits;
import org.folio.score.data.Score;
import org.folio.score.diagnostics.EngineFailureReport;
import org.folio.score.reader.PageSource;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;

/** Private corpus files are supplied on the test device, never packaged in the app. */
@RunWith(AndroidJUnit4.class)
public class ResolutionDeviceTest {
  private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

  @Test
  public void springShadowFitsBudgetAndRecoversAllFivePages() throws Exception {
    List<String> progress = new ArrayList<>();
    ScoreStructure result = analyze("spring-shadow.pdf", 5, progress);
    assertTrue(progress.stream().anyMatch(s -> s.contains("高清")));
    for (int page = 0; page < 5; page++) {
      final int index = page;
      assertTrue(
          "No candidates on page " + (page + 1),
          result.measures.stream().anyMatch(m -> m.page == index));
    }
    save("spring-shadow-result.json", result);
  }

  @Test
  public void zenRecoversAllNinePagesWithOneHighResolutionRetry() throws Exception {
    List<String> progress = new ArrayList<>();
    ScoreStructure result = analyze("zen.pdf", 9, progress);
    assertTrue(progress.stream().anyMatch(s -> s.contains("高清")));
    for (int page = 0; page < 9; page++) {
      final int index = page;
      assertTrue(
          "No candidates on page " + (page + 1),
          result.measures.stream().anyMatch(m -> m.page == index));
    }
    byte[] report = EngineFailureReport.read(context);
    assertNotNull(report);
    assertTrue(
        new JSONObject(new String(report, java.nio.charset.StandardCharsets.UTF_8))
            .getString("launcher_and_java")
            .contains("stage=logging_ready level=INFO"));
    assertTrue(
        new JSONObject(new String(report, java.nio.charset.StandardCharsets.UTF_8))
            .getString("launcher_and_java")
            .contains("reason=LOW_RESOLUTION"));
    save("zen-result.json", result);
  }

  @Test
  public void railgunKeepsNormalResolutionAndAllSevenPages() throws Exception {
    List<String> progress = new ArrayList<>();
    ScoreStructure result = analyze("railgun.pdf", 7, progress);
    assertFalse(progress.stream().anyMatch(s -> s.contains("高清")));
    for (int page = 0; page < 7; page++) {
      final int index = page;
      assertTrue(result.measures.stream().anyMatch(m -> m.page == index));
    }
    save("railgun-result.json", result);
  }

  private ScoreStructure analyze(String name, int pages, List<String> progress) throws Exception {
    File input = new File(context.getExternalFilesDir(null), name);
    Assume.assumeTrue("Requires private corpus file " + name, input.isFile());
    File dir = new File(context.getCacheDir(), "resolution-test-" + UUID.randomUUID());
    assertTrue(dir.mkdir());
    File source = new File(dir, "source.pdf");
    Files.copy(input.toPath(), source.toPath());
    try {
      Score score = new Score(UUID.randomUUID().toString(), "Resolution test");
      score.pages = pages;
      try (PageSource sourcePages = new PageSource(dir, score)) {
        for (int page = 0; page < pages; page++) {
          android.graphics.Bitmap bitmap =
              sourcePages.render(page, ImageLimits.HIGH_WIDTH, ImageLimits.MAX_PIXELS);
          try {
            assertTrue(
                "High-resolution input exceeds engine pixel limit",
                (long) bitmap.getWidth() * bitmap.getHeight() <= ImageLimits.MAX_PIXELS);
          } finally {
            bitmap.recycle();
          }
        }
      }
      return AudiverisAnalysis.run(context, dir, score, 0, pages, () -> false, progress::add);
    } finally {
      source.delete();
      dir.delete();
    }
  }

  private void save(String name, ScoreStructure result) throws Exception {
    assertEquals("audiveris-5.11.0", result.method);
    assertFalse(result.reviewed);
    Files.write(
        new File(context.getExternalFilesDir(null), name).toPath(),
        result.json().getBytes(java.nio.charset.StandardCharsets.UTF_8));
  }
}
