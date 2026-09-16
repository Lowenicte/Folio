// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr;

import java.util.*;
import org.folio.omr.ported.*;
import org.jgrapht.alg.connectivity.ConnectivityInspector;
import org.jgrapht.graph.DefaultEdge;
import org.jgrapht.graph.SimpleGraph;

/**
 * Experimental integration harness around the migrated numerical primitives. Strip tracing, pairing
 * and bar acceptance below are Folio research glue, NOT Audiveris
 * LinesRetriever/BarsRetriever/SIGraph/MeasuresBuilder. Piano only. Never use candidate output for
 * automatic playback without manual review.
 */
public final class LayoutProbe {
  public static final class Staff {
    private final double left, right, top, bottom, slope;

    public Staff(double left, double right, double top, double bottom, double slope) {
      this.left = left;
      this.right = right;
      this.top = top;
      this.bottom = bottom;
      this.slope = slope;
    }

    public double left() {
      return left;
    }

    public double right() {
      return right;
    }

    public double top() {
      return top;
    }

    public double bottom() {
      return bottom;
    }

    public double slope() {
      return slope;
    }

    double y(double base, double x) {
      return base + slope * x;
    }
  }

  public static final class Box {
    private final int system;
    private final double left, top, right, bottom;

    public Box(int system, double left, double top, double right, double bottom) {
      this.system = system;
      this.left = left;
      this.top = top;
      this.right = right;
      this.bottom = bottom;
    }

    public int system() {
      return system;
    }

    public double left() {
      return left;
    }

    public double top() {
      return top;
    }

    public double right() {
      return right;
    }

    public double bottom() {
      return bottom;
    }
  }

  public static final class Result {
    private final int width, height, interline, lineThickness;
    private final List<Staff> staves;
    private final List<Box> measures;
    private final long millis;

    public Result(
        int width,
        int height,
        int interline,
        int lineThickness,
        List<Staff> staves,
        List<Box> measures,
        long millis) {
      this.width = width;
      this.height = height;
      this.interline = interline;
      this.lineThickness = lineThickness;
      this.staves = staves;
      this.measures = measures;
      this.millis = millis;
    }

    public int width() {
      return width;
    }

    public int height() {
      return height;
    }

    public int interline() {
      return interline;
    }

    public int lineThickness() {
      return lineThickness;
    }

    public List<Staff> staves() {
      return staves;
    }

    public List<Box> measures() {
      return measures;
    }

    public long millis() {
      return millis;
    }
  }

  private static final class Trace {
    final BasicLine fit;
    final double centerY, left, right;
    final int support;

    Trace(BasicLine fit, double centerY, double left, double right, int support) {
      this.fit = fit;
      this.centerY = centerY;
      this.left = left;
      this.right = right;
      this.support = support;
    }

    double centerY() {
      return centerY;
    }
  }

  public Result analyze(Raster gray) {
    long start = System.nanoTime();
    Raster binary = AdaptiveBinarizer.filter(gray);
    ScaleProbe.Scale scale = ScaleProbe.estimate(binary);
    List<Staff> staves = trace(binary, scale.interline());
    List<Box> measures = bars(binary, staves, scale.interline());
    return new Result(
        gray.width(),
        gray.height(),
        scale.interline(),
        scale.lineThickness(),
        List.copyOf(staves),
        List.copyOf(measures),
        (System.nanoTime() - start) / 1_000_000);
  }

