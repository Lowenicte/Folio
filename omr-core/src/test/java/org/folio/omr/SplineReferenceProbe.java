// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr;

import java.nio.file.*;
import java.util.*;
import org.folio.omr.ported.NaturalSpline;

/** Reads actual Audiveris staff control points; uses the unmodified desktop spline as reference. */
public final class SplineReferenceProbe {
  public static void main(String[] args) throws Exception {
    Class<?> original = Class.forName("org.audiveris.omr.math.NaturalSpline");
    List<String> fixtures = new ArrayList<>();
    int samples = 0;
    for (String line : Files.readAllLines(Path.of(args[0]))) {
      String[] fields = line.split("\t");
      String[] pairs = fields[1].split(";");
      double[] xx = new double[pairs.length], yy = new double[pairs.length];
      for (int i = 0; i < pairs.length; i++) {
        String[] xy = pairs[i].split(",");
        xx[i] = Double.parseDouble(xy[0]);
        yy[i] = Double.parseDouble(xy[1]);
      }
      Object reference =
          original.getMethod("interpolate", double[].class, double[].class).invoke(null, xx, yy);
      NaturalSpline port = NaturalSpline.interpolate(xx, yy);
      StringBuilder expected = new StringBuilder();
      for (int i = 0; i <= 32; i++) {
        double x = xx[0] + (xx[xx.length - 1] - xx[0]) * i / 32;
        double y = (double) original.getMethod("yAtX", double.class).invoke(reference, x);
        double slope =
            (double) original.getMethod("yDerivativeAtX", double.class).invoke(reference, x);
        if (Double.doubleToLongBits(y) != Double.doubleToLongBits(port.yAtX(x))
            || Double.doubleToLongBits(slope) != Double.doubleToLongBits(port.yDerivativeAtX(x)))
          throw new AssertionError(fields[0] + " sample " + i);
        if (i > 0) expected.append(';');
        expected.append(x).append(',').append(y).append(',').append(slope);
        samples++;
      }
      fixtures.add(line + "\t" + expected);
    }
    Files.write(Path.of(args[1]), fixtures);
    System.out.println(
        "PASS: "
            + fixtures.size()
            + " actual staff curves, "
            + samples
            + " ordinate/derivative pairs, bitwise equal to original Audiveris");
  }
}
