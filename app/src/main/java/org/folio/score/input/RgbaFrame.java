package org.folio.score.input;

import android.graphics.Bitmap;
import java.nio.*;

/** Copies only the sampled pixels, even when a vendor ignores CameraX's requested resolution. */
public final class RgbaFrame {
  public static Bitmap copy(
      ByteBuffer source, int width, int height, int rowStride, int pixelStride, int maxEdge) {
    if (width <= 0 || height <= 0 || pixelStride < 4 || maxEdge < 1)
      throw new IllegalArgumentException("rgba_shape");
    float scale = Math.min(1f, maxEdge / (float) Math.max(width, height));
    int w = Math.max(1, Math.round(width * scale)), h = Math.max(1, Math.round(height * scale));
    int[] pixels = new int[w * h];
    ByteBuffer input = source.duplicate().order(ByteOrder.nativeOrder());
    // copyPixelsFromBuffer expects native bitmap bytes; do not reinterpret RGBA as Java ARGB
    // colors.
    for (int y = 0; y < h; y++) {
      int sy = Math.min(height - 1, (int) ((y + .5f) * height / h));
      for (int x = 0; x < w; x++) {
        int sx = Math.min(width - 1, (int) ((x + .5f) * width / w));
        pixels[y * w + x] = input.getInt(sy * rowStride + sx * pixelStride);
      }
    }
    Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    bitmap.copyPixelsFromBuffer(IntBuffer.wrap(pixels));
    return bitmap;
  }
}
