package org.folio.score.input;

/** Mirrored preview coordinates. Begin at a side; ignore the lower keyboard area. */
public final class AirSwipe {
  private float sx, sy, px, size;
  private String side = "", reason = "no_hand";
  private long start = -1, lastSeen = -1, absent = -1, lastTurn = -10000;
  private boolean locked;
  private int direction, samples;

  public String reason() {
    return reason;
  }

  public float travel() {
    return Math.abs(px - sx);
  }

  public void reset() {
    start = lastSeen = absent = -1;
    locked = false;
    direction = samples = 0;
    reason = "no_hand";
  }

  public int update(
      float x, float y, float scale, String identity, boolean seen, long now, float bottom) {
    if (!seen || y > bottom || y < .08f || scale < .025f) {
      if (absent < 0) absent = now;
      if (now - absent >= 250) {
        locked = false;
        start = -1;
      }
      reason = seen ? "outside_roi" : "no_hand";
      return 0;
    }
    absent = -1;
    if (locked || now - lastTurn < 800) {
      reason = "withdraw_hand";
      return 0;
    }
    boolean continuous =
        lastSeen >= 0
            && now - lastSeen <= 280
            && identity.equals(side)
            && scale / Math.max(.001f, size) > .55f
            && scale / Math.max(.001f, size) < 1.8f;
    lastSeen = now;
    side = identity;
    size = scale;
    if (start < 0
        || !continuous
        || now - start > 650
        || Math.abs(y - sy) > .16f
        || direction * (x - px) < -.045f) {
      start = -1;
      direction = 0;
      samples = 0;
      if (x >= .62f) {
        direction = -1;
      } else if (x <= .38f) {
        direction = 1;
      }
      if (direction != 0) {
        start = now;
        sx = x;
        sy = y;
        samples = 1;
      }
      px = x;
      reason = direction == 0 ? "enter_from_side" : "tracking";
      return 0;
    }
    if (Math.abs(x - px) > .02f) samples++;
    px = x;
    if (samples >= 2 && now - start >= 25 && direction * (x - sx) >= .20f) {
      locked = true;
      lastTurn = now;
      reason = "trigger";
      return direction < 0 ? 1 : -1;
    }
    reason = "tracking";
    return 0;
  }
}
