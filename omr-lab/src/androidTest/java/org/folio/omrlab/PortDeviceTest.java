// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omrlab;

import static org.junit.Assert.*;

import android.app.Activity;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.file.*;
import org.folio.omr.GeometryProbe;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class PortDeviceTest {
  @Test
  public void pdfScreenAndRecreation() throws Exception {
    var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    File pdf = new File(context.getCacheDir(), "railgun.pdf");
    try (InputStream in = fixture("railgun.pdf");
        OutputStream out = new FileOutputStream(pdf)) {
      byte[] b = new byte[8192];
      for (int n; (n = in.read(b)) != -1; ) out.write(b, 0, n);
    }
    try (var scenario = androidx.test.core.app.ActivityScenario.launch(LabActivity.class)) {
      scenario.onActivity(
          a ->
              a.onActivityResult(
                  1,
                  Activity.RESULT_OK,
                  new android.content.Intent()
                      .setDataAndType(android.net.Uri.fromFile(pdf), "application/pdf")));
      awaitResult(scenario);
      scenario.recreate();
      awaitResult(scenario);
      Bitmap screenshot =
          InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
      assertNotNull(screenshot);
      try (OutputStream out =
          new FileOutputStream(new File(context.getFilesDir(), "lab-screen.png"))) {
        screenshot.compress(Bitmap.CompressFormat.PNG, 100, out);
      } finally {
        screenshot.recycle();
      }
    }
  }

  private void awaitResult(androidx.test.core.app.ActivityScenario<LabActivity> scenario)
      throws Exception {
    java.util.concurrent.atomic.AtomicBoolean ready =
        new java.util.concurrent.atomic.AtomicBoolean();
    long deadline = System.currentTimeMillis() + 15000;
    while (System.currentTimeMillis() < deadline && !ready.get()) {
      scenario.onActivity(
          a -> {
            try {
              var field = LabActivity.class.getDeclaredField("result");
              field.setAccessible(true);
              ready.set(field.get(a) != null);
            } catch (Exception e) {
              throw new AssertionError(e);
            }
          });
      if (!ready.get()) Thread.sleep(100);
    }
    assertTrue("PDF screen did not finish", ready.get());
  }

  @Test
  public void polygonDependencyRunsOnAndroid() {
    assertEquals(25, GeometryProbe.smokeTest(), 1e-9);
  }

  @Test
  public void realPagesAndPdfRenderer() throws Exception {
    var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    JSONArray pages = new JSONArray();
    for (String score : new String[] {"beethoven", "railgun"}) {
      int count = score.equals("beethoven") ? 17 : 7;
      for (int p = 0; p < count; p++) {
        Bitmap bitmap;
        try (InputStream stream =
            fixture(
                score + "/page-" + String.format(java.util.Locale.ROOT, "%02d", p + 1) + ".png")) {
          bitmap = BitmapFactory.decodeStream(stream);
        }
        assertNotNull("Missing benchmark fixture " + score + " page " + p, bitmap);
        try {
          var result = AndroidProbe.analyze(bitmap);
          JSONObject json = AndroidProbe.diagnostics(result, p, count);
          json.put("score", score);
          pages.put(json);
          assertTrue("No staff on " + score + " page " + p, result.staves().size() > 0);
        } finally {
          bitmap.recycle();
        }
      }
      File pdf = new File(context.getCacheDir(), score + ".pdf");
      try (InputStream in = fixture(score + ".pdf");
          OutputStream out = new FileOutputStream(pdf)) {
        byte[] buffer = new byte[8192];
        for (int n; (n = in.read(buffer)) != -1; ) out.write(buffer, 0, n);
      }
      try (ParcelFileDescriptor fd =
              ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY);
          PdfRenderer renderer = new PdfRenderer(fd);
          PdfRenderer.Page page = renderer.openPage(0)) {
        assertEquals(score.equals("beethoven") ? 17 : 7, renderer.getPageCount());
        double scale = 1600.0 / page.getWidth();
        Bitmap bitmap =
            Bitmap.createBitmap(
                1600, (int) Math.round(page.getHeight() * scale), Bitmap.Config.ARGB_8888);
        try {
          bitmap.eraseColor(Color.WHITE);
          page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
          var result = AndroidProbe.analyze(bitmap);
          JSONObject json = AndroidProbe.diagnostics(result, 0, renderer.getPageCount());
          json.put("score", score + "-native-pdf");
          pages.put(json);
          assertTrue(result.staves().size() > 0);
        } finally {
          bitmap.recycle();
        }
      }
    }
    Files.write(
        new File(context.getFilesDir(), "android.json").toPath(),
        pages.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));
  }

  private InputStream fixture(String name) {
    // Test-only shell identity reads private fixtures; no storage permission in the app.
    return new ParcelFileDescriptor.AutoCloseInputStream(
        InstrumentationRegistry.getInstrumentation()
            .getUiAutomation()
            .executeShellCommand("cat /data/local/tmp/folio-omr-port/" + name));
  }
}
