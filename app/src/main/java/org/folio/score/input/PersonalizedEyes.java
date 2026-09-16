package org.folio.score.input;

import java.util.Arrays;

/** Guided open/closed calibration; unreliable channels are excluded rather than amplified. */
public final class PersonalizedEyes {
  private final float[][] samples = new float[4][90];
  private final float[] open = new float[4], shut = new float[4];
  private int phase, count;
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

  public float openReference(int channel) {
    return ready ? open[channel] : 0;
  }

  public float closedReference(int channel) {
    return ready ? shut[channel] : 0;
  }

  public void reset() {
    phase = count = 0;
    since = last = -1;
    ready = failed = false;
  }

  public String hint() {
    if (ready) return "标定完成";
    if (failed) return "睁闭眼差异不足 · 请靠近、补光后重新标定";
    return switch (phase) {
      case 0 -> "1/3 请自然睁眼看镜头，保持约 2 秒";
      case 1 -> "2/3 请闭上双眼，默数 3 秒再睁开";
      default -> "3/3 请重新睁眼，保持约 1 秒";
    };
  }

  public void update(float l, float r, float bl, float br, boolean valid, long now) {
    if (ready || failed) return;
    if (!valid || !Float.isFinite(l + r + bl + br) || l <= 0 || r <= 0 || bl < 0 || br < 0) {
      if (last >= 0 && now - last > 500) {
        since = -1;
        count = 0;
      }
      return;
    }
    if (last >= 0 && now - last > 500) {
      since = -1;
      count = 0;
    }
    last = now;
    if (since < 0) since = now;
    long elapsed = now - since;
    // Allow time to read each instruction and change the eye state.
    if (elapsed > 800 && count < 90) {
      samples[0][count] = l;
      samples[1][count] = r;
      samples[2][count] = bl;
      samples[3][count] = br;
      count++;
    }
    if (elapsed < (phase == 1 ? 3000 : 2200) || count < 8) return;
    float[] target = phase == 1 ? shut : open;
    if (phase < 2)
      for (int i = 0; i < 4; i++) {
        float[] copy = Arrays.copyOf(samples[i], count);
        Arrays.sort(copy);
        target[i] = copy[count / 2];
      }
    if (phase == 2) {
      ready = usable(0) || usable(2);
      ready &= usable(1) || usable(3);
      if (ready) {
        int reopened = 0;
        for (int i = 0; i < count; i++)
          if (closure(samples[0][i], samples[2][i], 0) < .35f
              && closure(samples[1][i], samples[3][i], 1) < .35f) reopened++;
        ready = reopened >= count / 2;
      }
      failed = !ready;
    } else {
      phase++;
      since = -1;
      count = 0;
    }
  }

  private boolean usable(int i) {
    return i < 2 ? open[i] - shut[i] >= .018f : shut[i] - open[i] >= .10f;
  }

  public float closure(float ear, float blink, int eye) {
    float total = 0, weight = 0;
    if (usable(eye)) {
      total += 3 * clamp((open[eye] - ear) / (open[eye] - shut[eye]));
      weight += 3;
    }
    if (usable(eye + 2)) {
      total += clamp((blink - open[eye + 2]) / (shut[eye + 2] - open[eye + 2]));
      weight++;
    }
    return weight == 0 ? 0 : total / weight;
  }

  private float clamp(float x) {
    return Math.max(0, Math.min(1, x));
  }

  public String encode() {
    if (!ready) return "";
    StringBuilder b = new StringBuilder();
    for (float f : open) b.append(f).append(',');
    for (float f : shut) b.append(f).append(',');
    return b.toString();
  }

  public void restore(String text) {
    reset();
    try {
      String[] v = text.split(",");
      if (v.length != 8) return;
      for (int i = 0; i < 8; i++) {
        float f = Float.parseFloat(v[i]);
        if (!Float.isFinite(f) || f < 0 || f > 2) return;
        if (i < 4) open[i] = f;
        else shut[i - 4] = f;
      }
      ready = (usable(0) || usable(2)) && (usable(1) || usable(3));
    } catch (RuntimeException ignored) {
    }
  }
}
