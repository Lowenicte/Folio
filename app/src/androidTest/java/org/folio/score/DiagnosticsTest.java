package org.folio.score;

import static org.junit.Assert.*;

import android.app.Instrumentation;
import android.content.*;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.folio.score.data.DemoFactory;
import org.folio.score.diagnostics.*;
import org.folio.score.reader.PageTurnController;
import org.folio.score.ui.ReaderActivity;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class DiagnosticsTest {
  final Instrumentation test = InstrumentationRegistry.getInstrumentation();
  final Context context = test.getTargetContext();
  final Diagnostics log = Diagnostics.get();

  private Map<String, String> export() throws Exception {
    var out = new ByteArrayOutputStream();
    log.export(out);
    try (var file =
        new FileOutputStream(
            new File(context.getExternalFilesDir(null), "diagnostics-sample.zip"))) {
      file.write(out.toByteArray());
    }
    var files = new LinkedHashMap<String, String>();
    try (var in = new ZipInputStream(new ByteArrayInputStream(out.toByteArray()))) {
      ZipEntry e;
      while ((e = in.getNextEntry()) != null)
        files.put(
            e.getName(), new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
    }
    return files;
  }

  @Test
  public void exportContainsEventsAndRedactedFailureButNoPrivatePreference() throws Exception {
    log.enabled(false);
    log.clear();
    log.enabled(true);
    context
        .getSharedPreferences("reader-inputs", 0)
        .edit()
        .putString("device", "AA:BB:CC:DD:EE:FF")
        .commit();
    try {
      Diagnostics.event("user_marker", "category", "wink_missed");
      Diagnostics.failure("test", new IOException("content://private/secret-score.pdf"));
      var files = export();
      String all = files.toString();
      assertTrue(files.containsKey("metadata.json"));
      assertTrue(files.containsKey("README.txt"));
      assertTrue(all.contains("user_marker"));
      assertTrue(all.contains("java.io.IOException"));
      assertFalse(all.contains("secret-score"));
      assertFalse(all.contains("AA:BB:CC"));
      for (var entry : files.entrySet())
        if (entry.getKey().endsWith("jsonl"))
          for (String line : entry.getValue().split("\n")) {
            var json = new JSONObject(line);
            assertEquals(1, json.getInt("schema"));
            assertTrue(json.has("uptime_ms"));
          }
    } finally {
      context.getSharedPreferences("reader-inputs", 0).edit().remove("device").commit();
    }
  }

  @Test
  public void pauseStopsCollectionAndClearRemovesOldEvents() throws Exception {
    log.enabled(true);
    Diagnostics.event("before_pause_unique");
    log.enabled(false);
    Diagnostics.event("should_not_exist_unique");
    String all = export().toString();
    assertTrue(all.contains("before_pause_unique"));
    assertFalse(all.contains("should_not_exist_unique"));
    log.clear();
    assertFalse(export().toString().contains("before_pause_unique"));
    log.enabled(true);
  }

  @Test
  public void sourceAndActualPageResultAreCorrelated() throws Exception {
    log.enabled(true);
    FolioApp app = (FolioApp) context.getApplicationContext();
    if (app.store.get("demo-morning") == null) DemoFactory.create(context, app.store);
    ReaderActivity reader =
        (ReaderActivity)
            test.startActivitySync(
                new Intent(context, ReaderActivity.class)
                    .putExtra("score", "demo-morning")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      test.runOnMainSync(
          () -> {
            reader.dispatch(PageTurnController.Command.FIRST, "test_reset");
            reader.dispatch(PageTurnController.Command.NEXT, "diagnostic_test_wink");
          });
      boolean found = false;
      for (var entry : export().entrySet())
        if (entry.getKey().endsWith("jsonl"))
          for (String line : entry.getValue().split("\n")) {
            var event = new JSONObject(line);
            if (event.optString("source").equals("diagnostic_test_wink")) {
              assertEquals("page_turn", event.getString("event"));
              assertEquals(0, event.getInt("before"));
              assertTrue(event.getBoolean("changed"));
              assertTrue(event.getInt("after") > 0);
              found = true;
            }
          }
      assertTrue(found);
    } finally {
      test.runOnMainSync(reader::finish);
      test.waitForIdleSync();
    }
  }

  @Test
  public void crashArchiveUsesIndependentPathAndIsCleared() throws Exception {
    var method = Diagnostics.class.getDeclaredMethod("archiveCrash", Throwable.class);
    method.setAccessible(true);
    method.invoke(log, new IllegalStateException("private/path/should-not-leak"));
    var files = export();
    assertTrue(files.containsKey("last-crash.json"));
    JSONObject crash = new JSONObject(files.get("last-crash.json"));
    assertEquals("uncaught_exception", crash.getString("event"));
    assertTrue(crash.toString().contains("IllegalStateException"));
    assertFalse(crash.toString().contains("should-not-leak"));
    log.clear();
    assertFalse(export().containsKey("last-crash.json"));
  }

  @Test
  public void diagnosticsScreenOpensAndCanBeCaptured() throws Exception {
    var activity =
        test.startActivitySync(
            new Intent(context, DiagnosticsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      test.waitForIdleSync();
      SystemClock.sleep(300);
      var bitmap = test.getUiAutomation().takeScreenshot();
      assertNotNull(bitmap);
      try (var out =
          new FileOutputStream(
              new File(context.getExternalFilesDir(null), "test1-diagnostics.png"))) {
        bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
      }
      bitmap.recycle();
    } finally {
      test.runOnMainSync(activity::finish);
      test.waitForIdleSync();
    }
  }
}
