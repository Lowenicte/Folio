package org.folio.score;

import static org.junit.Assert.*;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.pdf.PdfDocument;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import org.folio.score.audio.PracticeTransport;
import org.folio.score.data.*;
import org.folio.score.importer.SafeFiles;
import org.folio.score.reader.*;
import org.folio.score.structure.*;
import org.folio.score.ui.ReaderActivity;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class StructureDeviceTest {
  final Instrumentation test = InstrumentationRegistry.getInstrumentation();
  final Context c = test.getTargetContext();
  final FolioApp app = (FolioApp) c.getApplicationContext();

  Object field(Object o, String key) {
    try {
      var f = o.getClass().getDeclaredField(key);
      f.setAccessible(true);
      return f.get(o);
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }

  void set(Object o, String key, Object value) {
    try {
      var f = o.getClass().getDeclaredField(key);
      f.setAccessible(true);
      f.set(o, value);
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }

  void call(Object o, String key) {
    try {
      var f = o.getClass().getDeclaredMethod(key);
      f.setAccessible(true);
      f.invoke(o);
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }

  void until(java.util.function.BooleanSupplier ready) {
    until(ready, 20000);
  }

  void until(java.util.function.BooleanSupplier ready, long timeoutMs) {
    long end = SystemClock.uptimeMillis() + timeoutMs;
    while (true) {
      boolean[] ok = {false};
      test.runOnMainSync(() -> ok[0] = ready.getAsBoolean());
      if (ok[0]) return;
      if (SystemClock.uptimeMillis() > end) fail("Timed out");
      SystemClock.sleep(30);
    }
  }

  ReaderActivity open(Score s) {
    ReaderActivity a =
        (ReaderActivity)
            test.startActivitySync(
                new Intent(c, ReaderActivity.class)
                    .putExtra("score", s.id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    until(
        () ->
            (boolean) field(field(a, "structure"), "loaded")
                && !(boolean) field(field(a, "canvas"), "loading"));
    return a;
  }

  void close(ReaderActivity a) {
    test.runOnMainSync(a::finish);
    test.waitForIdleSync();
  }

  void remove(Score s) throws Exception {
    app.io.submit(() -> {}).get(5, TimeUnit.SECONDS);
    app.store.delete(s.id);
    SafeFiles.deleteTree(app.store.root(), app.store.directory(s.id));
  }

  Score fixture() throws Exception {
    Score s = new Score(UUID.randomUUID().toString(), "几何分析测试 · 原创");
    s.pages = 3;
    s.bpm = 120;
    File dir = app.store.directory(s.id);
    dir.mkdirs();
    PdfDocument doc = new PdfDocument();
    try {
      for (int p = 0; p < 3; p++) {
        var page = doc.startPage(new PdfDocument.PageInfo.Builder(800, 1120, p).create());
        Canvas g = page.getCanvas();
        g.drawColor(Color.WHITE);
        Paint ink = new Paint();
        ink.setColor(Color.BLACK);
        ink.setStrokeWidth(1.4f);
        ink.setTextSize(28);
        g.drawText("Folio / Geometry study " + (p + 1), 65, 80, ink);
        for (int top : new int[] {200, 620})
          for (int staff = 0; staff < 2; staff++) {
            int y = top + staff * 110;
            for (int line = 0; line < 5; line++)
              g.drawLine(65, y + line * 12, 735, y + line * 12, ink);
            for (int x : new int[] {65, 290, 510, 735}) g.drawLine(x, y, x, y + 48, ink);
            for (int x : new int[] {160, 220, 370, 430, 590, 670}) {
              g.drawOval(x - 5, y + 30, x + 5, y + 38, ink);
              g.drawLine(x + 5, y + 34, x + 5, y + 5, ink);
            }
          }
        doc.finishPage(page);
      }
      try (var out = new FileOutputStream(new File(dir, "source.pdf"))) {
        doc.writeTo(out);
      }
    } finally {
      doc.close();
    }
    app.store.save(s);
    return s;
  }

  void shot(String name) throws Exception {
    Bitmap b = test.getUiAutomation().takeScreenshot();
    try (var out = new FileOutputStream(new File(c.getExternalFilesDir(null), name))) {
      b.compress(Bitmap.CompressFormat.PNG, 100, out);
    }
    b.recycle();
  }

  ScoreStructure model() {
    ScoreStructure m = new ScoreStructure();
    m.measures.add(new ScoreStructure.Measure(0, 0, .1f, .2f, .5f, .4f));
    m.measures.add(new ScoreStructure.Measure(1, 0, .1f, .2f, .5f, .4f));
    return m;
  }

  @Test
  public void originalEngravedPianoProducesFiveSystems() throws Exception {
    if (app.store.get("demo-morning") == null) DemoFactory.create(c, app.store);
    Score score = app.store.get("demo-morning");
    try (PageSource source = new PageSource(app.store.directory(score.id), score)) {
      Bitmap page = source.render(0, 1600, 3_600_000);
      int w = page.getWidth(), h = page.getHeight();
      int[] pixels = new int[w * h];
      page.getPixels(pixels, 0, w, 0, 0, w, h);
      page.recycle();
      var rows = LayoutDetector.detect(pixels, w, h, 2, () -> false);
      assertEquals(5, rows.size());
      for (var row : rows)
        assertEquals("four measures per engraved system", 5, row.divisions().length);
    }
  }

  @Test
  public void compoundMeterPickupRepeatOffsetAndRoundTrip() throws Exception {
    ScoreStructure m = model();
    m.numerator = 6;
    m.denominator = 8;
    m.tempoUnit = 1.5;
    m.path = "1,2,1";
    m.measures.get(0).quarters = .75;
    m.reviewed = true;
    m.enabled = true;
    ScoreStructure copy = ScoreStructure.parse(m.json(), 3);
    assertTrue(copy.enabled);
    assertEquals(.75, copy.measures.get(0).quarters, 0);
    MeasureTimeline t = new MeasureTimeline(copy);
    assertNull(t.at(199, 60, 200, 1.5));
    assertEquals(0, t.at(200, 60, 200, 1.5).measure());
    assertEquals(1, t.at(700, 60, 200, 1.5).measure());
    assertEquals(.5, t.at(1700, 60, 200, 1.5).fraction(), .0001);
    assertEquals(0, t.at(2700, 60, 200, 1.5).measure());
    assertTrue(t.at(3200, 60, 200, 1.5).finished());
    assertEquals(700, t.timeFor(1, 60, 200, 1.5));
    copy.measures.get(0).left = -.1f;
    assertThrows(org.json.JSONException.class, () -> ScoreStructure.parse(copy.json(), 3));
    m.changed();
    assertFalse(m.reviewed);
    assertTrue("Editing preserves the playback preference; reviewed gates execution", m.enabled);
    assertEquals("", m.path);
  }

  @Test
  public void renderedPdfAnalysisConfirmationPersistenceAndCancel() throws Exception {
    Score s = fixture();
    ReaderActivity a = open(s);
    StructureControls controls = (StructureControls) field(a, "structure");
    try {
      StructureControls first = controls;
      test.runOnMainSync(() -> first.analyze(true));
      until(() -> !(boolean) field(first, "busy"), 240000);
      ScoreStructure data = (ScoreStructure) field(controls, "data");
      assertTrue("Original Audiveris must produce candidates", data.measures.size() > 6);
      assertEquals("audiveris-5.11.0", data.method);
      int expectedMeasures = data.measures.size();
      String route = "1-6,1-3,7-" + expectedMeasures;
      assertFalse(data.reviewed);
      assertFalse(controls.following());
      ScoreStructure initial = data;
      test.runOnMainSync(
          () -> {
            initial.reviewed = true;
            initial.path = route;
            call(first, "save");
          });
      // A queued atomic write must finish even when the reader closes immediately.
      close(a);
      ((ExecutorService) field(controls, "worker")).awaitTermination(10, TimeUnit.SECONDS);
      a = open(s);
      controls = (StructureControls) field(a, "structure");
      data = (ScoreStructure) field(controls, "data");
      assertEquals(expectedMeasures, data.measures.size());
      assertTrue(data.reviewed);
      assertEquals(route, data.path);
      StructureControls active = controls;
      ScoreStructure original = data;
      test.runOnMainSync(
          () -> {
            try {
              var f = active.getClass().getDeclaredMethod("runAnalysis", boolean.class);
              f.setAccessible(true);
              f.invoke(active, true);
              set(active, "cancel", true);
            } catch (Exception e) {
              throw new AssertionError(e);
            }
          });
      until(() -> !(boolean) field(active, "busy"));
      assertEquals(expectedMeasures, original.measures.size());
      assertTrue(original.reviewed);
      assertEquals(route, original.path);
      test.runOnMainSync(active::show);
      test.waitForIdleSync();
      shot("structure13-settings.png");
    } finally {
      close(a);
      remove(s);
    }
  }

  @Test
  public void playHidesControlsAndManualTurnContinuesAtDestination() throws Exception {
    Score s = fixture();
    ScoreStructure m = model();
    m.measures.get(0).quarters = 4;
    m.measures.get(1).quarters = 64;
    m.measures.add(new ScoreStructure.Measure(2, 0, .1f, .2f, .5f, .4f));
    m.measures.get(2).quarters = 64;
    m.reviewed = true;
    m.enabled = true;
    Files.write(
        new File(app.store.directory(s.id), "structure.json").toPath(),
        m.json().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    ReaderActivity a = open(s);
    try {
      PracticeTransport t = (PracticeTransport) field(a, "transport");
      PageTurnController turns = (PageTurnController) field(a, "turns");
      test.runOnMainSync(
          () -> {
            t.countInBars = 0;
            ((android.view.View) field(a, "bpmText")).performClick();
            assertTrue(t.playing());
            assertFalse((boolean) field(a, "chrome"));
          });
      until(() -> turns.page() == 1);
      assertTrue(t.playing());
      until(() -> !(boolean) field(field(a, "canvas"), "loading"));
      SystemClock.sleep(220);
      shot("structure13-cursor.png");
      test.runOnMainSync(
          () -> {
            a.dispatch(PageTurnController.Command.NEXT, "test");
            assertTrue(t.playing());
            assertEquals(2, turns.page());
            assertTrue(t.position() >= 34000 && t.position() < 34500);
            assertEquals(2, (int) field(field(a, "canvas"), "cursor"));
            a.dispatch(PageTurnController.Command.PREVIOUS, "test");
            assertTrue(t.playing());
            assertEquals(1, turns.page());
            assertTrue(t.position() >= 2000 && t.position() < 2500);
            assertEquals(1, (int) field(field(a, "canvas"), "cursor"));
          });
      test.runOnMainSync(
          () -> {
            t.pause();
            a.center();
            assertTrue((boolean) field(a, "chrome"));
            var controls = (StructureControls) field(a, "structure");
            controls.selected(1, 0, .3f);
            var menu = (AlertDialog) field(controls, "measurePanel");
            var list = menu.getListView();
            list.performItemClick(list.getChildAt(0), 0, list.getAdapter().getItemId(0));
            assertTrue(t.playing());
            assertFalse((boolean) field(a, "chrome"));
          });
    } finally {
      close(a);
      remove(s);
    }
  }

  @Test
  public void jpegPageUsesSameAnalysisPipeline() throws Exception {
    Score pdf = fixture(), image = new Score(UUID.randomUUID().toString(), "JPEG geometry fixture");
    image.kind = "IMAGES";
    File dir = app.store.directory(image.id);
    dir.mkdirs();
    try (PageSource source = new PageSource(app.store.directory(pdf.id), pdf)) {
      Bitmap b = source.render(0, 1600, 3_600_000);
      try (var out = new FileOutputStream(new File(dir, "page-0000.jpg"))) {
        b.compress(Bitmap.CompressFormat.JPEG, 85, out);
      } finally {
        b.recycle();
      }
    }
    app.store.save(image);
    ReaderActivity a = open(image);
    try {
      StructureControls controls = (StructureControls) field(a, "structure");
      test.runOnMainSync(() -> controls.analyze(true));
      until(() -> !(boolean) field(controls, "busy"), 180000);
      var found = (ScoreStructure) field(controls, "data");
      assertTrue(found.measures.size() > 0);
      assertEquals("audiveris-5.11.0", found.method);
    } finally {
      close(a);
      remove(image);
      remove(pdf);
    }
  }

  @Test
  public void reviewedEngravingOverlayAndBookVisuals() throws Exception {
    if (app.store.get("demo-morning") == null) DemoFactory.create(c, app.store);
    Score s = new Score(UUID.randomUUID().toString(), "晨光 · 小节分析");
    s.pages = 3;
    s.spread = true;
    app.store.directory(s.id).mkdirs();
    Files.copy(
        new File(app.store.directory("demo-morning"), "source.pdf").toPath(),
        new File(app.store.directory(s.id), "source.pdf").toPath());
    // This is a renderer test: known authored geometry avoids coupling visuals to OMR heuristics.
    // The demo's two staves have no connecting brace/bar and Audiveris treats them separately.
    ScoreStructure authored = new ScoreStructure();
    for (int p = 0; p < 3; p++)
      for (int system = 0; system < 5; system++)
        for (int bar = 0; bar < 4; bar++)
          authored.measures.add(
              new ScoreStructure.Measure(
                  p,
                  system,
                  (110 + bar * 156) / 800f,
                  (235 + system * 157) / 1130f,
                  (110 + (bar + 1) * 156) / 800f,
                  (338 + system * 157) / 1130f));
    Files.write(
        new File(app.store.directory(s.id), "structure.json").toPath(),
        authored.json().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    app.store.save(s);
    ReaderActivity a = open(s);
    try {
      StructureControls controls = (StructureControls) field(a, "structure");
      ScoreCanvas canvas = (ScoreCanvas) field(a, "canvas");
      ScoreStructure m = (ScoreStructure) field(controls, "data");
      assertEquals(60, m.measures.size());
      test.runOnMainSync(
          () -> {
            m.reviewed = true;
            m.enabled = true;
            call(controls, "save");
            ((PracticeTransport) field(a, "transport")).seek(1000);
            controls.tick();
            call(a, "center");
          });
      SystemClock.sleep(350);
      shot("structure13-book.png");
      test.runOnMainSync(
          () -> {
            m.enabled = false;
            m.boxes = false;
            call(controls, "save");
          });
      SystemClock.sleep(100);
      shot("paper13-book.png");
    } finally {
      close(a);
      remove(s);
    }
  }

  @Test
  public void animatedHalfTurnKeepsOtherHalfAndSettles() throws Exception {
    Score s = fixture();
    ReaderActivity a = open(s);
    try {
      ScoreCanvas canvas = (ScoreCanvas) field(a, "canvas");
      PageTurnController turns = (PageTurnController) field(a, "turns");
      test.runOnMainSync(
          () -> {
            canvas.paper(PaperStyle.WHITE);
            canvas.animations(true);
            ((Bitmap) field(canvas, "bitmap")).eraseColor(Color.RED);
            turns.half(true);
            canvas.display(turns);
          });
      until(() -> !(boolean) field(canvas, "loading"));
      // Hold the animation clock until instrumentation can inspect it. Scheduling is not a
      // guarantee that a test callback arrives inside a real 170 ms animation window.
      android.view.ViewTreeObserver.OnDrawListener hold =
          () -> {
            if (field(canvas, "previousFrame") != null)
              set(canvas, "transitionStart", SystemClock.uptimeMillis());
          };
      test.runOnMainSync(
          () -> {
            canvas.getViewTreeObserver().addOnDrawListener(hold);
            turns.turn(PageTurnController.Command.NEXT);
            canvas.display(turns);
          });
      until(() -> !(boolean) field(canvas, "loading"));
      test.runOnMainSync(
          () -> {
            canvas.getViewTreeObserver().removeOnDrawListener(hold);
            assertNotNull(
                "Animation frame; enabled="
                    + android.animation.ValueAnimator.areAnimatorsEnabled()
                    + " editing="
                    + field(canvas, "structureEditing")
                    + " zoom="
                    + field(canvas, "zoom"),
                field(canvas, "previousFrame"));
            set(canvas, "transitionStart", SystemClock.uptimeMillis() - 18);
            ((Bitmap) field(canvas, "upperBitmap")).eraseColor(Color.BLUE);
            Bitmap image =
                Bitmap.createBitmap(canvas.getWidth(), canvas.getHeight(), Bitmap.Config.ARGB_8888);
            canvas.draw(new Canvas(image));
            RectF clip = (RectF) field(canvas, "transitionClip");
            assertTrue(clip.bottom < canvas.getHeight());
            RectF rect = (RectF) field(canvas, "pageRect");
            int y = (int) (rect.top + rect.height() * .25f), red = 0, blue = 0;
            for (int x = 0; x < image.getWidth(); x++) {
              int color = image.getPixel(x, y);
              if (color == Color.RED) red++;
              if (color == Color.BLUE) blue++;
            }
            assertTrue("Outgoing half must remain visible", red > 0);
            assertTrue("Incoming half slides in", blue > 0);
            assertEquals(
                Color.RED,
                image.getPixel((int) rect.centerX(), (int) (rect.top + rect.height() * .75f)));
            set(canvas, "transitionStart", SystemClock.uptimeMillis() - 300);
            canvas.draw(new Canvas(image));
            assertNull(field(canvas, "previousFrame"));
            assertEquals(1, (int) field(canvas, "upperPage"));
            assertEquals(0, canvas.visiblePage());
            image.recycle();
          });
    } finally {
      close(a);
      remove(s);
    }
  }
}
