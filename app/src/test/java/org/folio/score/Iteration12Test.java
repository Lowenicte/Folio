package org.folio.score;

import static org.junit.Assert.*;

import org.folio.score.input.*;
import org.junit.Test;

public final class Iteration12Test {
  @Test
  public void thresholdCrossingDoesNotRequireLargeInterEyeGap() {
    EyeHold g = new EyeHold();
    for (long t = 0; t <= 240; t += 60) g.update(.70f, .78f, true, t, 150, .85f, false);
    for (long t = 300; t <= 480; t += 60)
      assertEquals(0, g.update(.90f, .82f, true, t, 150, .85f, false));
    assertEquals("reopen_to_turn", g.reason());
    assertEquals(0, g.update(.72f, .80f, true, 540, 150, .85f, false));
    assertEquals(-1, g.update(.72f, .80f, true, 630, 150, .85f, false));
  }

  @Test
  public void bothAboveThresholdNeverPickSingleEyeDirection() {
    EyeHold g = new EyeHold();
    for (long t = 0; t <= 240; t += 60) g.update(.3f, .3f, true, t, 150, .85f, false);
    for (long t = 300; t <= 1000; t += 60)
      assertEquals(0, g.update(1, .86f, true, t, 150, .85f, false));
    assertEquals("both_eyes_closed", g.reason());
    assertEquals(0, g.update(.2f, .2f, true, 1060, 150, .85f, false));
    assertEquals(0, g.update(.2f, .2f, true, 1200, 150, .85f, false));
  }

  @Test
  public void optionalExtraContrastCanStillBlockAmbiguousEyes() {
    EyeHold g = new EyeHold();
    for (long t = 0; t <= 240; t += 60) g.update(.3f, .3f, true, t, 150, .85f, false, .15f);
    for (long t = 300; t <= 700; t += 60)
      assertEquals(0, g.update(.9f, .82f, true, t, 150, .85f, false, .15f));
    assertNotEquals("reopen_to_turn", g.reason());
  }

  @Test
  public void mouthRequiresCalibrationHoldAndReleaseNotContinuousTurns() {
    MouthCalibration c = new MouthCalibration();
    for (long t = 0; t < 10000 && !c.ready() && !c.failed(); t += 70)
      c.update(c.phase() == 1 ? .55f : .04f, true, t);
    assertTrue(c.ready());
    assertEquals(1, c.amplitude(.55f), .001);
    assertEquals(0, c.amplitude(.04f), .001);
    MouthCalibration saved = new MouthCalibration();
    saved.restore(c.encode());
    assertTrue(saved.ready());
    EyeHold gate = new EyeHold();
    for (long t = 0; t <= 240; t += 80) gate.update(0, 0, true, t, 350, .75f, true);
    for (long t = 320; t <= 960; t += 80)
      assertEquals(0, gate.update(1, 1, true, t, 350, .75f, true));
    assertEquals(0, gate.update(0, 0, true, 1040, 350, .75f, true));
    assertEquals(1, gate.update(0, 0, true, 1120, 350, .75f, true));
    assertEquals(0, gate.update(0, 0, true, 1200, 350, .75f, true));
  }

  @Test
  public void mouthWeakCalibrationFailsAndInvalidProfileCannotArm() {
    MouthCalibration c = new MouthCalibration();
    for (long t = 0; t < 10000 && !c.failed(); t += 80) c.update(.05f, true, t);
    assertTrue(c.failed());
    c.restore("0.1,0.11");
    assertFalse(c.ready());
    c.restore("NaN,1");
    assertFalse(c.ready());
  }

  @Test
  public void thirdSecondSwipeCanStartAfterHandEntersView() {
    AirSwipe g = new AirSwipe();
    assertEquals(0, g.update(.64f, .4f, .10f, "Left", true, 1000, .7f));
    assertEquals(1, g.update(.40f, .41f, .11f, "Left", true, 1230, .7f));
    assertEquals(0, g.update(.14f, .41f, .11f, "Left", true, 1330, .7f));
    g.reset();
    assertEquals(0, g.update(.36f, .4f, .1f, "Right", true, 2500, .7f));
    assertEquals(-1, g.update(.60f, .41f, .1f, "Right", true, 2700, .7f));
  }
}
