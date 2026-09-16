// SPDX-License-Identifier: AGPL-3.0-or-later
// Adapted from Audiveris 5.11.0 AreaUtil.verticalCore (Copyright Audiveris 2026).
// Folio 2026-09-15: explicit linear ribbon instead of GeoPath/ImageJ.
package org.folio.omr.ported;

public final class VerticalCore {
  public static final class Result {
    private final int length, largestGap;
    private final double whiteRatio;

    public Result(int length, int largestGap, double whiteRatio) {
      this.length = length;
      this.largestGap = largestGap;
      this.whiteRatio = whiteRatio;
    }

    public int length() {
      return length;
    }

    public int largestGap() {
      return largestGap;
    }

    public double whiteRatio() {
      return whiteRatio;
    }
  }

  public static Result measure(
      Raster binary, double topX, double bottomX, int top, int bottom, double halfWidth) {
    if (top < 0 || bottom >= binary.height() || top > bottom || halfWidth < 0)
      throw new IllegalArgumentException("Invalid ribbon");
    int whites = 0, lastWhite = -1, lastBlack = -1, gap = 0;
    for (int y = top; y <= bottom; y++) {
      double x = topX + (bottomX - topX) * (y - top) / Math.max(1, bottom - top);
      boolean empty = true;
      for (int xx = (int) Math.floor(x - halfWidth); xx <= Math.ceil(x + halfWidth); xx++)
        if (binary.ink(xx, y)) {
          empty = false;
          break;
        }
      if (empty) {
        whites++;
        lastWhite = y;
      } else {
        if (lastWhite != -1 && lastBlack != -1) gap = Math.max(gap, lastWhite - lastBlack);
        lastBlack = y;
        lastWhite = -1;
      }
    }
    return new Result(bottom - top + 1, gap, (double) whites / (bottom - top + 1));
  }
}
