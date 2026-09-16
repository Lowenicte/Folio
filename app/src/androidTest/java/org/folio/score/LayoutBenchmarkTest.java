package org.folio.score;

import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.folio.score.structure.LayoutDetector;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;

/** Opt-in local benchmark. Supply PDF basenames in externalFilesDir/layout-benchmark/. */
@RunWith(AndroidJUnit4.class)
public class LayoutBenchmarkTest {
  @Test
  public void analyzeUserSelectedFixtures() throws Exception {
    String names = InstrumentationRegistry.getArguments().getString("layoutFixtures", "");
    Assume.assumeFalse(names.isBlank());
    var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    File base = new File(context.getExternalFilesDir(null), "layout-benchmark");
    for (String name : names.split(",")) {
      if (!name.matches("[a-zA-Z0-9_-]+")) throw new IllegalArgumentException("Use a basename");
      File outDir = new File(base, name);
      outDir.mkdirs();
      JSONArray pages = new JSONArray();
      try (PdfRenderer pdf =
          new PdfRenderer(
              ParcelFileDescriptor.open(
                  new File(base, name + ".pdf"), ParcelFileDescriptor.MODE_READ_ONLY))) {
        for (int p = 0; p < pdf.getPageCount(); p++) {
          Bitmap bitmap;
          try (PdfRenderer.Page page = pdf.openPage(p)) {
            int w = 1600, h = Math.round(w * (float) page.getHeight() / page.getWidth());
            if ((long) w * h > 3_600_000) {
              w = (int) Math.sqrt(3_600_000.0 * page.getWidth() / page.getHeight());
              h = Math.round(w * (float) page.getHeight() / page.getWidth());
            }
            bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(Color.WHITE);
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
          }
          try {
            int w = bitmap.getWidth(), h = bitmap.getHeight();
            int[] pixels = new int[w * h];
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h);
            long started = android.os.SystemClock.uptimeMillis();
            var rows = LayoutDetector.detect(pixels, w, h, 2, () -> false);
            long elapsed = android.os.SystemClock.uptimeMillis() - started;
            JSONArray regions = new JSONArray();
            int bars = 0;
            for (var row : rows) {
              JSONArray xs = new JSONArray();
              for (float x : row.divisions()) xs.put(x);
              regions.put(
                  new JSONObject()
                      .put("top", row.top())
                      .put("bottom", row.bottom())
                      .put("divisions", xs));
              bars += row.divisions().length - 1;
            }
            pages.put(
                new JSONObject()
                    .put("page", p + 1)
                    .put("width", w)
                    .put("height", h)
                    .put("elapsed_ms", elapsed)
                    .put("systems", rows.size())
                    .put("measures", bars)
                    .put("regions", regions));
            try (var stream =
                new FileOutputStream(
                    new File(
                        outDir, String.format(java.util.Locale.ROOT, "page-%02d.png", p + 1)))) {
              bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream);
            }
          } finally {
            bitmap.recycle();
          }
        }
      }
      try (var stream = new FileOutputStream(new File(outDir, "baseline.json"))) {
        stream.write(pages.toString(2).getBytes(StandardCharsets.UTF_8));
      }
    }
  }
}
