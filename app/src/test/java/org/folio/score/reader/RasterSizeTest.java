package org.folio.score.reader;

import static org.junit.Assert.*;

import org.junit.Test;

public class RasterSizeTest {
  @Test
  public void fixesReportedSpringShadowRoundingOverflow() {
    assertEquals(8_000_577L, 2379L * 3363);
    RasterSize size = RasterSize.limit(2379, 3363, 8_000_000);
    assertTrue((long) size.width() * size.height() <= 8_000_000);
    assertTrue(size.width() >= 2378 && size.height() >= 3362);
  }

  @Test
  public void retainsPreviouslyValidDimensionsExactly() {
    assertEquals(new RasterSize(2379, 3361), RasterSize.limit(2379, 3361, 8_000_000));
    assertEquals(new RasterSize(1600, 2256), RasterSize.limit(1600, 2256, 3_609_600));
    assertEquals(new RasterSize(2000, 4000), RasterSize.limit(2000, 4000, 8_000_000));
  }

  @Test
  public void alwaysBoundsBothOrientationsAndExtremeAspectRatios() {
    int[] dimensions = {1, 2, 595, 596, 841, 842, 1595, 1600, 2379, 2400, 3363, Integer.MAX_VALUE};
    int[] budgets = {1, 17, 256000, 3600000, 8000000, 10000000, Integer.MAX_VALUE};
    for (int width : dimensions)
      for (int height : dimensions)
        for (int budget : budgets) {
          RasterSize size = RasterSize.limit(width, height, budget);
          assertTrue(size.width() >= 1 && size.height() >= 1);
          assertTrue(size.width() <= width && size.height() <= height);
          assertTrue((long) size.width() * size.height() <= budget);
        }
  }

  @Test
  public void rejectsInvalidBudgetsBeforeBitmapAllocation() {
    assertThrows(IllegalArgumentException.class, () -> RasterSize.limit(100, 100, 0));
    assertThrows(IllegalArgumentException.class, () -> RasterSize.limit(0, 100, 100));
  }
}
