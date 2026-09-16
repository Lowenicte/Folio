// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.Rectangle;
import java.awt.geom.Point2D;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import org.audiveris.omr.lag.*;
import org.audiveris.omr.sheet.*;
import org.audiveris.omr.sheet.grid.LineInfo;
import org.audiveris.omr.sheet.rhythm.MeasureStack;
import org.audiveris.omr.sig.inter.Inter;
import org.audiveris.omr.sig.relation.Relation;
import org.audiveris.omr.step.OmrStep;
import org.audiveris.omr.util.HorizontalSide;

/**
 * Canonical data snapshots for finding the first diverging stage. Does not modify the score,
 * thresholds or candidate accept/reject decisions. Entity identifiers are deliberately excluded
 * because parallel work allocates them differently.
 */
public final class SnapshotWriter {
  private static final ObjectMapper JSON = new ObjectMapper();

  public static void write(Sheet sheet, OmrStep step, Path root, long millis) throws Exception {
    Map<String, Object> data = new TreeMap<>();
    data.put("page", sheet.getStub().getNumber());
    data.put("stage", step.name());
    data.put("width", sheet.getWidth());
    data.put("height", sheet.getHeight());
    if (step == OmrStep.LOAD || step == OmrStep.BINARY) {
      var source =
          sheet
              .getPicture()
              .getSource(step == OmrStep.LOAD ? Picture.SourceKey.GRAY : Picture.SourceKey.BINARY);
      byte[] pixels = (byte[]) source.getPixels();
      data.put(
          "rasterSha256",
          HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(pixels)));
    }
    if (step.compareTo(OmrStep.SCALE) >= 0 && sheet.getScale() != null) {
      var s = sheet.getScale();
      Map<String, Object> scale = new TreeMap<>();
      scale.put("interline", s.getInterline());
      scale.put("line", s.getFore());
      scale.put("smallInterline", s.getSmallInterline());
      scale.put("beam", s.getBeamThickness());
      data.put("scale", scale);
    }
    if (step.compareTo(OmrStep.GRID) >= 0) {
      List<Object> systems = new ArrayList<>();
      for (SystemInfo system : sheet.getSystems()) {
        Map<String, Object> sys = new TreeMap<>();
        sys.put("bounds", rectangle(system.getBounds()));
        List<Object> staves = new ArrayList<>();
        for (Staff staff : system.getStaves()) {
          List<Object> lines = new ArrayList<>();
          for (LineInfo line : staff.getLines()) {
            List<Object> points = new ArrayList<>();
            if (line instanceof StaffLine sl)
              for (Point2D p : sl.getPoints()) points.add(List.of(p.getX(), p.getY()));
            else {
              var left = line.getEndPoint(HorizontalSide.LEFT);
              var right = line.getEndPoint(HorizontalSide.RIGHT);
              points.add(List.of(left.getX(), left.getY()));
              points.add(List.of(right.getX(), right.getY()));
            }
            lines.add(points);
          }
          Map<String, Object> st = new TreeMap<>();
          st.put("lines", lines);
          st.put("interline", staff.getSpecificInterline());
          st.put("partIndex", system.getParts().indexOf(staff.getPart()));
          staves.add(st);
        }
        sys.put("staves", staves);
        var graph = system.getSig();
        List<String> vertices = new ArrayList<>(), edges = new ArrayList<>();
        Map<Inter, String> keys = new IdentityHashMap<>();
        for (Inter inter : graph.vertexSet()) {
          String key =
              JSON.writeValueAsString(
                  Arrays.asList(
                      inter.getClass().getSimpleName(),
                      inter.getShape() == null ? null : inter.getShape().name(),
                      rectangle(inter.getBounds()),
                      inter.getGrade()));
          keys.put(inter, key);
          vertices.add(key);
        }
        for (Relation edge : graph.edgeSet())
          edges.add(
              JSON.writeValueAsString(
                  List.of(
                      edge.getClass().getSimpleName(),
                      keys.get(graph.getEdgeSource(edge)),
                      keys.get(graph.getEdgeTarget(edge)))));
        Collections.sort(vertices);
        Collections.sort(edges);
        sys.put("symbols", vertices);
        sys.put("relations", edges);
        List<Object> stacks = new ArrayList<>();
        for (MeasureStack stack : system.getStacks()) {
          var duration = stack.getExpectedDuration();
          stacks.add(
              Arrays.asList(
                  stack.getLeft(),
                  stack.getRight(),
                  stack.isCautionary(),
                  duration == null ? null : duration.toString()));
        }
        sys.put("measures", stacks);
        systems.add(sys);
      }
      data.put("systems", systems);
    }
    Path dir = root.resolve(String.format(Locale.ROOT, "page-%02d", sheet.getStub().getNumber()));
    Files.createDirectories(dir);
    Files.writeString(
        dir.resolve(step.name() + ".json"),
        JSON.writerWithDefaultPrettyPrinter().writeValueAsString(data));
    Files.writeString(dir.resolve(step.name() + ".time.txt"), Long.toString(millis));
  }

  private static Object rectangle(Rectangle rectangle) {
    return rectangle == null
        ? null
        : List.of(rectangle.x, rectangle.y, rectangle.width, rectangle.height);
  }
}
