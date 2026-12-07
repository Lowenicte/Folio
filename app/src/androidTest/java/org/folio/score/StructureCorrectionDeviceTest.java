package org.folio.score;

import static org.junit.Assert.*;

import android.app.AlertDialog;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;
import org.folio.score.reader.ScoreCanvas;
import org.folio.score.structure.*;
import org.json.*;
import org.junit.Test;

/** Uses synthetic score pages; no user files or copyrighted fixtures. */
public class StructureCorrectionDeviceTest extends StructureDeviceTest {
  private EditText input(View v) {
    if (v instanceof EditText) return (EditText) v;
    if (v instanceof ViewGroup g)
      for (int i = 0; i < g.getChildCount(); i++) {
        EditText result = input(g.getChildAt(i));
        if (result != null) return result;
      }
    return null;
  }

  private void choose(StructureControls controls, int position) {
    var dialog = (AlertDialog) field(controls, "measurePanel");
    ListView list = dialog.getListView();
    list.performItemClick(
        list.getChildAt(position), position, list.getAdapter().getItemId(position));
  }

  private void enter(StructureControls controls, String text) {
    var dialog = (AlertDialog) field(controls, "measurePanel");
    input(dialog.getWindow().getDecorView()).setText(text);
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
  }

  private void tap(ScoreCanvas canvas, float x, float y) {
    RectF r = (RectF) field(canvas, "pageRect");
    long now = SystemClock.uptimeMillis();
    MotionEvent down =
        MotionEvent.obtain(
            now, now, MotionEvent.ACTION_DOWN, r.left + r.width() * x, r.top + r.height() * y, 0);
    MotionEvent up =
        MotionEvent.obtain(
            now,
            now + 40,
            MotionEvent.ACTION_UP,
            r.left + r.width() * x,
            r.top + r.height() * y,
            0);
    canvas.onTouchEvent(down);
    canvas.onTouchEvent(up);
    down.recycle();
    up.recycle();
  }

  @Test
  public void restCountRoundTripAndLegacyMigrationRejectMalformedCounts() throws Exception {
    var s = model();
    s.measures.get(0).restMeasures = 999;
    s.measures.get(0).quarters = 3;
    var copy = ScoreStructure.parse(s.json(), 3);
    assertEquals(999, copy.measures.get(0).restMeasures);
    assertEquals(2997, copy.duration(copy.measures.get(0)), 0);
    for (int schema : new int[] {1, 2}) {
      String legacy =
          "{\"schema\":" + schema + ",\"measures\":[[0,0,0.1,0.2,0.9,0.4,4]],\"reviewed\":true}";
      assertEquals(1, ScoreStructure.parse(legacy, 1).measures.get(0).restMeasures);
    }
    for (Object bad : new Object[] {0, -1, 1000, 2.5, "bad", JSONObject.NULL}) {
      JSONObject json = new JSONObject(s.json());
      json.getJSONArray("measures").getJSONArray(0).put(9, bad);
      assertThrows(JSONException.class, () -> ScoreStructure.parse(json.toString(), 3));
    }
  }

  @Test
  public void touchOutsideRecognizedRowCanInsertAndUndoAndCancel() throws Exception {
    var score = fixture();
    var original = new ScoreStructure();
    original.measures.add(new ScoreStructure.Measure(0, 2, .3f, .18f, .55f, .35f));
    original.measures.add(new ScoreStructure.Measure(0, 2, .55f, .18f, .75f, .35f));
    original.measures.get(0).bpm = 96;
    original.reviewed = true;
    File file = new File(app.store.directory(score.id), "structure.json");
    Files.write(file.toPath(), original.json().getBytes(StandardCharsets.UTF_8));
    var a = open(score);
    try {
      var controls = (StructureControls) field(a, "structure");
      var canvas = (ScoreCanvas) field(a, "canvas");
      test.runOnMainSync(
          () -> {
            set(canvas, "measureHeld", true); // Previous reading-mode long press.
            call(controls, "beginEditing");
          });
      test.waitForIdleSync();
      test.runOnMainSync(() -> tap(canvas, .08f, .25f));
      test.runOnMainSync(() -> choose(controls, 0));
      var data = (ScoreStructure) field(controls, "data");
      assertEquals(3, data.measures.size());
      assertEquals(.08, data.measures.get(0).left, .0001);
      assertEquals(96, data.measures.get(1).bpm);
      test.runOnMainSync(() -> tap(canvas, .92f, .25f));
      test.runOnMainSync(() -> choose(controls, 1));
      test.runOnMainSync(() -> enter(controls, "2"));
      assertEquals(5, data.measures.size());
      assertEquals(.92, data.measures.get(4).right, .0001);
      test.waitForIdleSync();
      SystemClock.sleep(300); // Let the dialog exit animation finish before visual capture.
      shot("correction-edges.png");
      test.runOnMainSync(() -> call(controls, "undo"));
      assertEquals(3, ((ScoreStructure) field(controls, "data")).measures.size());
      test.runOnMainSync(controls::cancelEditing);
      assertEquals(original.json(), ((ScoreStructure) field(controls, "data")).json());
      app.io.submit(() -> {}).get(5, TimeUnit.SECONDS);
      assertEquals(
          original.json(), new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
    } finally {
      close(a);
      remove(score);
    }
  }

  @Test
  public void largeRestCanBeSetFromReadingAndPersistsWithoutSplitting() throws Exception {
    var score = fixture();
    var original = model();
    original.reviewed = true;
    File file = new File(app.store.directory(score.id), "structure.json");
    Files.write(file.toPath(), original.json().getBytes(StandardCharsets.UTF_8));
    var a = open(score);
    try {
      var controls = (StructureControls) field(a, "structure");
      test.runOnMainSync(() -> controls.selected(0, 0, .3f));
      test.runOnMainSync(() -> choose(controls, 3));
      test.runOnMainSync(() -> enter(controls, "64"));
      var data = (ScoreStructure) field(controls, "data");
      assertEquals(2, data.measures.size());
      assertEquals(64, data.measures.get(0).restMeasures);
      assertTrue(data.reviewed);
      var transport = (org.folio.score.audio.PracticeTransport) field(a, "transport");
      test.runOnMainSync(
          () -> {
            transport.seek(4000);
            controls.tick();
          });
      TextView badge = (TextView) field(controls, "badge");
      assertEquals("小节 3 · 休止 3/64", badge.getText().toString());
      test.runOnMainSync(
          () -> {
            transport.seek(128000);
            controls.tick();
          });
      assertEquals("小节 65 · 播放进度", badge.getText().toString());
      test.runOnMainSync(() -> controls.selected(1, 0, .3f));
      var dialog = (AlertDialog) field(controls, "measurePanel");
      int titleId = a.getResources().getIdentifier("alertTitle", "id", "android");
      assertEquals("小节 65", ((TextView) dialog.findViewById(titleId)).getText().toString());
      test.runOnMainSync(dialog::dismiss);
      test.runOnMainSync(() -> call(controls, "beginEditing"));
      test.waitForIdleSync();
      shot("correction-rest.png");
      test.runOnMainSync(controls::cancelEditing);
      app.io.submit(() -> {}).get(5, TimeUnit.SECONDS);
      assertEquals(
          64,
          ScoreStructure.parse(
                  new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8), 3)
              .measures
              .get(0)
              .restMeasures);
    } finally {
      close(a);
      remove(score);
    }
  }
}
