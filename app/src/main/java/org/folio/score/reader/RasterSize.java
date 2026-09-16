package org.folio.score.reader;

/** Enforces the pixel budget after dimension rounding, before allocating a bitmap. */
record RasterSize(int width, int height) {
  static RasterSize limit(int width, int height, int maxPixels) {
    if (width < 1 || height < 1 || maxPixels < 1)
      throw new IllegalArgumentException("Raster dimensions and budget must be positive");
    long pixels = (long) width * height;
    if (pixels <= maxPixels) return new RasterSize(width, height);
    double ratio = Math.sqrt(maxPixels / (double) pixels);
    int boundedWidth = Math.min(maxPixels, Math.max(1, (int) Math.floor(width * ratio)));
    int boundedHeight = Math.max(1, (int) Math.floor(height * ratio));
    // A hard integer bound also covers extreme aspect ratios and floating-point roundoff.
    boundedHeight = Math.min(boundedHeight, maxPixels / boundedWidth);
    return new RasterSize(boundedWidth, boundedHeight);
  }
}
