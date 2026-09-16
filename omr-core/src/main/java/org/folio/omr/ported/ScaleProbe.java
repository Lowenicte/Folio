// SPDX-License-Identifier: AGPL-3.0-or-later
// Adapted from Audiveris 5.11.0 ScaleBuilder.HistoKeeper (Copyright Audiveris 2026).
// Folio 2026-09-15: direct raster runs; no Sheet, beams, secondary scale or user dialogs.
package org.folio.omr.ported;

import java.util.List;

public final class ScaleProbe {
  public static final class Scale {
    private final int interline, lineThickness;

    public Scale(int interline, int lineThickness) {
      this.interline = interline;
      this.lineThickness = lineThickness;
    }

    public int interline() {
      return interline;
    }

    public int lineThickness() {
      return lineThickness;
    }
  }

  public static Scale estimate(Raster binary) {
    int maxBlack = Math.max(1, (int) Math.rint(binary.height() * .08));
    int maxWhite = Math.max(1, (int) Math.rint(binary.height() * .25));
    IntegerFunction blacks = new IntegerFunction(0, maxBlack);
    IntegerFunction combos = new IntegerFunction(0, maxBlack + maxWhite);
    for (int x = 0; x < binary.width(); x++) {
      Raster.checkCancelled();
      int previousEnd = 0, previousBlack = 0;
      for (int y = 0; y < binary.height(); ) {
        if (!binary.ink(x, y)) {
          y++;
          continue;
        }
        int start = y;
        while (y < binary.height() && binary.ink(x, y)) y++;
        int black = y - start, white = start - previousEnd;
        if (black <= maxBlack) blacks.addValue(black, 1);
        if (white > 0 && white <= maxWhite && previousBlack != 0) {
          if (previousBlack + white <= combos.getXMax()) combos.addValue(previousBlack + white, 1);
          if (white + black <= combos.getXMax()) combos.addValue(white + black, 1);
        }
        previousBlack = black;
        previousEnd = y;
      }
    }
    List<Range> interlines = peaks(combos), lines = peaks(blacks);
    if (interlines.isEmpty() || lines.isEmpty()) throw new IllegalArgumentException("没有可靠的谱线尺度");
    int interline = interlines.get(0).main;
    int thickness =
        lines.stream().filter(p -> p.main < interline * .5).mapToInt(p -> p.main).min().orElse(1);
    if (interline < 4 || interline > 100)
      throw new IllegalArgumentException("谱线间距超出实验范围: " + interline);
    return new Scale(interline, thickness);
  }

  private static List<Range> peaks(IntegerFunction function) {
    int area = function.getArea();
    return new HiLoPeakFinder("scale", function).findPeaks(1, (int) Math.rint(area * .025), .03);
  }
}
