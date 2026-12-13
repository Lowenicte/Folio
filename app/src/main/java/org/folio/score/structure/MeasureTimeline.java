package org.folio.score.structure;

import java.util.Comparator;
import java.util.function.Predicate;

/** Piecewise tempo integration in the transport source-time domain; no rhythm slots. */
public final class MeasureTimeline {
  private static final Comparator<ScoreStructure.Region> READING_ORDER =
      Comparator.comparingInt((ScoreStructure.Region region) -> region.page)
          .thenComparingDouble(region -> region.top)
          .thenComparingDouble(region -> region.left);

  public static final class Position {
    private final int measure, occurrence;
    private final double fraction;
    private final boolean finished;

    Position(int m, int o, double f, boolean end) {
      measure = m;
      occurrence = o;
      fraction = f;
      finished = end;
    }

    public int measure() {
      return measure;
    }

    public int occurrence() {
      return occurrence;
    }

    public double fraction() {
      return fraction;
    }

    public boolean finished() {
      return finished;
    }
  }

  private final int[] order;
  private final double[] quarters;
  private final int[] tempos;
  private volatile Clock cached;

  public MeasureTimeline(ScoreStructure s) {
    order = s.order();
    quarters = new double[order.length];
    tempos = new int[order.length];
    int[] effective = new int[s.measures.size()];
    int tempo = 0;
    for (int i = 0; i < effective.length; i++) {
      if (s.measures.get(i).bpm > 0) tempo = s.measures.get(i).bpm;
      effective[i] = tempo;
    }
    for (int i = 0; i < order.length; i++) {
      quarters[i] = s.duration(s.measures.get(order[i]));
      tempos[i] = effective[order[i]];
    }
  }

  public final class Clock implements org.folio.score.audio.PulseClock {
    final int bpm, offset;
    final double unit;
    final double[] times = new double[order.length + 1], beats = new double[order.length + 1];

    Clock(int bpm, int offset, double unit) {
      this.bpm = bpm;
      this.offset = offset;
      this.unit = unit;
      times[0] = offset;
      for (int i = 0; i < order.length; i++) {
        beats[i + 1] = beats[i] + quarters[i] / unit;
        times[i + 1] = times[i] + quarters[i] / unit * 60000 / (tempos[i] > 0 ? tempos[i] : bpm);
      }
    }

    private int index(double[] values, double x) {
      int lo = 0, hi = order.length;
      while (lo < hi) {
        int mid = (lo + hi) / 2;
        if (values[mid + 1] <= x) lo = mid + 1;
        else hi = mid;
      }
      return Math.min(lo, order.length - 1);
    }

    public double beatAt(double ms) {
      if (order.length == 0) return (ms - offset) * bpm / 60000;
      int i = index(times, ms);
      return beats[i] + (ms - times[i]) / (times[i + 1] - times[i]) * (beats[i + 1] - beats[i]);
    }

    public double timeAt(double beat) {
      if (order.length == 0) return offset + beat * 60000 / bpm;
      int i = index(beats, beat);
      return times[i] + (beat - beats[i]) / (beats[i + 1] - beats[i]) * (times[i + 1] - times[i]);
    }

    public double beatDurationAt(long ms) {
      int i = index(times, ms);
      return i < 0 ? 60000.0 / bpm : (times[i + 1] - times[i]) / (beats[i + 1] - beats[i]);
    }
  }

  public Clock clock(int bpm, int offset, double unit) {
    Clock c = cached;
    if (c == null || c.bpm != bpm || c.offset != offset || c.unit != unit)
      cached = c = new Clock(bpm, offset, unit);
    return c;
  }

  public Position at(long milliseconds, int bpm, int offset, double unit) {
    if (order.length == 0 || milliseconds < offset) return null;
    Clock c = clock(bpm, offset, unit);
    int i = c.index(c.times, milliseconds);
    return new Position(
        order[i],
        i,
        Math.max(0, Math.min(1, (milliseconds - c.times[i]) / (c.times[i + 1] - c.times[i]))),
        milliseconds >= c.times[order.length]);
  }

  public long timeFor(int measure, int bpm, int offset, double unit) {
    Clock c = clock(bpm, offset, unit);
    for (int i = 0; i < order.length; i++)
      if (order[i] == measure) return Math.max(0, Math.round(c.times[i]));
    return -1;
  }

  /**
   * Find the first playable region in the destination, preferring repeats in the turn direction.
   */
  public long timeForView(
      ScoreStructure score,
      Predicate<ScoreStructure.Region> inView,
      long now,
      boolean forward,
      int bpm,
      int offset,
      double unit) {
    Clock c = clock(bpm, offset, unit);
    ScoreStructure.Region first = null;
    double nearest = 0;
    boolean inDirection = false;
    for (int i = 0; i < order.length; i++) {
      var measure = score.measures.get(order[i]);
      double x = 0;
      for (var region : measure.regions()) {
        if (inView.test(region)) {
          int comparison = first == null ? -1 : READING_ORDER.compare(region, first);
          if (comparison <= 0) {
            double entrance = regionEntrance(c, i, x, measure);
            boolean preferred = forward ? entrance >= now : entrance <= now;
            if (comparison < 0
                || (preferred != inDirection
                    ? preferred
                    : Math.abs(entrance - now) < Math.abs(nearest - now))) {
              first = region;
              nearest = entrance;
              inDirection = preferred;
            }
          }
        }
        x += region.right - region.left;
      }
    }
    return first == null ? -1 : Math.max(0, (long) Math.ceil(nearest));
  }

  private double regionEntrance(Clock c, int occurrence, double x, ScoreStructure.Measure measure) {
    return c.times[occurrence]
        + (c.times[occurrence + 1] - c.times[occurrence]) * x / measure.width();
  }

  /** Upcoming geometry in musical beats; source-time lookahead naturally follows local tempos. */
  public Position ahead(long ms, int bpm, int offset, double unit, double leadBeats) {
    Clock c = clock(bpm, offset, unit);
    return at(Math.round(c.timeAt(c.beatAt(ms) + leadBeats)), bpm, offset, unit);
  }

  /** Stop lookahead at the first page boundary, even for extremely short measures. */
  public ScoreStructure.Region displayRegion(
      ScoreStructure s, long ms, int bpm, int offset, double unit, double leadBeats) {
    Position p = at(ms, bpm, offset, unit);
    if (p == null) return null;
    var current = s.measures.get(p.measure()).regionAt(p.fraction());
    Clock c = clock(bpm, offset, unit);
    double limit = c.timeAt(c.beatAt(ms) + leadBeats);
    for (int i = p.occurrence(); i < order.length && c.times[i] <= limit; i++) {
      var m = s.measures.get(order[i]);
      double x = 0;
      for (var r : m.regions()) {
        double entrance = regionEntrance(c, i, x, m);
        x += r.right - r.left;
        if (entrance > ms + .001 && entrance <= limit + .001 && r.page != current.page) return r;
      }
    }
    return current;
  }
}
