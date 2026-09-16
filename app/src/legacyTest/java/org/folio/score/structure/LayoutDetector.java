package org.folio.score.structure;

import java.util.*;
import java.util.function.BooleanSupplier;

/** Historical training-free baseline, retained only for regression comparisons; never shipped. */
public final class LayoutDetector {
  public static final class Row {
    private final float left, top, right, bottom;
    private final float[] divisions;

    Row(float l, float t, float r, float b, float[] xs) {
      left = l;
      top = t;
      right = r;
      bottom = b;
      divisions = xs;
    }

    public float left() {
      return left;
    }

    public float top() {
      return top;
    }

    public float right() {
      return right;
    }

    public float bottom() {
      return bottom;
    }

    public float[] divisions() {
      return divisions;
    }
  }

  private static final class Staff {
    final int top, bottom, spacing, left, right;

    Staff(int t, int b, int s, int l, int r) {
      top = t;
      bottom = b;
      spacing = s;
      left = l;
      right = r;
    }
  }

  public static List<Row> detect(
      int[] pixels, int w, int h, int staves, BooleanSupplier cancelled) {
    if (w < 100 || h < 100 || pixels.length != w * h)
      throw new IllegalArgumentException("Invalid page");
    byte[] grey = new byte[pixels.length];
    int[] histogram = new int[256];
    for (int i = 0; i < pixels.length; i++) {
      int p = pixels[i],
          v = (((p >> 16) & 255) * 77 + ((p >> 8) & 255) * 150 + (p & 255) * 29) >> 8;
      grey[i] = (byte) v;
      histogram[v]++;
    }
    double total = 0;
    for (int i = 0; i < 256; i++) total += i * (double) histogram[i];
    double sum = 0, best = -1;
    int count = 0, cut = 128;
    for (int i = 0; i < 255; i++) {
      count += histogram[i];
      sum += i * (double) histogram[i];
      if (count == 0 || count == pixels.length) continue;
      double diff = sum / count - (total - sum) / (pixels.length - count),
          score = count * (double) (pixels.length - count) * diff * diff;
      if (score > best) {
        best = score;
        cut = i;
      }
    }
    cut = Math.max(30, Math.min(200, cut + 16));
    // Estimate a small global skew by projection concentration; retain the original coordinate map.
    double slope = 0, quality = -1;
    for (int step = -5; step <= 5; step++) {
      if (cancelled.getAsBoolean()) throw new java.util.concurrent.CancellationException();
      double k = step * .005;
      int[] projection = new int[h];
      for (int x = 0; x < w; x += 4) {
        int dy = (int) Math.round(k * (x - w / 2.0));
        for (int y = 0; y < h; y += 2)
          if ((grey[y * w + x] & 255) < cut) {
            int row = y - dy;
            if (row >= 0 && row < h) projection[row]++;
          }
      }
      double q = 0;
      for (int n : projection) q += (double) n * n;
      if (q > quality) {
        quality = q;
        slope = k;
      }
    }
    byte[] ink = new byte[w * h];
    int[] sums = new int[h];
    for (int x = 0; x < w; x++) {
      int shift = (int) Math.round(slope * (x - w / 2.0));
      for (int y = 0; y < h; y++) {
        int original = y + shift;
        if (original >= 0 && original < h && (grey[original * w + x] & 255) < cut) {
          ink[y * w + x] = 1;
          sums[y]++;
        }
      }
    }
    List<Integer> lines = new ArrayList<>();
    for (int y = 0; y < h; ) {
      if (sums[y] < w * .28) {
        y++;
        continue;
      }
      int from = y;
      long weight = 0, weighted = 0;
      while (y < h && sums[y] >= w * .28) {
        weight += sums[y];
        weighted += (long) y * sums[y];
        y++;
      }
      if (y - from < Math.max(6, h / 100)) lines.add((int) (weighted / weight));
    }
    List<Staff> staffs = new ArrayList<>();
    for (int i = 0; i + 4 < lines.size(); ) {
      int space = (lines.get(i + 4) - lines.get(i)) / 4;
      boolean regular = space >= 3 && space < h / 35;
      for (int j = 1; j < 5; j++)
        regular &=
            Math.abs(lines.get(i + j) - lines.get(i + j - 1) - space) <= Math.max(2, space * .22);
      if (!regular) {
        i++;
        continue;
      }
      int left = w, right = 0;
      for (int x = 0; x < w; x++) {
        int hits = 0;
        for (int j = 0; j < 5; j++)
          for (int dy = -1; dy <= 1; dy++) {
            int y = lines.get(i + j) + dy;
            if (y >= 0 && y < h && ink[y * w + x] != 0) {
              hits++;
              break;
            }
          }
        if (hits >= 3) {
          left = Math.min(left, x);
          right = x;
        }
      }
      if (right - left > w * .28)
        staffs.add(new Staff(lines.get(i), lines.get(i + 4), space, left, right));
      i += 5;
    }
    List<Row> result = new ArrayList<>();
    for (int i = 0; i < staffs.size(); ) {
      if (cancelled.getAsBoolean()) throw new java.util.concurrent.CancellationException();
      Staff first = staffs.get(i), last = first;
      int take = 1;
      if (staves == 2 && i + 1 < staffs.size()) {
        Staff next = staffs.get(i + 1);
        if (next.top - first.bottom < first.spacing * 16
            && Math.abs(first.left - next.left) < w * .1) {
          last = next;
          take = 2;
        }
      }
      int left = Math.max(first.left, last.left),
          right = Math.min(first.right, last.right),
          space = first.spacing;
      List<Integer> bars = new ArrayList<>();
      bars.add(left);
      for (int x = left + space; x < right - space; x++) {
        int hit1 = 0, hit2 = 0;
        for (int y = first.top; y <= first.bottom; y++) if (dark(ink, w, h, x, y)) hit1++;
        for (int y = last.top; y <= last.bottom; y++) if (dark(ink, w, h, x, y)) hit2++;
        if (hit1 >= .91 * (first.bottom - first.top + 1)
            && hit2 >= .91 * (last.bottom - last.top + 1)) {
          if (x - bars.get(bars.size() - 1) > space * 1.2) bars.add(x);
        }
      }
      bars.add(right);
      // Ignore short clef fragments and collapse double/final barlines rather than creating tiny
      // bars.
      for (int b = bars.size() - 2; b > 0; b--)
        if (bars.get(b + 1) - bars.get(b) < space * 2.5
            || bars.get(b) - bars.get(b - 1) < space * 2.5) bars.remove(b);
      // Some engravers draw the staff through the clef before the first barline.
      // Treat a short, unclosed leading segment as a header candidate. Unusually narrow
      // pickups can also match this heuristic, which is why every layout needs review.
      if (bars.size() >= 4 && bars.get(1) - left < (right - left) * .12) {
        int leftInk = 0;
        for (int y = first.top; y <= first.bottom; y++) if (dark(ink, w, h, left, y)) leftInk++;
        int[] widths = new int[bars.size() - 2];
        for (int b = 0; b < widths.length; b++) widths[b] = bars.get(b + 2) - bars.get(b + 1);
        Arrays.sort(widths);
        if (leftInk < (first.bottom - first.top + 1) * .6
            && bars.get(1) - left < widths[widths.length / 2] * .4) {
          bars.remove(0);
          left = bars.get(0);
        }
      }
      float top = (float) Math.max(0, (first.top - space * 1.5 - Math.abs(slope) * w / 2) / h),
          bottom = (float) Math.min(1, (last.bottom + space * 1.5 + Math.abs(slope) * w / 2) / h);
      float[] xs = new float[bars.size()];
      for (int b = 0; b < xs.length; b++) xs[b] = bars.get(b) / (float) w;
      if (xs.length >= 2) result.add(new Row(left / (float) w, top, right / (float) w, bottom, xs));
      i += take;
    }
    return result;
  }

  private static boolean dark(byte[] ink, int w, int h, int x, int y) {
    return ink[y * w + x] != 0
        || x > 0 && ink[y * w + x - 1] != 0
        || x + 1 < w && ink[y * w + x + 1] != 0;
  }
}
