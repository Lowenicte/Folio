package org.folio.score.input;

import java.util.Arrays;

/** Calibrates lip opening / mouth width; no image storage and no generic mouth size assumption. */
public final class MouthCalibration {
  private final float[] samples = new float[100];
  private int phase, count;
  private float shut, open;
  private long since = -1, last = -1;
  private boolean ready, failed;

  public boolean ready() {
    return ready;
  }

  public boolean failed() {
    return failed;
  }

  public int phase() {
    return phase;
  }

  public void reset() {
    phase = count = 0;
    since = last = -1;
    ready = failed = false;
  }

  public String hint() {
    return ready
        ? "张嘴标定完成"
        : failed
            ? "开合差异不足，请重新标定"
            : phase == 0
                ? "1/3 自然闭嘴，保持约 2 秒"
                : phase == 1 ? "2/3 舒适地张嘴，保持约 3 秒" : "3/3 重新闭嘴，保持约 2 秒";
  }

  public float amplitude(float ratio) {
    return ready ? Math.max(0, Math.min(1, (ratio - shut) / (open - shut))) : 0;
  }

  public void update(float ratio, boolean valid, long now) {
    if (ready || failed) return;
    if (!valid || !Float.isFinite(ratio) || ratio < 0) {
      if (last >= 0 && now - last > 400) {
        since = -1;
        count = 0;
      }
      return;
    }
    if (last >= 0 && now - last > 400) {
      since = -1;
      count = 0;
    }
    last = now;
    if (since < 0) since = now;
    if (now - since > 800 && count < samples.length) samples[count++] = ratio;
    if (now - since < (phase == 1 ? 3000 : 2200) || count < 8) return;
    float[] copy = Arrays.copyOf(samples, count);
    Arrays.sort(copy);
    float value = copy[count / 2];
    if (phase == 0) shut = value;
    else if (phase == 1) open = value;
    else {
      ready = open - shut >= .10f && value < shut + (open - shut) * .4f;
      failed = !ready;
      return;
    }
    phase++;
    since = -1;
    count = 0;
  }

  public String encode() {
    return ready ? shut + "," + open : "";
  }

  public void restore(String text) {
    reset();
    try {
      String[] p = text.split(",");
      if (p.length != 2) return;
      shut = Float.parseFloat(p[0]);
      open = Float.parseFloat(p[1]);
      ready = Float.isFinite(shut + open) && shut >= 0 && open <= 3 && open - shut >= .10f;
    } catch (RuntimeException ignored) {
    }
  }
}
