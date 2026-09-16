package org.folio.score.input;

import org.json.*;

/** One MIDI message binding with edge semantics, per-channel double press and cooldown. */
public final class MidiControl {
  public String kind = "C", mode = "press";
  public int key = 67, channel = -1, threshold = 64, cooldown = 100, window = 350;
  public boolean twice;
  public ReaderAction action = ReaderAction.NEXT;
  private final boolean[] active = new boolean[16];
  private final long[] first = new long[16];
  private long last = -10000;

  public MidiControl() {
    reset();
  }

  public void reset() {
    java.util.Arrays.fill(active, false);
    java.util.Arrays.fill(first, -1);
    last = -10000;
  }

  public boolean matches(int status, int number) {
    int t = status & 240;
    return key == number
        && (channel < 0 || channel == (status & 15))
        && (kind.equals("N") ? (t == 128 || t == 144) : kind.equals("P") ? t == 192 : t == 176);
  }

  public boolean accept(int status, int number, int value, long now) {
    if (!matches(status, number)) return false;
    int ch = status & 15, t = status & 240;
    boolean condition =
        kind.equals("P")
            || (kind.equals("N")
                ? t == 144 && value > 0
                : mode.equals("exact")
                    ? value == threshold
                    : value >= (active[ch] ? Math.max(1, threshold - 16) : threshold));
    boolean edge =
        kind.equals("P")
            || (mode.equals("release") ? active[ch] && !condition : !active[ch] && condition);
    active[ch] = condition;
    if (!edge || now - last < cooldown) return false;
    last = now;
    if (!twice) return true;
    if (first[ch] >= 0 && now - first[ch] <= window) {
      first[ch] = -1;
      return true;
    }
    first[ch] = now;
    return false;
  }

  public JSONObject json() {
    try {
      return new JSONObject()
          .put("kind", kind)
          .put("mode", mode)
          .put("key", key)
          .put("channel", channel)
          .put("threshold", threshold)
          .put("cooldown", cooldown)
          .put("window", window)
          .put("twice", twice)
          .put("action", action.name());
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
  }

  public static MidiControl from(JSONObject j) {
    MidiControl c = new MidiControl();
    c.kind = j.optString("kind", "C");
    if (!c.kind.matches("[CNP]")) c.kind = "C";
    c.mode = j.optString("mode", "press");
    c.key = clamp(j.optInt("key", 67), 0, 127);
    c.channel = clamp(j.optInt("channel", -1), -1, 15);
    c.threshold = clamp(j.optInt("threshold", 64), c.mode.equals("exact") ? 0 : 1, 127);
    c.cooldown = clamp(j.optInt("cooldown", 100), 0, 2000);
    c.window = clamp(j.optInt("window", 350), 200, 800);
    c.twice = j.optBoolean("twice");
    try {
      c.action = ReaderAction.valueOf(j.optString("action", "NEXT"));
    } catch (Exception ignored) {
    }
    return c;
  }

  private static int clamp(int n, int a, int b) {
    return Math.max(a, Math.min(b, n));
  }

  public String label() {
    return (kind.equals("N") ? "琴键 " : kind.equals("P") ? "PC " : "CC ")
        + key
        + " · "
        + (channel < 0 ? "全部通道" : "Ch " + (channel + 1))
        + " → "
        + action.label
        + (twice ? " · 双次" : "");
  }
}
