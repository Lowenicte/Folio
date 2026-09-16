package org.folio.score.input;

/** A deliberate closure arms an action; a stable reopening commits it. Lost faces cancel it. */
public final class EyeHold {
  private long previous = -1, openAt = -1, closedAt = -1, last = -10000;
  private int candidate, pending, frames;
  private boolean ready;
  private String reason = "need_open";

  public String reason() {
    return reason;
  }

  public long heldMs(long now) {
    return closedAt < 0 ? 0 : now - closedAt;
  }

  public void reset() {
    previous = openAt = closedAt = -1;
    candidate = pending = frames = 0;
    ready = false;
    reason = "need_open";
  }

  public int update(
      float l, float r, boolean valid, long now, int hold, float threshold, boolean both) {
    return update(l, r, valid, now, hold, threshold, both, 0);
  }

  public int update(
      float l,
      float r,
      boolean valid,
      long now,
      int hold,
      float threshold,
      boolean both,
      float contrast) {
    boolean gap = previous >= 0 && now - previous > 300;
    if (!valid || gap) {
      reset();
      previous = now;
      reason = valid ? "frame_gap" : "invalid_face";
      return 0;
    }
    previous = now;
    float close = Math.max(.45f, Math.min(.95f, threshold)), open = close;
    if (l < open && r < open) {
      if (openAt < 0) openAt = now;
      if (pending != 0 && now - openAt >= 80) {
        int result = pending;
        reset();
        previous = now;
        last = now;
        reason = "trigger";
        return result;
      }
      if (now - openAt >= 180 && now - last >= 700) ready = true;
      candidate = frames = 0;
      closedAt = -1;
      reason = ready ? "ready" : "opening";
      return 0;
    }
    openAt = -1;
    if (pending != 0) {
      if (now - closedAt > 2500) {
        reset();
        reason = "hold_timeout";
      } else reason = "reopen_to_turn";
      return 0;
    }
    int eye =
        both
            ? (l >= close && r >= close ? 1 : 0)
            : l >= close && r < close && l - r >= contrast
                ? -1
                : r >= close && l < close && r - l >= contrast ? 1 : 0;
    if (!ready || eye == 0) {
      candidate = frames = 0;
      closedAt = -1;
      reason = !both && l >= close && r >= close ? "both_eyes_closed" : "score_or_contrast_low";
      return 0;
    }
    if (candidate != eye) {
      candidate = eye;
      closedAt = now;
      frames = 0;
    }
    frames++;
    if (now - closedAt >= hold && frames >= 3) {
      pending = eye;
      reason = "reopen_to_turn";
    } else reason = "holding";
    return 0;
  }
}
