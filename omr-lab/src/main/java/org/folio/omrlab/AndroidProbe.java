// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omrlab;

import android.graphics.Bitmap;
import org.folio.omr.LayoutProbe;
import org.folio.omr.ported.Raster;
import org.json.*;

public final class AndroidProbe {
  public static LayoutProbe.Result analyze(Bitmap bitmap) {
    int w = bitmap.getWidth(), h = bitmap.getHeight();
    byte[] gray = new byte[w * h];
    int[] row = new int[w];
    for (int y = 0; y < h; y++) {
      Raster.checkCancelled();
      bitmap.getPixels(row, 0, w, 0, y, w, 1);
      for (int x = 0; x < w; x++) {
        int c = row[x];
        gray[y * w + x] =
            (byte)
                ((((c >> 16) & 255) * 299 + ((c >> 8) & 255) * 587 + (c & 255) * 114 + 500) / 1000);
      }
    }
    return new LayoutProbe().analyze(new Raster(w, h, gray));
  }

  public static JSONObject diagnostics(LayoutProbe.Result r, int page, int pageCount)
      throws JSONException {
    JSONObject json = new JSONObject();
    json.put("method", "audiveris-core-port-probe-0.1");
    json.put("fullAudiveris", false);
    json.put("page", page);
    json.put("pageCount", pageCount);
    json.put("width", r.width());
    json.put("height", r.height());
    json.put("interline", r.interline());
    json.put("lineThickness", r.lineThickness());
    json.put("millis", r.millis());
    json.put("staffCount", r.staves().size());
    JSONArray boxes = new JSONArray();
    for (var m : r.measures())
      boxes.put(new JSONArray(new double[] {m.system(), m.left(), m.top(), m.right(), m.bottom()}));
    json.put("measures", boxes);
    json.put(
        "limitations",
        "Experimental piano pairing; no full GRID, symbol classifier, courtesy detection or meter"
            + " recognition. Not a Folio structure import.");
    return json;
  }
}
