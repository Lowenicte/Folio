// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr;

import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;

/**
 * Explicit polygon adapter, NOT a java.awt.geom.Area compatibility class. Curved paths and Java2D
 * winding rules must be handled by a future checked adapter.
 */
public final class GeometryProbe {
  public static Geometry polygon(double... xy) {
    if (xy.length < 6 || xy.length % 2 != 0) throw new IllegalArgumentException("Expected polygon");
    Coordinate[] points = new Coordinate[xy.length / 2 + 1];
    for (int i = 0; i < xy.length / 2; i++) {
      if (!Double.isFinite(xy[2 * i]) || !Double.isFinite(xy[2 * i + 1]))
        throw new IllegalArgumentException("Non-finite point");
      points[i] = new Coordinate(xy[2 * i], xy[2 * i + 1]);
    }
    points[points.length - 1] = points[0].copy();
    Geometry polygon = new GeometryFactory().createPolygon(points);
    if (!polygon.isValid()) throw new IllegalArgumentException("Invalid polygon topology");
    return polygon;
  }

  public static double smokeTest() {
    return polygon(0, 0, 10, 0, 10, 10, 0, 10)
        .intersection(polygon(5, 5, 15, 5, 15, 15, 5, 15))
        .getArea();
  }
}
