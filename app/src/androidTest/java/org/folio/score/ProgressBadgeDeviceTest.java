package org.folio.score;

import static org.junit.Assert.*;

import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.folio.score.audio.PracticeTransport;
import org.folio.score.structure.ScoreStructure;
import org.folio.score.structure.StructureControls;
import org.junit.Test;

/** Real application screenshots for approval, plus progress docking regression. */
public class ProgressBadgeDeviceTest extends StructureDeviceTest {
  @Test
  public void midiAndCameraBadgeRemainsVisibleInBothModes() throws Exception {
    var score = fixture();
    var data = model();
    data.reviewed = true;
    Files.write(
        new File(app.store.directory(score.id), "structure.json").toPath(),
        data.json().getBytes(StandardCharsets.UTF_8));
    var a = open(score);
    var prefs = a.getSharedPreferences("reader-inputs", 0);
    boolean midi = prefs.getBoolean("midi", false), mouth = prefs.getBoolean("mouth", false);
    try {
      test.runOnMainSync(
          () -> {
            prefs.edit().putBoolean("midi", true).putBoolean("mouth", true).commit();
            call(field(a, "inputs"), "labels");
            if (!(boolean) field(a, "chrome")) a.center();
            ((android.os.Handler) field(a, "handler"))
                .removeCallbacks((Runnable) field(a, "autoHide"));
          });
      TextView badge = (TextView) field(a, "inputBadge");
      for (int i = 0; i < 2; i++) {
        SystemClock.sleep(350);
        test.runOnMainSync(
            () -> {
              assertEquals(View.VISIBLE, badge.getVisibility());
              assertTrue(badge.getText().toString().contains("MIDI"));
              assertTrue(badge.getText().toString().contains("相机翻页"));
              assertTrue(badge.isClickable());
              assertEquals(0f, badge.getTranslationY(), .01f);
              View progress = (View) field(field(a, "structure"), "badge");
              assertEquals(View.VISIBLE, progress.getVisibility());
              a.center();
            });
      }
    } finally {
      prefs.edit().putBoolean("midi", midi).putBoolean("mouth", mouth).commit();
      close(a);
      remove(score);
    }
  }

  @Test
  public void progressDocksAtTopAndRemainsCenteredInFocus() throws Exception {
    File pdf = new File(c.getExternalFilesDir(null), "railgun.pdf");
    File json = new File(c.getExternalFilesDir(null), "railgun-result.json");
    org.junit.Assume.assumeTrue(pdf.exists() && json.exists());
    var score =
        new org.folio.score.data.Score(java.util.UUID.randomUUID().toString(), "Only my railgun");
    score.pages = 7;
    score.bpm = 143;
    app.store.directory(score.id).mkdirs();
    Files.copy(pdf.toPath(), new File(app.store.directory(score.id), "source.pdf").toPath());
    var data =
        ScoreStructure.parse(
            new String(Files.readAllBytes(json.toPath()), StandardCharsets.UTF_8), 7);
    data.reviewed = true;
    data.enabled = true;
    data.autoTurn = true;
    Files.write(
        new File(app.store.directory(score.id), "structure.json").toPath(),
        data.json().getBytes(StandardCharsets.UTF_8));
    app.store.save(score);
    var a = open(score);
    try {
      var controls = (StructureControls) field(a, "structure");
      var badge = (TextView) field(controls, "badge");
      test.runOnMainSync(
          () -> {
            if (!(boolean) field(a, "chrome")) a.center();
            ((android.os.Handler) field(a, "handler"))
                .removeCallbacks((Runnable) field(a, "autoHide"));
            ((PracticeTransport) field(a, "transport")).seek(900);
            controls.tick();
          });
      SystemClock.sleep(650);
      checkBadge(a, badge, false);
      String orientation =
          a.getResources().getConfiguration().orientation == 2 ? "landscape" : "portrait";
      shot("release15-final-normal-" + orientation + ".png");
      test.runOnMainSync(a::center);
      SystemClock.sleep(650);
      checkBadge(a, badge, true);
      shot("release15-final-focus-" + orientation + ".png");
      test.runOnMainSync(a::center);
      SystemClock.sleep(400);
      checkBadge(a, badge, false);
    } finally {
      close(a);
      remove(score);
    }
  }

  private void checkBadge(org.folio.score.ui.ReaderActivity a, TextView badge, boolean focus) {
    test.runOnMainSync(
        () -> {
          assertEquals(View.VISIBLE, badge.getVisibility());
          assertEquals(1f, badge.getAlpha(), .001f);
          assertTrue(badge.getText().toString().contains("播放进度"));
          View root = (View) field(a, "root"), top = (View) field(a, "top");
          assertEquals(root.getWidth() / 2f, badge.getX() + badge.getWidth() / 2f, 1f);
          float dp = a.getResources().getDisplayMetrics().density;
          assertEquals((focus ? 0 : top.getHeight()) + 4 * dp, badge.getY(), 2f);
          assertTrue(badge.getHeight() < 30 * dp);
          assertFalse(badge.isClickable());
        });
  }
}
