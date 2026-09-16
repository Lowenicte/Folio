// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr.ported;

/** Owned 8-bit raster. 0 is foreground; 255 is background after binarization. */
public final class Raster {
  private final int width, height;
  private final byte[] pixels;

  public Raster(int width, int height, byte[] pixels) {
    if (width < 1
        || height < 1
        || (long) width * height > 8_000_000L
        || pixels.length != width * height)
      throw new IllegalArgumentException("Invalid raster size");
    this.width = width;
    this.height = height;
    this.pixels = pixels;
  }

  public int width() {
    return width;
  }

  public int height() {
    return height;
  }

  public byte[] pixels() {
    return pixels;
  }

  public int get(int x, int y) {
    return pixels[y * width + x] & 255;
  }

  public boolean ink(int x, int y) {
    return x >= 0 && y >= 0 && x < width && y < height && get(x, y) == 0;
  }

  public static void checkCancelled() {
    if (Thread.currentThread().isInterrupted())
      throw new java.util.concurrent.CancellationException();
  }
}
