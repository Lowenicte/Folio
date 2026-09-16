package org.folio.score;

import static org.junit.Assert.*;

import java.util.*;
import java.util.concurrent.CancellationException;
import org.folio.score.structure.*;
import org.junit.Test;

public class StructureTest {
  static final int W = 1000, H = 1400;

  static int[] fixture(double slope, boolean piano) {
    int[] p = new int[W * H];
    Arrays.fill(p, 0xffffffff);
    for (int base : new int[] {180, 650}) {
      for (int staff = 0; staff < (piano ? 2 : 1); staff++) {
        int top = base + staff * 100;
        for (int line = 0; line < 5; line++)
          for (int x = 80; x <= 920; x++) dot(p, x, top + line * 10, slope);
        for (int x : new int[] {80, 360, 640, 914, 920})
          for (int y = top; y <= top + 40; y++) dot(p, x, y, slope);
        for (int x : new int[] {160, 210, 460, 750})
          for (int y = top + 10; y <= top + 38; y++) dot(p, x, y, slope);
      }
    }
    return p;
  }

  static void dot(int[] p, int x, int y, double slope) {
    int shifted = y + (int) Math.round(slope * (x - W / 2.0));
    p[shifted * W + x] = 0xff111111;
  }

  @Test
  public void pianoSystemsCollapseTwoStavesAndDoubleBars() {
    var rows = LayoutDetector.detect(fixture(0, true), W, H, 2, () -> false);
    assertEquals(2, rows.size());
    for (var row : rows) {
      assertEquals(4, row.divisions().length);
      assertEquals(.36, row.divisions()[1], .004);
      assertEquals(.64, row.divisions()[2], .004);
      assertTrue(row.bottom() - row.top() > .1);
    }
  }

  @Test
  public void deskewRetainsOriginalBounds() {
    var rows = LayoutDetector.detect(fixture(.015, true), W, H, 2, () -> false);
    assertEquals(2, rows.size());
    assertEquals(4, rows.get(0).divisions().length);
    assertTrue(rows.get(0).top() < 180f / H);
    assertTrue(rows.get(0).bottom() > 320f / H);
  }

  @Test
  public void singleStaffAndBlankPage() {
    assertEquals(2, LayoutDetector.detect(fixture(0, false), W, H, 1, () -> false).size());
    int[] white = new int[W * H];
    Arrays.fill(white, -1);
    assertTrue(LayoutDetector.detect(white, W, H, 2, () -> false).isEmpty());
  }

  @Test
  public void cancellationStopsProjection() {
    assertThrows(
        CancellationException.class,
        () -> LayoutDetector.detect(fixture(0, true), W, H, 2, () -> true));
  }

  @Test
  public void routeExpandsRepeatsWithoutChangingPhysicalMeasures() {
    assertArrayEquals(new int[] {0, 1, 2, 0, 1, 3}, PlaybackOrder.parse("1-3,1-2，4", 4));
    assertArrayEquals(new int[] {0, 1}, PlaybackOrder.parse("", 2));
  }

  @Test
  public void routeRejectsBadOrExcessiveInput() {
    for (String s : new String[] {"0", "1-5", "3-1", "1,", "1--2", "1-2,".repeat(10001)})
      assertThrows(IllegalArgumentException.class, () -> PlaybackOrder.parse(s, 4));
  }
}
