package org.folio.score;

import static org.junit.Assert.*;

import android.app.Instrumentation;
import android.content.*;
import android.graphics.*;
import android.graphics.pdf.PdfDocument;
import android.os.SystemClock;
import android.view.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.google.mediapipe.framework.image.BitmapImageBuilder;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import org.folio.score.data.*;
import org.folio.score.importer.SafeFiles;
import org.folio.score.input.*;
import org.folio.score.reader.*;
import org.folio.score.ui.ReaderActivity;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class ReleaseTest {
  private final Instrumentation test = InstrumentationRegistry.getInstrumentation();
  private final Context context = test.getTargetContext();
  private final FolioApp app = (FolioApp) context.getApplicationContext();

  private Object field(Object object, String name) {
    try {
      Field f = object.getClass().getDeclaredField(name);
      f.setAccessible(true);
      return f.get(object);
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }

  private void idle(ScoreCanvas canvas) throws Exception {
    Object window = field(canvas, "window");
    long until = SystemClock.uptimeMillis() + 10000;
    while (true) {
      synchronized (window) {
        if (!(boolean) field(window, "running")) break;
      }
      if (SystemClock.uptimeMillis() > until) fail("render timeout");
      SystemClock.sleep(25);
    }
    test.waitForIdleSync();
  }

  private void draw(ScoreCanvas canvas, int left, int right) {
    Bitmap out =
        Bitmap.createBitmap(canvas.getWidth(), canvas.getHeight(), Bitmap.Config.ARGB_8888);
    canvas.draw(new Canvas(out));
    RectF l = (RectF) field(canvas, "pageRect"), r = (RectF) field(canvas, "rightRect");
    assertEquals(left, out.getPixel((int) l.centerX(), (int) l.centerY()));
    assertEquals(right, out.getPixel((int) r.centerX(), (int) r.centerY()));
    out.recycle();
  }

  @Test
  public void bundledCameraModelsRunOfflineAndBlankFramesDoNotDetect() throws Exception {
    Bitmap blank = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888);
    blank.eraseColor(Color.GRAY);
    try (var face = CameraInput.faceModel(context);
        var hand = CameraInput.handModel(context);
        var image = new BitmapImageBuilder(blank).build()) {
      for (long time : new long[] {1000, 1100, 1200}) {
        assertTrue(face.detectForVideo(image, time).faceLandmarks().isEmpty());
        assertTrue(hand.detectForVideo(image, time).landmarks().isEmpty());
      }
    } finally {
      blank.recycle();
    }
  }

  @Test
  public void cameraPipelineProducesFramesAndStopsOnPause() throws Exception {
    test.getUiAutomation()
        .grantRuntimePermission(context.getPackageName(), android.Manifest.permission.CAMERA);
    var prefs = context.getSharedPreferences("reader-inputs", Context.MODE_PRIVATE);
    prefs.edit().clear().putBoolean("wink", true).putBoolean("wave", true).commit();
    if (app.store.get("demo-morning") == null) DemoFactory.create(context, app.store);
    ReaderActivity reader =
        (ReaderActivity)
            test.startActivitySync(
                new Intent(context, ReaderActivity.class)
                    .putExtra("score", "demo-morning")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      test.waitForIdleSync();
      var inputs = (HandsFreeControls) field(reader, "inputs");
      long until = SystemClock.uptimeMillis() + 15000;
      String status;
      do {
        String[] value = {""};
        test.runOnMainSync(() -> value[0] = (String) field(inputs, "cameraStatus"));
        status = value[0];
        if (status.contains("滑动待命") || status.contains("手部已跟踪")) break;
        SystemClock.sleep(100);
      } while (SystemClock.uptimeMillis() < until);
      assertTrue(
          "Camera frames missing: " + status, status.contains("滑动待命") || status.contains("手部已跟踪"));
      test.runOnMainSync(inputs::pause);
      assertNull(field(field(inputs, "camera"), "analysis"));
    } finally {
      test.runOnMainSync(reader::finish);
      test.waitForIdleSync();
      prefs.edit().clear().commit();
    }
  }

  @Test
  public void captureLandscapeReaderAndInputControls() throws Exception {
    if (app.store.get("demo-morning") == null) DemoFactory.create(context, app.store);
    Score score = app.store.get("demo-morning");
    score.spread = true;
    score.position = 0;
    app.store.save(score);
    ReaderActivity reader =
        (ReaderActivity)
            test.startActivitySync(
                new Intent(context, ReaderActivity.class)
                    .putExtra("score", score.id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      test.waitForIdleSync();
      idle((ScoreCanvas) field(reader, "canvas"));
      test.runOnMainSync(reader::center);
      SystemClock.sleep(300);
      shot("reader-spread-full-v1.png");
      test.runOnMainSync(reader::center);
      SystemClock.sleep(300);
      shot("reader-spread-controls-v1.png");
      test.runOnMainSync(() -> ((HandsFreeControls) field(reader, "inputs")).show());
      test.waitForIdleSync();
      shot("reader-inputs-v1.png");
    } finally {
      test.runOnMainSync(reader::finish);
      test.waitForIdleSync();
    }
  }

  private void shot(String name) throws Exception {
    Bitmap image = test.getUiAutomation().takeScreenshot();
    try (var out = new FileOutputStream(new File(context.getExternalFilesDir(null), name))) {
      image.compress(Bitmap.CompressFormat.PNG, 100, out);
    }
    image.recycle();
  }

  @Test
  public void spreadFramesAndRightPageInkRemainAttachedToSourcePage() throws Exception {
    Score score = new Score(UUID.randomUUID().toString(), "Spread regression fixture");
    score.pages = 5;
    score.spread = true;
    File directory = app.store.directory(score.id);
    directory.mkdirs();
    int[] colors = {Color.RED, Color.BLUE, Color.GREEN, Color.YELLOW, Color.CYAN};
    PdfDocument pdf = new PdfDocument();
    try {
      for (int i = 0; i < 5; i++) {
        var page = pdf.startPage(new PdfDocument.PageInfo.Builder(600, 840, i).create());
        page.getCanvas().drawColor(colors[i]);
        pdf.finishPage(page);
      }
      try (var out = new FileOutputStream(new File(directory, "source.pdf"))) {
        pdf.writeTo(out);
      }
    } finally {
      pdf.close();
    }
    app.store.save(score);
    ReaderActivity reader =
        (ReaderActivity)
            test.startActivitySync(
                new Intent(context, ReaderActivity.class)
                    .putExtra("score", score.id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      test.waitForIdleSync();
      ScoreCanvas canvas = (ScoreCanvas) field(reader, "canvas");
      test.runOnMainSync(() -> canvas.animations(false));
      PageTurnController turns = new PageTurnController(5, 0, false);
      turns.spread(true, false);
      test.runOnMainSync(
          () -> {
            canvas.paper(PaperStyle.WHITE);
            canvas.display(turns);
          });
      idle(canvas);
      test.runOnMainSync(
          () -> {
            draw(canvas, Color.RED, Color.BLUE);
            canvas.stylusOnly(false);
            canvas.pen(true);
            canvas.color(Color.BLACK);
            RectF right = (RectF) field(canvas, "rightRect");
            long t = SystemClock.uptimeMillis();
            MotionEvent down =
                MotionEvent.obtain(
                    t,
                    t,
                    MotionEvent.ACTION_DOWN,
                    right.left + right.width() * .2f,
                    right.top + right.height() * .2f,
                    0);
            MotionEvent up =
                MotionEvent.obtain(
                    t,
                    t + 50,
                    MotionEvent.ACTION_UP,
                    right.left + right.width() * .3f,
                    right.top + right.height() * .3f,
                    0);
            canvas.onTouchEvent(down);
            canvas.onTouchEvent(up);
            down.recycle();
            up.recycle();
            canvas.pen(false);
          });
      app.io.submit(() -> {}).get(5, TimeUnit.SECONDS);
      assertEquals(1, Ink.decode(app.store.ink(score.id, 1)).size());
      assertTrue(Ink.decode(app.store.ink(score.id, 0)).isEmpty());
      Ink.Point point = Ink.decode(app.store.ink(score.id, 1)).get(0).points.get(0);
      assertEquals(.2f, point.x(), .01f);
      assertEquals(.2f, point.y(), .01f);
      test.runOnMainSync(
          () -> {
            turns.turn(PageTurnController.Command.NEXT);
            canvas.display(turns);
          });
      idle(canvas);
      test.runOnMainSync(() -> draw(canvas, Color.GREEN, Color.YELLOW));
      test.runOnMainSync(
          () -> {
            turns.turn(PageTurnController.Command.NEXT);
            canvas.display(turns);
          });
      idle(canvas);
      test.runOnMainSync(() -> draw(canvas, Color.CYAN, Color.WHITE));
      test.runOnMainSync(
          () -> {
            turns.jump(0);
            turns.spread(true, true);
            turns.turn(PageTurnController.Command.NEXT);
            canvas.display(turns);
          });
      idle(canvas);
      test.runOnMainSync(() -> draw(canvas, Color.BLUE, Color.GREEN));
      test.runOnMainSync(
          () -> {
            turns.spread(false, true);
            canvas.display(turns);
          });
      idle(canvas);
      assertEquals(1, turns.page());
      assertFalse((boolean) field(canvas, "spread"));
      assertEquals(1, Ink.decode(app.store.ink(score.id, 1)).size());
    } finally {
      test.runOnMainSync(reader::finish);
      test.waitForIdleSync();
      app.io.submit(() -> {}).get(5, TimeUnit.SECONDS);
      app.store.delete(score.id);
      SafeFiles.deleteTree(app.store.root(), directory);
    }
  }

  @Test
  public void inputSettingsDoNotOpenCameraByDefaultOrTurnWhileLearning() throws Exception {
    var prefs = context.getSharedPreferences("reader-inputs", Context.MODE_PRIVATE);
    prefs.edit().clear().commit();
    if (app.store.get("demo-morning") == null) DemoFactory.create(context, app.store);
    ReaderActivity reader =
        (ReaderActivity)
            test.startActivitySync(
                new Intent(context, ReaderActivity.class)
                    .putExtra("score", "demo-morning")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      test.waitForIdleSync();
      var inputs = (HandsFreeControls) field(reader, "inputs");
      var camera = field(inputs, "camera");
      assertNull(field(camera, "analysis"));
      test.runOnMainSync(inputs::show);
      test.waitForIdleSync();
      assertNull(field(camera, "analysis"));
      int before = ((PageTurnController) field(reader, "turns")).position();
      prefs.edit().putBoolean("midi", true).commit();
      Method receive =
          HandsFreeControls.class.getDeclaredMethod("receive", int.class, int.class, int.class);
      receive.setAccessible(true);
      test.runOnMainSync(
          () -> {
            try {
              receive.invoke(inputs, 0xB0, 66, 127);
              receive.invoke(inputs, 0xB0, 66, 0);
            } catch (Exception e) {
              throw new AssertionError(e);
            }
          });
      assertEquals(before, ((PageTurnController) field(reader, "turns")).position());
      test.runOnMainSync(() -> ((android.app.AlertDialog) field(inputs, "dialog")).dismiss());
      test.waitForIdleSync();
      assertNull(field(camera, "analysis"));
    } finally {
      test.runOnMainSync(reader::finish);
      test.waitForIdleSync();
      prefs.edit().clear().commit();
    }
  }
}
