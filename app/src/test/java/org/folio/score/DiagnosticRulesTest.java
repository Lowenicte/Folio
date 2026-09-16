package org.folio.score;

import static org.junit.Assert.*;

import java.io.*;
import java.nio.file.*;
import org.folio.score.diagnostics.RotatingJournal;
import org.folio.score.input.CameraGestures;
import org.junit.Test;

public class DiagnosticRulesTest {
  private CameraGestures.Wink ready() {
    var g = new CameraGestures.Wink();
    for (int t = 0; t <= 250; t += 50) assertEquals(0, g.update(.1f, .1f, true, t, 250, .35f));
    assertEquals("ready", g.reason());
    return g;
  }

  @Test
  public void lowScoringDeliberateWinkCanTriggerButNotRepeat() {
    var g = ready();
    for (int t = 300; t < 550; t += 50) assertEquals(0, g.update(.38f, .10f, true, t, 250, .35f));
    assertEquals(-1, g.update(.38f, .10f, true, 550, 250, .35f));
    assertEquals("trigger", g.reason());
    for (int t = 600; t < 2000; t += 50) assertEquals(0, g.update(.38f, .10f, true, t, 250, .35f));
  }

  @Test
  public void bilateralLowScoreBlinkAndInsufficientContrastNeverTrigger() {
    var g = ready();
    for (int t = 300; t < 1000; t += 50) assertEquals(0, g.update(.38f, .37f, true, t, 250, .35f));
    assertEquals("both_eyes_closed", g.reason());
    g = ready();
    for (int t = 300; t < 1000; t += 50) assertEquals(0, g.update(.38f, .27f, true, t, 250, .35f));
    assertEquals("score_or_contrast_low", g.reason());
  }

  @Test
  public void lostFaceAndSlowFramesCancelCandidate() {
    var g = ready();
    g.update(.38f, .1f, true, 300, 250, .35f);
    assertEquals(0, g.update(.38f, .1f, true, 600, 250, .35f));
    assertEquals("frame_gap", g.reason());
    assertEquals(0, g.update(.38f, .1f, false, 650, 250, .35f));
    assertEquals("invalid_face", g.reason());
  }

  @Test
  public void directFastWaveUsesThreeMotionSamplesAndLatePalmConfirmation() {
    var w = new CameraGestures.Wave();
    assertFalse(w.update(.15f, .4f, true, false, 0));
    assertFalse(w.update(.37f, .4f, true, true, 50));
    assertTrue(w.update(.64f, .4f, true, false, 100));
    assertEquals("trigger", w.reason());
    assertFalse(w.update(.9f, .4f, true, true, 150));
    assertEquals("withdraw_hand", w.reason());
  }

  @Test
  public void unknownGestureAndSingleJumpAreRejected() {
    var w = new CameraGestures.Wave();
    assertFalse(w.update(.15f, .4f, true, false, 0));
    assertFalse(w.update(.37f, .4f, true, false, 50));
    assertFalse(w.update(.64f, .4f, true, false, 100));
    assertEquals("need_palm", w.reason());
    w.reset();
    assertFalse(w.update(.1f, .4f, true, true, 200));
    assertFalse(w.update(.6f, .4f, true, true, 300));
    assertEquals("track_reset", w.reason());
  }

  @Test
  public void trackingLossCannotBridgeTwoDifferentHands() {
    var w = new CameraGestures.Wave();
    w.update(.1f, .4f, true, true, 0);
    w.update(.3f, .4f, true, true, 50);
    w.update(0, 0, false, false, 100);
    assertFalse(w.update(.7f, .4f, true, false, 150));
    assertFalse(w.update(.9f, .4f, true, false, 200));
  }

  @Test
  public void journalRotatesAndRetainsNewestWithoutPartialLines() throws Exception {
    Path dir = Files.createTempDirectory("folio-journal-test");
    try {
      var j = new RotatingJournal(dir.toFile(), 4, 100);
      for (int i = 0; i < 100; i++) j.append("{\"number\":" + i + "}");
      assertTrue(
          new String(
                  Files.readAllBytes(j.file(0).toPath()), java.nio.charset.StandardCharsets.UTF_8)
              .contains("99"));
      assertFalse(
          new String(
                  Files.readAllBytes(j.file(3).toPath()), java.nio.charset.StandardCharsets.UTF_8)
              .contains("\"number\":0}"));
      long size = 0;
      for (int i = 0; i < 4; i++) {
        size += j.file(i).length();
        for (String line : Files.readAllLines(j.file(i).toPath()))
          assertTrue(line.startsWith("{") && line.endsWith("}"));
      }
      assertTrue(size <= 400);
      j.clear();
      assertEquals(0, dir.toFile().list().length);
    } finally {
      for (File f : dir.toFile().listFiles()) Files.delete(f.toPath());
      Files.delete(dir);
    }
  }
}
