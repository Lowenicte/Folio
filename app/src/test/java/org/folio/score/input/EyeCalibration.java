package org.folio.score.input;

import java.util.Arrays;

/** Session-local eye openness reference. Never stores landmarks or identifies the user. */
public final class EyeCalibration {
  private final float[] left = new float[48], right = new float[48];
  private int count;
  private long since = -1, lastValid = -1;
  private float baselineLeft, baselineRight;

  public void reset() {
    count = 0;
    since = lastValid = -1;
    baselineLeft = baselineRight = 0;
  }

  public boolean ready() {
    return baselineLeft > 0 && baselineRight > 0;
  }

  public float leftReference() {
    return baselineLeft;
  }

  public float rightReference() {
    return baselineRight;
  }

  public void update(float l, float r, float scoreL, float scoreR, boolean valid, long now) {
    if (!valid || !Float.isFinite(l) || !Float.isFinite(r) || l <= 0 || r <= 0) {
      if (lastValid >= 0 && now - lastValid > 1500) reset();
      return;
    }
    if (lastValid >= 0 && now - lastValid > 1500) reset();
    lastValid = now;
    if (ready()) return;
    // Ask for naturally open eyes. Reject clearly closed/squinting startup frames.
    if (scoreL > .45f || scoreR > .45f || l < .12f || r < .12f) return;
    if (since < 0) since = now;
    if (count < left.length) {
      left[count] = l;
      right[count] = r;
      count++;
    }
    if (count >= 8 && now - since >= 900) {
      float[] a = Arrays.copyOf(left, count), b = Arrays.copyOf(right, count);
      Arrays.sort(a);
      Arrays.sort(b);
      baselineLeft = a[(int) ((count - 1) * .8f)];
      baselineRight = b[(int) ((count - 1) * .8f)];
    }
  }

  public float leftClosure(float ear) {
    return closure(ear, baselineLeft);
  }

  public float rightClosure(float ear) {
    return closure(ear, baselineRight);
  }

  private static float closure(float ear, float baseline) {
    return baseline <= 0 ? 0 : Math.max(0, Math.min(1, 1 - ear / baseline));
  }
}
