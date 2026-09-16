// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr;

import static org.junit.Assert.*;

import java.util.Random;
import org.junit.Test;

public class Java2DParityTest {
  @Test
  public void curvedAreasAndWindingMatchJava2D() {
    Random random = new Random(51102);
    for (int trial = 0; trial < 100; trial++) {
      var source = new java.awt.geom.Path2D.Double(trial % 2);
      var port = new org.folio.omr.j2d.geom.Path2D.Double(trial % 2);
      source.moveTo(0, 0);
      port.moveTo(0, 0);
      for (int n = 0; n < 5; n++) {
        double[] p = random.doubles(6, -100, 100).toArray();
        source.curveTo(p[0], p[1], p[2], p[3], p[4], p[5]);
        port.curveTo(p[0], p[1], p[2], p[3], p[4], p[5]);
      }
      source.closePath();
      port.closePath();
      var a = new java.awt.geom.Area(source);
      var b = new org.folio.omr.j2d.geom.Area(port);
      var cutA = new java.awt.geom.Area(new java.awt.geom.Ellipse2D.Double(-20, -25, 45, 50));
      var cutB =
          new org.folio.omr.j2d.geom.Area(
              new org.folio.omr.j2d.geom.Ellipse2D.Double(-20, -25, 45, 50));
      switch (trial % 4) {
        case 0 -> {
          a.add(cutA);
          b.add(cutB);
        }
        case 1 -> {
          a.subtract(cutA);
          b.subtract(cutB);
        }
        case 2 -> {
          a.intersect(cutA);
          b.intersect(cutB);
        }
        case 3 -> {
          a.exclusiveOr(cutA);
          b.exclusiveOr(cutB);
        }
      }
      for (int p = 0; p < 200; p++) {
        double x = random.nextDouble() * 220 - 110, y = random.nextDouble() * 220 - 110;
        assertEquals(a.contains(x, y), b.contains(x, y));
      }
      var ra = a.getBounds();
      var rb = b.getBounds();
      assertArrayEquals(
          new int[] {ra.x, ra.y, ra.width, ra.height}, new int[] {rb.x, rb.y, rb.width, rb.height});
    }
  }

  @Test
  public void doublePathsRetainSubpixelCoordinates() {
    var path = new org.folio.omr.j2d.geom.Path2D.Double();
    double x = 1234.123456789123, y = 678.987654321987;
    path.moveTo(x, y);
    path.curveTo(x + .000000001, y + .000000002, x + 1, y + 2, x + 3, y + 4);
    var iterator = path.getPathIterator(null);
    double[] p = new double[6];
    assertEquals(0, iterator.currentSegment(p));
    assertEquals(x, p[0], 0);
    assertEquals(y, p[1], 0);
    iterator.next();
    assertEquals(3, iterator.currentSegment(p));
    assertEquals(x + .000000001, p[0], 0);
  }
}
