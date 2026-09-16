package org.folio.score.input;

/** Rising edges only; continuous/half-pedal values cannot retrigger a held pedal. */
public final class PressGate {
  private String reason = "reset";

  public String reason() {
    return reason;
  }

  private final boolean[] down = new boolean[16];
  private long first = -1, last = -10000;

  public void reset() {
    reason = "reset";
    java.util.Arrays.fill(down, false);
    first = -1;
    last = -10000;
  }

  public boolean accept(int status, int value, long now, boolean twice, int windowMs) {
    int ch = status & 15, type = status & 0xF0;
    boolean pressed =
        type == 0x90 ? value > 0 : type == 0x80 ? false : value >= (down[ch] ? 40 : 64);
    boolean edge = pressed && !down[ch];
    down[ch] = pressed;
    if (!edge) {
      reason = pressed ? "held" : "released";
      return false;
    }
    if (now - last < 70) {
      reason = "debounce";
      return false;
    }
    last = now;
    if (!twice) {
      first = -1;
      reason = "trigger";
      return true;
    }
    if (first >= 0 && now - first <= windowMs) {
      first = -1;
      reason = "trigger";
      return true;
    }
    reason = first < 0 ? "double_pending" : "double_expired";
    first = now;
    return false;
  }
}
