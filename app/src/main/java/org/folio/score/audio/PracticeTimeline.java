package org.folio.score.audio;

/** Maps output frames to source frames, including silent count-in and bounded A–B loops. */
public final class PracticeTimeline {
  public final long start, end, loopStart, lead;
  public final boolean loop;

  public PracticeTimeline(long start, long total, boolean loop, long a, long b, long lead) {
    end = loop && b > a && b <= total ? b : total;
    loopStart = a >= 0 && a < end ? a : 0;
    this.loop = loop;
    this.lead = Math.max(0, lead);
    this.start =
        loop ? Math.max(loopStart, Math.min(start, end - 1)) : Math.max(0, Math.min(start, total));
  }

  public boolean counting(long output) {
    return output < lead;
  }

  public long source(long output) {
    long cursor = start + Math.max(0, output - lead);
    return loop
        ? loopStart + Math.floorMod(cursor - loopStart, Math.max(1, end - loopStart))
        : cursor;
  }

  public int segment(long output, int wanted) {
    if (counting(output)) return (int) Math.min(wanted, lead - output);
    return (int) Math.max(0, Math.min(wanted, end - source(output)));
  }
}
