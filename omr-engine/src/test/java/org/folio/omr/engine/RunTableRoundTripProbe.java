// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr.engine;

import java.io.StringReader;
import java.io.StringWriter;
import javax.xml.bind.JAXBContext;
import org.audiveris.omr.WellKnowns;
import org.audiveris.omr.run.Orientation;
import org.audiveris.omr.run.RunTable;

/** Regression for the zero-sequence glyphs found in Beethoven sheet 9. */
public final class RunTableRoundTripProbe {
  public static void main(String[] args) throws Exception {
    WellKnowns.ensureLoaded();
    JAXBContext context = JAXBContext.newInstance(RunTable.class);
    int cases = 0;
    for (Orientation orientation : Orientation.values()) {
      for (int[] size : new int[][] {{0, 13}, {13, 0}, {0, 0}, {10, 13}}) {
        RunTable table = new RunTable(orientation, size[0], size[1]);
        if (size[0] > 0 && size[1] > 0) table.addRun(0, 1, 3);
        String xml = marshal(context, table);
        RunTable restored =
            (RunTable) context.createUnmarshaller().unmarshal(new StringReader(xml));
        if (!xml.equals(marshal(context, restored))) throw new AssertionError("Run pixels changed");
        if (table.getWeight() != restored.getWeight()) throw new AssertionError("Weight changed");
        cases++;
      }
    }
    System.out.println(
        "PASS: " + cases + " empty/non-empty run tables retain identical XML and pixel weights");
  }

  private static String marshal(JAXBContext context, RunTable table) throws Exception {
    StringWriter out = new StringWriter();
    context.createMarshaller().marshal(table, out);
    return out.toString();
  }
}
