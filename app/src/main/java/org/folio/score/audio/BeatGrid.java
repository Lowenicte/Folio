package org.folio.score.audio;

/** Integer sample-frame timing. Rounding never accumulates across beats or restarts. */
public final class BeatGrid {
  private BeatGrid() {}

  public static long beat(long frame, int rate, int bpm, int offsetMs) {
    long offset = Math.round(offsetMs * (double) rate / 1000);
    return frame < offset ? -1 : Math.floorDiv((frame - offset) * bpm, 60L * rate);
  }

  public static long start(long beat, int rate, int bpm, int offsetMs) {
    return Math.round(offsetMs * (double) rate / 1000) + (beat * 60L * rate + bpm - 1) / bpm;
  }
}
