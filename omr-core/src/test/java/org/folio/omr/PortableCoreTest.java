// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr;

import static org.junit.Assert.*;

import java.util.Random;
import org.folio.omr.ported.*;
import org.junit.Test;

public class PortableCoreTest {
  @Test
  public void adaptiveBordersAndUniformImages() {
    for (int value : new int[] {0, 80, 255}) {
      byte[] pixels = new byte[21];
      java.util.Arrays.fill(pixels, (byte) value);
      Raster result = AdaptiveBinarizer.filter(new Raster(3, 7, pixels));
      for (byte b : result.pixels()) assertEquals(value == 0 ? 0 : 255, b & 255);
    }
  }

  @Test
  public void geometryAgainstJava2D() {
    Random random = new Random(1401);
    for (int i = 0; i < 1000; i++) {
      double[] p = random.doubles(6, -5000, 5000).toArray();
      assertEquals(
          java.awt.geom.Line2D.ptSegDist(p[0], p[1], p[2], p[3], p[4], p[5]),
          org.folio.omr.geom.Line2D.ptSegDist(p[0], p[1], p[2], p[3], p[4], p[5]),
          1e-7);
      var a = new java.awt.geom.AffineTransform(1.2, .02, -.1, .9, p[0], p[1]);
      var b = new org.folio.omr.geom.AffineTransform(1.2, .02, -.1, .9, p[0], p[1]);
      double[] expected = p.clone(), actual = p.clone();
      a.transform(p, 0, expected, 0, 3);
      b.transform(p, 0, actual, 0, 3);
      assertArrayEquals(expected, actual, 1e-9);
    }
  }

  @Test
  public void polygonAreaAndHoles() {
    assertEquals(25, GeometryProbe.smokeTest(), 1e-10);
    var outer = GeometryProbe.polygon(0, 0, 20, 0, 20, 20, 0, 20);
    var inner = GeometryProbe.polygon(5, 5, 15, 5, 15, 15, 5, 15);
    assertEquals(300, outer.difference(inner).getArea(), 1e-10);
    assertEquals(400, outer.union(inner).getArea(), 1e-10);
  }

  @Test
  public void rejectsInvalidPolygons() {
    assertThrows(
        IllegalArgumentException.class, () -> GeometryProbe.polygon(0, 0, 10, 10, 0, 10, 10, 0));
  }

  @Test
  public void cancellationWorks() {
    Thread.currentThread().interrupt();
    try {
      assertThrows(
          java.util.concurrent.CancellationException.class,
          () -> AdaptiveBinarizer.filter(new Raster(1, 1, new byte[1])));
    } finally {
      Thread.interrupted();
    }
  }

  @Test
  public void syntheticPianoLayout() {
    int w = 800, h = 300;
    byte[] pixels = new byte[w * h];
    java.util.Arrays.fill(pixels, (byte) 255);
    for (int top : new int[] {50, 150}) {
      for (int line = 0; line < 5; line++)
        for (int x = 40; x <= 760; x++) pixels[(top + line * 10) * w + x] = 0;
      for (int x : new int[] {40, 220, 400, 580, 760})
        for (int y = top; y <= top + 40; y++) pixels[y * w + x] = 0;
    }
    var result = new LayoutProbe().analyze(new Raster(w, h, pixels));
    assertEquals(10, result.interline());
    assertEquals(2, result.staves().size());
    assertEquals(4, result.measures().size());
  }
}
