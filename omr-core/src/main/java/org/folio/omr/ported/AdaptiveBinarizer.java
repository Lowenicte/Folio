// SPDX-License-Identifier: AGPL-3.0-or-later
// Adapted from Audiveris 5.11.0 AdaptiveFilter (Copyright Audiveris 2026).
// Folio 2026-09-15: replace ImageJ/ConstantSet/integral tiles with row sliding sums.
// Preserve clipped window, population variance, coefficients and <= comparison.
package org.folio.omr.ported;

public final class AdaptiveBinarizer {
  private AdaptiveBinarizer() {}

  public static Raster filter(Raster source) {
    return filter(source, 18, .7, .9);
  }

  public static Raster filter(
      Raster source, int radius, double meanCoefficient, double deviationCoefficient) {
    if (radius < 0 || radius > 256 || !Double.isFinite(meanCoefficient + deviationCoefficient))
      throw new IllegalArgumentException("Invalid adaptive filter parameters");
    int w = source.width(), h = source.height();
    long[] columns = new long[w], squares = new long[w];
    byte[] out = new byte[w * h];
    for (int y = 0; y <= Math.min(h - 1, radius); y++) addRow(source, y, 1, columns, squares);
    for (int y = 0; y < h; y++) {
      Raster.checkCancelled();
      if (y > 0) {
        if (y - radius - 1 >= 0) addRow(source, y - radius - 1, -1, columns, squares);
        if (y + radius < h) addRow(source, y + radius, 1, columns, squares);
      }
      int rows = Math.min(h - 1, y + radius) - Math.max(0, y - radius) + 1;
      long sum = 0, square = 0;
      for (int x = 0; x <= Math.min(w - 1, radius); x++) {
        sum += columns[x];
        square += squares[x];
      }
      for (int x = 0; x < w; x++) {
        if (x > 0) {
          if (x - radius - 1 >= 0) {
            sum -= columns[x - radius - 1];
            square -= squares[x - radius - 1];
          }
          if (x + radius < w) {
            sum += columns[x + radius];
            square += squares[x + radius];
          }
        }
        int count = rows * (Math.min(w - 1, x + radius) - Math.max(0, x - radius) + 1);
        double mean = (double) sum / count;
        double std = Math.sqrt(Math.abs((double) square / count - mean * mean));
        out[y * w + x] =
            (byte)
                (source.get(x, y) <= meanCoefficient * mean + deviationCoefficient * std ? 0 : 255);
      }
    }
    return new Raster(w, h, out);
  }

  private static void addRow(Raster source, int y, int sign, long[] sum, long[] squares) {
    for (int x = 0; x < source.width(); x++) {
      int value = source.get(x, y);
      sum[x] += sign * value;
      squares[x] += sign * value * value;
    }
  }
}
