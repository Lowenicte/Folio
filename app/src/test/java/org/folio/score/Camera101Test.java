package org.folio.score;

import static org.junit.Assert.*;

import org.folio.score.input.*;
import org.junit.Test;

public class Camera101Test {
  private CameraGestures.Wink ready(boolean both) {
    var gate = new CameraGestures.Wink();
    for (int t = 0; t <= 250; t += 50) gate.update(.05f, .05f, true, t, 450, .35f, both);
    return gate;
  }

  @Test
  public void calibrationUsesSeparateNaturalOpenReferences() {
    var c = new EyeCalibration();
    for (int t = 0; t <= 1000; t += 100) c.update(.28f, .23f, .22f, .15f, true, t);
    assertTrue(c.ready());
    assertEquals(.28f, c.leftReference(), .001f);
    assertEquals(.23f, c.rightReference(), .001f);
    assertEquals(.5f, c.leftClosure(.14f), .001f);
    assertEquals(.5f, c.rightClosure(.115f), .001f);
  }

  @Test
  public void closedStartupCannotCalibrateAndLongAbsenceResets() {
    var c = new EyeCalibration();
    for (int t = 0; t < 2000; t += 100) c.update(.08f, .07f, .8f, .7f, true, t);
    assertFalse(c.ready());
    for (int t = 2000; t <= 3000; t += 100) c.update(.28f, .23f, .2f, .15f, true, t);
    assertTrue(c.ready());
    c.update(0, 0, 0, 0, false, 4600);
    assertFalse(c.ready());
  }

  @Test
  public void longBilateralCloseTurnsOnceAndNaturalBlinkDoesNot() {
    var g = ready(true);
    for (int t = 300; t <= 450; t += 50)
      assertEquals(0, g.update(.6f, .6f, true, t, 450, .35f, true));
    for (int t = 500; t <= 750; t += 50)
      assertEquals(0, g.update(.05f, .05f, true, t, 450, .35f, true));
    for (int t = 800; t < 1250; t += 50)
      assertEquals(0, g.update(.6f, .5f, true, t, 450, .35f, true));
    assertEquals(1, g.update(.6f, .5f, true, 1250, 450, .35f, true));
    for (int t = 1300; t <= 2500; t += 50)
      assertEquals(0, g.update(.6f, .5f, true, t, 450, .35f, true));
  }

  @Test
  public void directionalWinkAllowsOtherEyeToPartiallyClose() {
    var g = ready(false);
    for (int t = 300; t < 450; t += 50)
      assertEquals(0, g.update(.55f, .38f, true, t, 150, .35f, false));
    assertEquals(-1, g.update(.55f, .38f, true, 450, 150, .35f, false));
  }

  @Test
  public void fastPairNeedsTwoPalmsAndConsistentHand() {
    var w = new CameraGestures.Wave();
    assertFalse(w.update(.2f, .4f, true, true, 0, false));
    assertTrue(w.update(.55f, .43f, true, true, 90, true));
    assertFalse(w.update(.8f, .43f, true, true, 180, true));
    w.reset();
    w.update(.2f, .4f, true, true, 2000, false);
    assertFalse(w.update(.55f, .43f, true, true, 2090, false));
    w.reset();
    w.update(.2f, .4f, true, false, 4000, false);
    assertFalse(w.update(.55f, .43f, true, true, 4090, true));
  }

  @Test
  public void shorterThreePointWaveStillRejectsTinyMotionAndVerticalJump() {
    var w = new CameraGestures.Wave();
    w.update(.6f, .42f, true, true, 0);
    w.update(.50f, .35f, true, true, 110);
    assertTrue(w.update(.40f, .35f, true, true, 220));
    w.reset();
    w.update(.6f, .4f, true, true, 2000);
    w.update(.55f, .4f, true, true, 2110);
    assertFalse(w.update(.50f, .4f, true, true, 2220));
    assertFalse(w.update(.15f, .8f, true, true, 2300, true));
  }
}
