// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omrlab;

import static org.junit.Assert.*;

import android.os.ParcelFileDescriptor;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import org.folio.omr.j2d.geom.*;
import org.folio.omr.ported.NaturalSpline;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class FaithfulGeometryDeviceTest {
  @Test
  public void everyStaffCurveMatchesOriginalDesktop() throws Exception {
    int curves = 0, samples = 0;
    double maxError = 0;
    try (var fd =
            new ParcelFileDescriptor.AutoCloseInputStream(
                InstrumentationRegistry.getInstrumentation()
                    .getUiAutomation()
                    .executeShellCommand(
                        "cat /data/local/tmp/folio-omr-port/staff-curves-reference.tsv"));
        var reader = new BufferedReader(new InputStreamReader(fd))) {
      for (String line; (line = reader.readLine()) != null; ) {
        String[] fields = line.split("\t");
        assertEquals("Missing reference fixture", 3, fields.length);
        String[] pairs = fields[1].split(";");
        double[] xx = new double[pairs.length], yy = new double[pairs.length];
        for (int i = 0; i < pairs.length; i++) {
          String[] p = pairs[i].split(",");
          xx[i] = Double.parseDouble(p[0]);
          yy[i] = Double.parseDouble(p[1]);
        }
        NaturalSpline spline = NaturalSpline.interpolate(xx, yy);
        for (String item : fields[2].split(";")) {
          String[] p = item.split(",");
          double x = Double.parseDouble(p[0]),
              y = Double.parseDouble(p[1]),
              slope = Double.parseDouble(p[2]);
          maxError = Math.max(maxError, Math.abs(y - spline.yAtX(x)));
          assertEquals(fields[0] + " ordinate", y, spline.yAtX(x), 1e-9);
          assertEquals(fields[0] + " derivative", slope, spline.yDerivativeAtX(x), 1e-12);
          samples++;
        }
        curves++;
      }
    }
    assertTrue("Expected the complete two-score corpus", curves > 1000);
    var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    try (var writer = new FileWriter(new File(context.getFilesDir(), "faithful-geometry.json"))) {
      writer.write(
          "{\"curves\":"
              + curves
              + ",\"samples\":"
              + samples
              + ",\"maxOrdinateError\":"
              + maxError
              + "}");
    }
  }

  @Test
  public void java2dCurvedAreaWorksWithoutNativeAwt() {
    Area ring = new Area(new Ellipse2D.Double(0, 0, 100, 100));
    ring.subtract(new Area(new Ellipse2D.Double(25, 25, 50, 50)));
    assertTrue(ring.contains(10, 50));
    assertFalse(ring.contains(50, 50));
    Path2D.Double path = new Path2D.Double();
    path.moveTo(.123456789123, 0);
    path.lineTo(100, 100);
    double[] coordinates = new double[6];
    path.getPathIterator(null).currentSegment(coordinates);
    assertEquals(.123456789123, coordinates[0], 0);
  }
}
