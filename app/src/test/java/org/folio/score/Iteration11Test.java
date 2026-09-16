package org.folio.score;

import static org.junit.Assert.*;

import org.folio.score.audio.PracticeTimeline;
import org.folio.score.input.*;
import org.folio.score.online.RemoteHttp;
import org.junit.Test;

public class Iteration11Test {
  @Test
  public void twoPhaseCalibrationNormalizesSmallEyesAndBlendshapes() {
    var c = new PersonalizedEyes();
    for (long t = 0; t < 9000 && !c.ready() && !c.failed(); t += 80) {
      boolean closed = c.phase() == 1;
      c.update(
          closed ? .11f : .15f,
          closed ? .12f : .16f,
          closed ? .63f : .28f,
          closed ? .67f : .25f,
          true,
          t);
    }
    assertTrue(c.ready());
    assertEquals(1, c.closure(.11f, .63f, 0), .01);
    assertEquals(0, c.closure(.15f, .28f, 0), .01);
    var restored = new PersonalizedEyes();
    restored.restore(c.encode());
    assertTrue(restored.ready());
    assertEquals(1, restored.closure(.12f, .67f, 1), .01);
  }

  @Test
  public void indistinguishableEyesFailCalibration() {
    var c = new PersonalizedEyes();
    for (long t = 0; t < 10000 && !c.failed(); t += 80) c.update(.14f, .14f, .3f, .3f, true, t);
    assertTrue(c.failed());
    assertFalse(c.ready());
  }

  private EyeHold open() {
    var g = new EyeHold();
    for (long t = 0; t <= 240; t += 80) g.update(0, 0, true, t, 350, .65f, true);
    return g;
  }

  @Test
  public void deliberateHoldOnlyFiresOnReopeningOnce() {
    var g = open();
    for (long t = 320; t <= 800; t += 80) assertEquals(0, g.update(1, 1, true, t, 350, .65f, true));
    assertEquals("reopen_to_turn", g.reason());
    assertEquals(0, g.update(0, 0, true, 880, 350, .65f, true));
    assertEquals(1, g.update(0, 0, true, 960, 350, .65f, true));
    assertEquals(0, g.update(0, 0, true, 1040, 350, .65f, true));
  }

  @Test
  public void naturalBlinkAndFaceLossCannotCommit() {
    var g = open();
    g.update(1, 1, true, 320, 350, .65f, true);
    g.update(1, 1, true, 400, 350, .65f, true);
    for (long t = 480; t < 720; t += 80) assertEquals(0, g.update(0, 0, true, t, 350, .65f, true));
    for (long t = 800; t <= 1280; t += 80) g.update(1, 1, true, t, 350, .65f, true);
    g.update(0, 0, false, 1360, 350, .65f, true);
    assertEquals(0, g.update(0, 0, true, 1440, 350, .65f, true));
    assertEquals(0, g.update(0, 0, true, 1520, 350, .65f, true));
  }

  @Test
  public void twoFrameSwipeDoesNotRequirePalmAndDirectionsMatchPreview() {
    var g = new AirSwipe();
    assertEquals(0, g.update(.8f, .4f, .1f, "Left", true, 1000, .7f));
    assertEquals(1, g.update(.48f, .42f, .11f, "Left", true, 1100, .7f));
    assertEquals(0, g.update(.15f, .42f, .11f, "Left", true, 1180, .7f));
    g.reset();
    assertEquals(0, g.update(.2f, .4f, .1f, "Right", true, 2500, .7f));
    assertEquals(-1, g.update(.5f, .4f, .1f, "Right", true, 2600, .7f));
  }

  @Test
  public void swipeRejectsPianoRegionIdentityChangesAndLongGaps() {
    var g = new AirSwipe();
    assertEquals(0, g.update(.8f, .85f, .1f, "Left", true, 1000, .7f));
    assertEquals(0, g.update(.4f, .85f, .1f, "Left", true, 1100, .7f));
    g.update(.8f, .4f, .1f, "Left", true, 2000, .7f);
    assertEquals(0, g.update(.4f, .4f, .1f, "Right", true, 2100, .7f));
    g.update(.8f, .4f, .1f, "Left", true, 3000, .7f);
    assertEquals(0, g.update(.4f, .4f, .1f, "Left", true, 3400, .7f));
  }

  @Test
  public void ccEdgesReleaseExactAndDoubleArePerChannel() {
    var c = new MidiControl();
    assertTrue(c.accept(0xb0, 67, 127, 1000));
    assertFalse(c.accept(0xb0, 67, 90, 1200));
    assertFalse(c.accept(0xb0, 67, 0, 1400));
    c.mode = "release";
    c.reset();
    assertFalse(c.accept(0xb0, 67, 127, 1600));
    assertTrue(c.accept(0xb0, 67, 0, 1800));
    c.mode = "exact";
    c.threshold = 100;
    c.reset();
    assertFalse(c.accept(0xb0, 67, 127, 2000));
    assertTrue(c.accept(0xb0, 67, 100, 2200));
    assertFalse(c.accept(0xb0, 67, 100, 2400));
    c.threshold = 0;
    c.reset();
    assertTrue(c.accept(0xb0, 67, 0, 2500));
    assertFalse(c.accept(0xb0, 67, 0, 2700));
    c.mode = "press";
    c.threshold = 64;
    c.twice = true;
    c.reset();
    assertFalse(c.accept(0xb0, 67, 127, 3000));
    c.accept(0xb0, 67, 0, 3100);
    assertFalse(c.accept(0xb1, 67, 127, 3150));
    assertTrue(c.accept(0xb0, 67, 127, 3300));
  }

  @Test
  public void programChangeAndNoteZeroSemantics() {
    var c = new MidiControl();
    c.kind = "N";
    assertTrue(c.accept(0x90, 67, 80, 1000));
    assertFalse(c.accept(0x90, 67, 0, 1100));
    assertTrue(c.accept(0x90, 67, 90, 1200));
    c.kind = "P";
    c.reset();
    assertTrue(c.accept(0xc0, 67, 0, 1400));
    assertFalse(c.accept(0xc0, 68, 0, 1600));
  }

  @Test
  public void countInAndAbLoopHaveExactFrameBoundary() {
    var t = new PracticeTimeline(0, 480000, true, 48000, 96000, 96000);
    assertTrue(t.counting(95999));
    assertFalse(t.counting(96000));
    assertEquals(48000, t.source(96000));
    assertEquals(95999, t.source(143999));
    assertEquals(48000, t.source(144000));
    assertEquals(1, t.segment(95999, 480));
    assertEquals(1, t.segment(143999, 480));
  }

  @Test
  public void disablingLoopDoesNotTruncateAudioAtOldB() {
    var t = new PracticeTimeline(0, 480000, false, 48000, 96000, 0);
    assertEquals(480, t.segment(96000, 480));
    assertEquals(400000, t.source(400000));
    assertEquals(0, t.segment(480000, 480));
  }

  @Test
  public void networkUrlsRequireHttpsAndRejectEmbeddedCredentials() throws Exception {
    assertEquals("example.org", RemoteHttp.uri("https://example.org/s.pdf").getHost());
    for (String url :
        new String[] {
          "http://example.org/a",
          "file:///etc/a",
          "https://user:pass@example.org/a",
          "javascript:alert(1)"
        })
      try {
        RemoteHttp.uri(url);
        fail(url);
      } catch (java.io.IOException expected) {
      }
  }
}
