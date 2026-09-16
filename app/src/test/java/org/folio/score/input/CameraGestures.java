package org.folio.score.input;

/** Pure temporal rules. Model scores are coefficients, not calibrated probabilities. */
public final class CameraGestures {
  public static final class Wink {
    private int candidate;
    private long since, openSince = -1, last = -10000, previous = -1;
    private boolean armed;
    private String reason = "need_open";

    public String reason() {
      return reason;
    }

    public long heldMs(long now) {
      return candidate == 0 ? 0 : Math.max(0, now - since);
    }

    public void reset() {
      candidate = 0;
      openSince = -1;
      armed = false;
      previous = -1;
      reason = "need_open";
    }

    public int update(float left, float right, boolean valid, long now, int holdMs) {
      return update(left, right, valid, now, holdMs, .65f);
    }

    /**
     * -1 anatomical left, +1 right; partial opposite-eye closure is allowed with a clear
     * difference.
     */
    public int update(
        float left, float right, boolean valid, long now, int holdMs, float threshold) {
      return update(left, right, valid, now, holdMs, threshold, false);
    }

    /** Calibrated eyelid closure; both mode avoids the need to wink one eye independently. */
    public int update(
        float left,
        float right,
        boolean valid,
        long now,
        int holdMs,
        float threshold,
        boolean both) {
      boolean stale = previous >= 0 && now - previous > 250;
      if (!valid || stale) reset();
      previous = now;
      if (!valid) {
        reason = "invalid_face";
        return 0;
      }
      if (stale) {
        reason = "frame_gap";
        return 0;
      }
      float closed = Math.max(.20f, Math.min(.80f, threshold));
      float open = Math.min(.25f, closed * .60f);
      if (left < open && right < open) {
        candidate = 0;
        if (openSince < 0) openSince = now;
        if (now - openSince >= 200 && now - last >= 800) armed = true;
        reason = armed ? "ready" : now - last < 800 ? "cooldown" : "opening";
        return 0;
      }
      openSince = -1;
      if (!both && left >= closed && right >= closed && Math.abs(left - right) < .12f) {
        candidate = 0;
        armed = false;
        reason = "both_eyes_closed";
        return 0;
      }
      int eye =
          both
              ? (left >= closed && right >= closed ? 1 : 0)
              : left >= closed && left - right >= .12f && right < .70f
                  ? -1
                  : right >= closed && right - left >= .12f && left < .70f ? 1 : 0;
      if (eye == 0) {
        candidate = 0;
        reason = "score_or_contrast_low";
        return 0;
      }
      if (!armed) {
        reason = "need_open";
        return 0;
      }
      if (candidate != eye) {
        candidate = eye;
        since = now;
      }
      if (now - since < holdMs) {
        reason = "holding";
        return 0;
      }
      last = now;
      armed = false;
      candidate = 0;
      reason = "trigger";
      return eye;
    }
  }

  public static final class Wave {
    private float startX, startY, lastX, travel;
    private long since = -1, previous = -1, absentSince = -1, last = -10000, palmTime = -10000;
    private boolean locked;
    private int movements;
    private boolean startPalm;
    private String reason = "no_hand";

    public String reason() {
      return reason;
    }

    public float travel() {
      return travel;
    }

    public void reset() {
      since = previous = absentSince = -1;
      palmTime = -10000;
      locked = false;
      movements = 0;
      travel = 0;
      reason = "no_hand";
    }

    public boolean update(float x, float y, boolean openPalm, long now) {
      return update(x, y, openPalm, openPalm, now);
    }

    /** Track visible hands before classification; a recent confirmed palm is still required. */
    public boolean update(float x, float y, boolean seen, boolean palm, long now) {
      return update(x, y, seen, palm, now, false);
    }

    public boolean update(
        float x, float y, boolean seen, boolean palm, long now, boolean consistentHand) {
      if (previous >= 0 && now - previous > 250) {
        since = -1;
        palmTime = -10000;
      }
      previous = now;
      if (!seen) {
        since = -1;
        palmTime = -10000;
        travel = 0;
        if (absentSince < 0) absentSince = now;
        if (now - absentSince >= 250) locked = false;
        reason = "no_hand";
        return false;
      }
      absentSince = -1;
      if (locked || now - last < 1000) {
        reason = locked ? "withdraw_hand" : "cooldown";
        return false;
      }
      if (palm) palmTime = now;
      float dx = x - lastX;
      boolean restart =
          since < 0
              || now - since > 800
              || Math.abs(y - startY) > .20f
              || Math.abs(dx) > (consistentHand ? .65f : .45f)
              || (dx * (lastX - startX) < 0 && Math.abs(dx) > .035f);
      if (restart) {
        reason = since < 0 ? "tracking" : "track_reset";
        since = now;
        startX = x;
        startY = y;
        movements = 0;
        startPalm = palm;
      } else if (Math.abs(dx) > .025f) movements++;
      lastX = x;
      travel = Math.abs(x - startX);
      // Dwell must not count towards the minimum movement duration / sample count.
      if (travel < .035f) {
        since = now;
        startX = x;
        startY = y;
        movements = 0;
        startPalm = palm;
      }
      if (now - palmTime > 200) {
        reason = "need_palm";
        return false;
      }
      boolean fastPair =
          consistentHand
              && movements == 1
              && startPalm
              && palm
              && now - since >= 40
              && now - since <= 180
              && travel >= .22f
              && Math.abs(y - startY) <= .12f;
      if (fastPair || (now - since >= 60 && travel >= .18f && movements >= 2)) {
        locked = true;
        last = now;
        since = -1;
        reason = "trigger";
        return true;
      }
      if (!restart) reason = movements < 2 ? "need_motion_samples" : "travel_or_duration_low";
      return false;
    }
  }
}