  private List<Staff> trace(Raster image, int space) {
    int strips = 16, width = image.width(), height = image.height();
    List<List<Double>> rows = new ArrayList<>();
    for (int s = 0; s < strips; s++) {
      Raster.checkCancelled();
      int left = width * s / strips, right = width * (s + 1) / strips;
      List<Double> peaks = new ArrayList<>();
      for (int y = 0; y < height; ) {
        int count = inkCount(image, left, right, y);
        if (count < (right - left) * .55) {
          y++;
          continue;
        }
        int begin = y;
        double weight = 0, center = 0;
        do {
          weight += count;
          center += count * y;
          y++;
          count = y < height ? inkCount(image, left, right, y) : 0;
        } while (y < height && count >= (right - left) * .55);
        if (y - begin < space * .65) peaks.add(center / weight);
      }
      rows.add(peaks);
    }
    List<Trace> traces = new ArrayList<>();
    for (int seed = 2; seed < strips - 2; seed++) {
      for (double y0 : rows.get(seed)) {
        BasicLine line = new BasicLine();
        double left = width, right = 0;
        int support = 0;
        for (int s = 0; s < strips; s++) {
          double nearest = Double.NaN, distance = space * .7;
          for (double y : rows.get(s))
            if (Math.abs(y - y0) < distance) {
              nearest = y;
              distance = Math.abs(y - y0);
            }
          if (!Double.isNaN(nearest)) {
            double x = width * (s + .5) / strips;
            line.includePoint(x, nearest);
            support++;
            left = Math.min(left, width * s / strips);
            right = Math.max(right, width * (s + 1) / strips);
          }
        }
        if (support < 8 || line.getMeanDistance() > space * .18 || Math.abs(line.getSlope()) > .03)
          continue;
        double center = line.yAtX(width / 2.0);
        Trace candidate = new Trace(line, center, left, right, support);
        int match = -1;
        for (int i = 0; i < traces.size(); i++)
          if (Math.abs(traces.get(i).centerY - center) < space * .5) {
            match = i;
            break;
          }
        if (match < 0) traces.add(candidate);
        else if (traces.get(match).support < support) traces.set(match, candidate);
      }
    }
    traces.sort(Comparator.comparingDouble(Trace::centerY));
    List<Staff> staves = new ArrayList<>();
    for (int i = 0; i + 4 < traces.size(); ) {
      boolean regular = true;
      for (int j = 1; j < 5; j++)
        if (Math.abs(traces.get(i + j).centerY - traces.get(i).centerY - space * j) > space * .3)
          regular = false;
      if (!regular) {
        i++;
        continue;
      }
      double left = 0, right = width, slope = 0;
      for (int j = 0; j < 5; j++) {
        Trace t = traces.get(i + j);
        left = Math.max(left, t.left);
        right = Math.min(right, t.right);
        slope += t.fit.getSlope() / 5;
      }
      double top = traces.get(i).fit.yAtX(0), bottom = traces.get(i + 4).fit.yAtX(0);
      // Refine ends with all five staff lines, avoiding invented page-margin bars.
      int first = -1, last = -1;
      for (int x = 0; x < width; x++) {
        int hits = 0;
        for (int j = 0; j < 5; j++) {
          int y = (int) Math.round(traces.get(i + j).fit.yAtX(x));
          if (image.ink(x, y) || image.ink(x, y - 1) || image.ink(x, y + 1)) hits++;
        }
        if (hits >= 4) {
          if (first < 0) first = x;
          last = x;
        }
      }
      if (first >= 0) {
        left = first;
        right = last;
      }
      staves.add(new Staff(left, right, top, bottom, slope));
      i += 5;
    }
    return staves;
  }

  private int inkCount(Raster image, int left, int right, int y) {
    int sum = 0;
    for (int x = left; x < right; x++) if (image.ink(x, y)) sum++;
    return sum;
  }

  private List<Box> bars(Raster image, List<Staff> staves, int space) {
    List<Box> out = new ArrayList<>();
    // Restricted two-staff piano assumption is visible in the lab and report.
    for (int s = 0; s + 1 < staves.size(); s += 2) {
      Raster.checkCancelled();
      Staff upper = staves.get(s), lower = staves.get(s + 1);
      if (lower.top - upper.bottom > space * 16) continue;
      double left = Math.max(upper.left, lower.left), right = Math.min(upper.right, lower.right);
      List<Double> a = staffBars(image, upper, space), b = staffBars(image, lower, space);
      SimpleGraph<Integer, DefaultEdge> graph = new SimpleGraph<>(DefaultEdge.class);
      for (int i = 0; i < a.size() + b.size(); i++) graph.addVertex(i);
      for (int i = 0; i < a.size(); i++)
        for (int j = 0; j < b.size(); j++)
          if (Math.abs(a.get(i) - b.get(j)) <= space * .65) graph.addEdge(i, a.size() + j);
      List<Double> boundaries = new ArrayList<>();
      boundaries.add(left);
      for (Set<Integer> component : new ConnectivityInspector<>(graph).connectedSets()) {
        if (component.size() < 2) continue;
        double x =
            component.stream()
                .mapToDouble(i -> i < a.size() ? a.get(i) : b.get(i - a.size()))
                .average()
                .orElse(0);
        if (x > left + space && x < right - space) boundaries.add(x);
      }
      boundaries.add(right);
      Collections.sort(boundaries);
      double start = boundaries.get(0);
      for (int i = 1; i < boundaries.size(); i++) {
        double end = boundaries.get(i);
        if (end - start < space * 2) continue;
        double top = Math.min(upper.y(upper.top, start), upper.y(upper.top, end));
        double bottom = Math.max(lower.y(lower.bottom, start), lower.y(lower.bottom, end));
        out.add(
            new Box(
                s / 2 + 1,
                start / image.width(),
                top / image.height(),
                end / image.width(),
                bottom / image.height()));
        start = end;
      }
    }
    return out;
  }

  private List<Double> staffBars(Raster image, Staff staff, int space) {
    List<Double> bars = new ArrayList<>();
    int begin = -1;
    for (int x = Math.max(0, (int) staff.left);
        x <= Math.min(image.width() - 1, staff.right);
        x++) {
      int top = Math.max(0, (int) Math.ceil(staff.y(staff.top, x)));
      int bottom = Math.min(image.height() - 1, (int) Math.floor(staff.y(staff.bottom, x)));
      VerticalCore.Result core = VerticalCore.measure(image, x, x, top, bottom, 1);
      boolean bar = core.whiteRatio() < .13 && core.largestGap() < space * .55;
      if (bar && begin < 0) begin = x;
      if ((!bar || x >= (int) staff.right) && begin >= 0) {
        if (x - begin <= space * 1.5) bars.add((begin + x - 1) / 2.0);
        begin = -1;
      }
    }
    return bars;
  }
}
