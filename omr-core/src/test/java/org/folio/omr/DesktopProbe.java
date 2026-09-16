// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr;

import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.folio.omr.ported.*;

/**
 * Runs on the UNMODIFIED Audiveris distribution runtime/classpath for differential testing.
 * Reflection keeps desktop-only dependencies out of the Android build.
 */
public final class DesktopProbe {
  public static void main(String[] args) throws Exception {
    boolean compare = Boolean.parseBoolean(args[0]);
    if (compare) parity();
    StringBuilder output = new StringBuilder("[\n");
    for (int index = 2; index < args.length; index++) {
      Path path = Path.of(args[index]);
      var image = ImageIO.read(path.toFile());
      int w = image.getWidth(), h = image.getHeight();
      byte[] gray = new byte[w * h];
      for (int y = 0; y < h; y++)
        for (int x = 0; x < w; x++) {
          int c = image.getRGB(x, y);
          gray[y * w + x] =
              (byte)
                  ((((c >> 16) & 255) * 299 + ((c >> 8) & 255) * 587 + (c & 255) * 114 + 500)
                      / 1000);
        }
      Raster raster = new Raster(w, h, gray);
      int differences = -1;
      if (compare) {
        Class<?> processor = Class.forName("ij.process.ByteProcessor");
        Object input =
            processor.getConstructor(int.class, int.class, byte[].class).newInstance(w, h, gray);
        Class<?> filter = Class.forName("org.audiveris.omr.image.VerticalFilter");
        Object original =
            filter.getConstructor(processor, double.class, double.class).newInstance(input, .7, .9);
        Object reference = filter.getMethod("filteredImage").invoke(original);
        byte[] expected = (byte[]) processor.getMethod("getPixels").invoke(reference);
        byte[] actual = AdaptiveBinarizer.filter(raster).pixels();
        differences = 0;
        for (int i = 0; i < expected.length; i++) if (expected[i] != actual[i]) differences++;
      }
      LayoutProbe.Result result = new LayoutProbe().analyze(raster);
      if (index > 2) output.append(",\n");
      output
          .append("{\"file\":\"")
          .append(path.toString().replace("\\", "/"))
          .append("\",\"width\":")
          .append(w)
          .append(",\"height\":")
          .append(h)
          .append(",\"binaryDifferences\":")
          .append(differences)
          .append(",\"interline\":")
          .append(result.interline())
          .append(",\"staves\":")
          .append(result.staves().size())
          .append(",\"millis\":")
          .append(result.millis())
          .append(",\"measures\":[");
      for (int i = 0; i < result.measures().size(); i++) {
        var m = result.measures().get(i);
        if (i > 0) output.append(',');
        output
            .append('[')
            .append(m.system())
            .append(',')
            .append(m.left())
            .append(',')
            .append(m.top())
            .append(',')
            .append(m.right())
            .append(',')
            .append(m.bottom())
            .append(']');
      }
      output.append("]}");
      System.out.println(
          path.getFileName()
              + ": scale="
              + result.interline()
              + " staff="
              + result.staves().size()
              + " measures="
              + result.measures().size()
              + " binaryDiff="
              + differences
              + " ms="
              + result.millis());
    }
    Files.writeString(Path.of(args[1]), output.append("\n]").toString());
  }

  private static void parity() throws Exception {
    Random random = new Random(5110);
    Class<?> original = Class.forName("org.audiveris.omr.math.BasicLine");
    for (int i = 0; i < 1000; i++) {
      Object reference = original.getConstructor().newInstance();
      BasicLine actual = new BasicLine();
      for (int p = 0; p < 30; p++) {
        double x = random.nextDouble() * 4000, y = x * .01 + random.nextDouble() * 10;
        original.getMethod("includePoint", double.class, double.class).invoke(reference, x, y);
        actual.includePoint(x, y);
      }
      for (String method : new String[] {"getSlope", "getMeanDistance"}) {
        double a = (double) original.getMethod(method).invoke(reference);
        double b = (double) BasicLine.class.getMethod(method).invoke(actual);
        if (Double.doubleToLongBits(a) != Double.doubleToLongBits(b))
          throw new AssertionError(method);
      }
    }
    Class<?> function = Class.forName("org.audiveris.omr.math.IntegerFunction");
    Class<?> peaks = Class.forName("org.audiveris.omr.math.HiLoPeakFinder");
    for (int trial = 0; trial < 100; trial++) {
      Object reference = function.getConstructor(int.class, int.class).newInstance(0, 100);
      IntegerFunction actual = new IntegerFunction(0, 100);
      for (int x = 0; x <= 100; x++) {
        int count = (int) (Math.exp(-Math.pow((x - 30) / 6.0, 2)) * 1000 + random.nextInt(30));
        function.getMethod("addValue", int.class, int.class).invoke(reference, x, count);
        actual.addValue(x, count);
      }
      Object finder = peaks.getConstructor(String.class, function).newInstance("parity", reference);
      List<?> expected =
          (List<?>)
              peaks
                  .getMethod("findPeaks", int.class, int.class, double.class)
                  .invoke(finder, 1, 50, .03);
      List<Range> got = new HiLoPeakFinder("parity", actual).findPeaks(1, 50, .03);
      if (expected.size() != got.size()) throw new AssertionError("peak count");
      for (int i = 0; i < got.size(); i++)
        for (String field : new String[] {"min", "main", "max"}) {
          int a = expected.get(i).getClass().getField(field).getInt(expected.get(i));
          if (a != Range.class.getField(field).getInt(got.get(i)))
            throw new AssertionError("peak " + field);
        }
    }
    System.out.println(
        "PASS: 1000 original BasicLine fits + 100 original HiLoPeakFinder histograms");
  }
}
