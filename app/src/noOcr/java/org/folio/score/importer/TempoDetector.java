package org.folio.score.importer;

import android.content.Context;
import android.graphics.Bitmap;

/** FOSS build: structured-file tempo still works; no proprietary OCR SDK is linked. */
public final class TempoDetector {
  public static boolean available() {
    return false;
  }

  public static TempoResult recognize(Context context, Bitmap header) {
    return new TempoResult(0, "此版本未包含 OCR", "");
  }

  public static int detect(Context context, Bitmap header) {
    return 0;
  }
}
