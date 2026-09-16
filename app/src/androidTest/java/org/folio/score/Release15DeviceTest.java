package org.folio.score;

import static org.junit.Assert.*;

import android.app.AlertDialog;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;
import org.folio.score.audio.PracticeTransport;
import org.folio.score.reader.ScoreCanvas;
import org.folio.score.structure.*;
import org.junit.Test;

/**
 * Selection uses real canvas touch events; review checks persisted state across activity reopen.
 */
public class Release15DeviceTest extends StructureDeviceTest {
  private Spinner outputSpinner(View root) {
    if (root instanceof Spinner s && s.getCount() == 4 && "关闭".equals(s.getItemAtPosition(3)))
      return s;
    if (root instanceof ViewGroup group)
      for (int i = 0; i < group.getChildCount(); i++) {
        Spinner result = outputSpinner(group.getChildAt(i));
        if (result != null) return result;
      }
    return null;
  }

  private boolean scrollAccessibility(android.view.accessibility.AccessibilityNodeInfo node) {
    if (node == null) return false;
    if (node.isScrollable()
        && node.performAction(
            android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) return true;
    for (int i = 0; i < node.getChildCount(); i++)
      if (scrollAccessibility(node.getChild(i))) return true;
    return false;
  }

  @Test
  public void outputOffPersistsAndPaperMenuIsScrollable() throws Exception {
    var s = fixture();
    var a = open(s);
    try {
      var controls = (StructureControls) field(a, "structure");
      var transport = (PracticeTransport) field(a, "transport");
      test.runOnMainSync(() -> call(a, "tempoDialog"));
      AlertDialog tempo = (AlertDialog) field(a, "tempoPanel");
      Spinner output = outputSpinner(tempo.getWindow().getDecorView());
      assertNotNull(output);
      test.runOnMainSync(() -> output.setSelection(3));
      until(() -> !transport.clicks());
      test.runOnMainSync(
          () -> {
            tempo.dismiss();
            controls.togglePlayback();
          });
      assertFalse(transport.playing());
      assertFalse(transport.clicks());
      test.runOnMainSync(() -> call(a, "tempoDialog"));
      AlertDialog reopened = (AlertDialog) field(a, "tempoPanel");
      assertEquals(3, outputSpinner(reopened.getWindow().getDecorView()).getSelectedItemPosition());
      test.runOnMainSync(
          () -> {
            outputSpinner(reopened.getWindow().getDecorView()).setSelection(0);
            reopened.dismiss();
            call(a, "paperMenu");
          });
      until(
          () -> {
            var root = test.getUiAutomation().getRootInActiveWindow();
            return root != null && !root.findAccessibilityNodeInfosByText("纸面显示设置").isEmpty();
          });
      SystemClock.sleep(1200);
      String orientation =
          a.getResources().getConfiguration().orientation == 2 ? "landscape" : "portrait";
      shot("release15-paper-top-" + orientation + ".png");
      boolean scrolled = scrollAccessibility(test.getUiAutomation().getRootInActiveWindow());
      if (orientation.equals("landscape")) assertTrue(scrolled);
      SystemClock.sleep(350);
      shot("release15-paper-bottom-" + orientation + ".png");
      var root = test.getUiAutomation().getRootInActiveWindow();
      assertFalse(root.findAccessibilityNodeInfosByText("半页分界").isEmpty());
      test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
    } finally {
      close(a);
      remove(s);
    }
  }

  private TextView text(View root, String label) {
    if (root instanceof TextView t && t.getText().toString().equals(label)) return t;
    if (root instanceof ViewGroup group)
      for (int i = 0; i < group.getChildCount(); i++) {
        TextView result = text(group.getChildAt(i), label);
        if (result != null) return result;
      }
    return null;
  }

  private void click(View root, String label) {
    TextView view = text(root, label);
    assertNotNull("Missing action: " + label, view);
    assertTrue(view.isEnabled());
    view.performClick();
  }

  @Test
  public void reviewIsTransactionalAndSharedPlaybackPreferencesPersist() throws Exception {
    var s = fixture();
    var original = model();
    original.reviewed = true;
    File file = new File(app.store.directory(s.id), "structure.json");
    Files.write(file.toPath(), original.json().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    var a = open(s);
    try {
      var controls = (StructureControls) field(a, "structure");
      test.runOnMainSync(controls::show);
      AlertDialog panel = (AlertDialog) field(controls, "panel");
      View decor = panel.getWindow().getDecorView();
      assertNull(text(decor, "确认布局与播放顺序"));
      assertNull(text(decor, "撤销上一次小节修改 / 导入"));
      test.runOnMainSync(() -> click(decor, "校对谱面"));
      assertTrue(controls.editing());
      assertTrue(controls.blocksCamera());
      var draft = (ScoreStructure) field(controls, "data");
      test.runOnMainSync(
          () -> {
            draft.measures.get(0).bpm = 72;
            call(controls, "save");
          });
      app.io.submit(() -> {}).get(5, TimeUnit.SECONDS);
      assertEquals(
          0,
          ScoreStructure.parse(
                  new String(
                      Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8),
                  3)
              .measures
              .get(0)
              .bpm);
      test.runOnMainSync(() -> click((View) field(controls, "reviewActions"), "取消"));
      assertFalse(controls.editing());
      assertFalse(controls.blocksCamera());
      assertEquals(0, ((ScoreStructure) field(controls, "data")).measures.get(0).bpm);
      test.runOnMainSync(() -> call(controls, "beginEditing"));
      test.runOnMainSync(
          () -> {
            ((ScoreStructure) field(controls, "data")).measures.get(0).bpm = 90;
            call(controls, "save");
            click((View) field(controls, "reviewActions"), "确认");
          });
      assertFalse(controls.editing());
      panel = (AlertDialog) field(controls, "panel");
      assertTrue(panel.isShowing());
      assertTrue(((ScoreStructure) field(controls, "data")).reviewed);
      View settings = panel.getWindow().getDecorView();
      test.runOnMainSync(
          () -> {
            click(settings, "显示播放光标");
            click(settings, "播放时自动翻页");
          });
      assertFalse(controls.following());
      app.io.submit(() -> {}).get(5, TimeUnit.SECONDS);
      var saved =
          ScoreStructure.parse(
              new String(
                  Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8),
              3);
      assertFalse(saved.enabled);
      assertFalse(saved.autoTurn);
      assertEquals(90, saved.measures.get(0).bpm);
      test.runOnMainSync(panel::dismiss);
      test.runOnMainSync(() -> call(a, "tempoDialog"));
      AlertDialog tempo = (AlertDialog) field(a, "tempoPanel");
      assertFalse(((CheckBox) text(tempo.getWindow().getDecorView(), "显示播放光标")).isChecked());
      assertFalse(((CheckBox) text(tempo.getWindow().getDecorView(), "播放时自动翻页")).isChecked());
    } finally {
      close(a);
      remove(s);
    }
  }

  @Test
  public void longPressAndFocusChromeDoNotTurnPagesOrOpenOnDrag() throws Exception {
    var s = fixture();
    var data = model();
    data.reviewed = true;
    Files.write(
        new File(app.store.directory(s.id), "structure.json").toPath(),
        data.json().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    var a = open(s);
    try {
      var controls = (StructureControls) field(a, "structure");
      var canvas = (ScoreCanvas) field(a, "canvas");
      SystemClock.sleep(200);
      RectF r = new RectF((RectF) field(canvas, "pageRect"));
      float x = r.left + r.width() * .3f, y = r.top + r.height() * .3f;
      touch(canvas, MotionEvent.ACTION_DOWN, x, y);
      SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 120);
      touch(canvas, MotionEvent.ACTION_UP, x, y);
      AlertDialog measure = (AlertDialog) field(controls, "measurePanel");
      assertTrue(measure.isShowing());
      assertEquals(3, measure.getListView().getAdapter().getCount());
      assertEquals("从这里播放", measure.getListView().getAdapter().getItem(0));
      AlertDialog opened = measure;
      test.runOnMainSync(
          () -> {
            opened.dismiss();
            set(controls, "measurePanel", null);
          });
      touch(canvas, MotionEvent.ACTION_DOWN, x, y);
      touch(canvas, MotionEvent.ACTION_MOVE, x + 100, y);
      SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 120);
      touch(canvas, MotionEvent.ACTION_UP, x + 100, y);
      assertNull(field(controls, "measurePanel"));
      test.runOnMainSync(
          () -> {
            controls.chrome(false, 80);
          });
      SystemClock.sleep(300);
      assertEquals(View.VISIBLE, ((View) field(controls, "badge")).getVisibility());
      test.runOnMainSync(
          () -> {
            call(controls, "beginEditing");
            controls.selected(0, 0, .3f);
          });
      measure = (AlertDialog) field(controls, "measurePanel");
      for (int i = 0; i < measure.getListView().getCount(); i++)
        assertNotEquals("从这里播放", measure.getListView().getAdapter().getItem(i));
    } finally {
      close(a);
      remove(s);
    }
  }

  private void touch(ScoreCanvas canvas, int action, float x, float y) {
    test.runOnMainSync(
        () -> {
          long now = SystemClock.uptimeMillis();
          MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
          canvas.onTouchEvent(event);
          event.recycle();
        });
  }

  @Test
  public void unifiedPlaybackCanRunOnlyClicksAndSuspendsCameraOnlyWhenNeeded() throws Exception {
    var s = fixture();
    var data = model();
    data.reviewed = true;
    data.enabled = false;
    data.autoTurn = false;
    Files.write(
        new File(app.store.directory(s.id), "structure.json").toPath(),
        data.json().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    var a = open(s);
    try {
      var controls = (StructureControls) field(a, "structure");
      var transport = (PracticeTransport) field(a, "transport");
      test.runOnMainSync(
          () -> {
            transport.clicks(true);
            controls.togglePlayback();
          });
      assertTrue(transport.playing());
      assertTrue(transport.metronome.running());
      assertFalse(controls.following());
      assertFalse(controls.blocksCamera());
      test.runOnMainSync(
          () -> {
            var current = (ScoreStructure) field(controls, "data");
            current.autoTurn = true;
            call(controls, "save");
          });
      assertTrue(controls.following());
      assertTrue(controls.blocksCamera());
      until(() -> (boolean) field(field(a, "inputs"), "cameraSuspended"));
      test.runOnMainSync(controls::togglePlayback);
      until(() -> !(boolean) field(field(a, "inputs"), "cameraSuspended"));
      assertFalse(transport.playing());
      test.runOnMainSync(() -> call(controls, "beginEditing"));
      until(() -> (boolean) field(field(a, "inputs"), "cameraSuspended"));
      test.runOnMainSync(controls::cancelEditing);
      until(() -> !(boolean) field(field(a, "inputs"), "cameraSuspended"));
    } finally {
      close(a);
      remove(s);
    }
  }

  @Test
  public void settingsAndReviewVisuals() throws Exception {
    var s = fixture();
    var data = model();
    data.reviewed = true;
    Files.write(
        new File(app.store.directory(s.id), "structure.json").toPath(),
        data.json().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    var a = open(s);
    try {
      var controls = (StructureControls) field(a, "structure");
      String orientation =
          a.getResources().getConfiguration().orientation == 2 ? "landscape" : "portrait";
      test.runOnMainSync(controls::show);
      SystemClock.sleep(300);
      shot("release15-analysis-" + orientation + ".png");
      test.runOnMainSync(
          () -> {
            ((AlertDialog) field(controls, "panel")).dismiss();
            call(controls, "beginEditing");
          });
      SystemClock.sleep(300);
      shot("release15-review-" + orientation + ".png");
      test.runOnMainSync(
          () -> {
            controls.cancelEditing();
            call(a, "tempoDialog");
          });
      SystemClock.sleep(300);
      shot("release15-tempo-" + orientation + ".png");
      test.runOnMainSync(
          () -> {
            ((AlertDialog) field(a, "tempoPanel")).dismiss();
            call(a, "readerMenu");
          });
      SystemClock.sleep(300);
      shot("release15-menu-" + orientation + ".png");
    } finally {
      close(a);
      remove(s);
    }
  }

  @Test
  public void realScoreReviewAndCursorVisuals() throws Exception {
    File pdf = new File(c.getExternalFilesDir(null), "railgun.pdf"),
        json = new File(c.getExternalFilesDir(null), "railgun-result.json");
    org.junit.Assume.assumeTrue(pdf.exists() && json.exists());
    var s =
        new org.folio.score.data.Score(java.util.UUID.randomUUID().toString(), "Only my railgun");
    s.pages = 7;
    app.store.directory(s.id).mkdirs();
    Files.copy(pdf.toPath(), new File(app.store.directory(s.id), "source.pdf").toPath());
    var data =
        ScoreStructure.parse(
            new String(Files.readAllBytes(json.toPath()), java.nio.charset.StandardCharsets.UTF_8),
            7);
    data.reviewed = true;
    data.enabled = true;
    data.autoTurn = true;
    Files.write(
        new File(app.store.directory(s.id), "structure.json").toPath(),
        data.json().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    app.store.save(s);
    var a = open(s);
    try {
      var controls = (StructureControls) field(a, "structure");
      String orientation =
          a.getResources().getConfiguration().orientation == 2 ? "landscape" : "portrait";
      test.runOnMainSync(() -> call(controls, "beginEditing"));
      SystemClock.sleep(350);
      shot("release15-real-review-" + orientation + ".png");
      test.runOnMainSync(
          () -> {
            controls.cancelEditing();
            ((PracticeTransport) field(a, "transport")).seek(900);
            controls.tick();
            a.center();
          });
      SystemClock.sleep(350);
      shot("release15-real-focus-" + orientation + ".png");
      assertEquals(View.VISIBLE, ((View) field(controls, "badge")).getVisibility());
    } finally {
      close(a);
      remove(s);
    }
  }
}
