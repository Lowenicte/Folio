package org.folio.score.input;

import android.content.Context;

/** Consent is separate from Android's camera permission and is never imported with a score. */
public final class CameraPrivacy {
  private static final String KEY = "mediapipeMetricsConsentV1";

  public static boolean accepted(Context context) {
    return context
        .getSharedPreferences("reader-inputs", Context.MODE_PRIVATE)
        .getBoolean(KEY, false);
  }

  public static void setAccepted(Context context, boolean accepted) {
    context
        .getSharedPreferences("reader-inputs", Context.MODE_PRIVATE)
        .edit()
        .putBoolean(KEY, accepted)
        .apply();
  }

  public static void requireAccepted(Context context) {
    if (!accepted(context)) throw new IllegalStateException("Camera SDK consent is required");
  }
}
