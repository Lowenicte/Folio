package org.folio.score;

import static org.junit.Assert.*;

import org.folio.score.structure.*;
import org.junit.Test;

public class StructureCorrectionTest {
  private ScoreStructure row() {
    var s = new ScoreStructure();
    s.measures.add(new ScoreStructure.Measure(0, 7, .25f, .2f, .5f, .4f));
    s.measures.add(new ScoreStructure.Measure(0, 7, .5f, .2f, .75f, .4f));
    s.measures.get(0).bpm = 96;
    s.measures.get(0).quarters = 3;
    s.reviewed = true;
    s.path = "1-2,1";
    return s;
  }

  @Test
  public void insertAtBothRowEdgesPreservesExistingTimingAndBoundaries() {
    var s = row();
    var original = s.measures.get(0);
    StructureEdits.insert(s, StructureEdits.gapAt(s, 0, .1f, .3f), 1);
    StructureEdits.insert(s, StructureEdits.gapAt(s, 0, .95f, .3f), 2);
    assertEquals(5, s.measures.size());
    assertEquals(.1, s.measures.get(0).left, .00001);
    assertEquals(.95, s.measures.get(4).right, .00001);
    assertSame(original, s.measures.get(1));
    assertEquals(96, original.bpm);
    assertEquals(3, original.quarters, 0);
    assertEquals(.25, original.left, .00001);
    assertEquals(.5, original.right, .00001);
    for (var m : s.measures) assertEquals(7, m.system);
    assertFalse(s.reviewed);
    assertEquals("", s.path);
  }

  @Test
  public void expandEdgeOfCrossPageRegionDoesNotDetachContinuation() {
    var s = row();
    var m = s.measures.get(1);
    m.continuations.add(new ScoreStructure.Region(1, 2, .2f, .1f, .6f, .3f));
    StructureEdits.extend(s, StructureEdits.gapAt(s, 1, .85f, .2f));
    assertEquals(2, s.measures.size());
    assertEquals(.85, m.continuations.get(0).right, .00001);
    assertEquals(.75, m.right, .00001);
    StructureEdits.extend(s, StructureEdits.gapAt(s, 0, .05f, .3f));
    assertEquals(.05, s.measures.get(0).left, .00001);
  }

  @Test
  public void gapHitTestingRespectsPageRowAndExistingMeasures() {
    var s = row();
    assertNull(StructureEdits.gapAt(s, 0, .4f, .3f));
    assertNull(StructureEdits.gapAt(s, 0, .1f, .5f));
    assertNull(StructureEdits.gapAt(s, 1, .1f, .3f));
    assertNull(StructureEdits.gapAt(s, 0, Float.NaN, .3f));
    assertNull(StructureEdits.gapAt(s, 0, 1.1f, .3f));
    s.measures.get(1).left = .6f;
    var gap = StructureEdits.gapAt(s, 0, .55f, .3f);
    assertFalse(gap.atRowEdge());
    assertThrows(IllegalArgumentException.class, () -> StructureEdits.extend(s, gap));
    StructureEdits.insert(s, gap, 1);
    assertEquals(.5, s.measures.get(1).left, .00001);
    assertEquals(.6, s.measures.get(1).right, .00001);
  }

  @Test
  public void invalidBulkInsertDoesNotPartiallyChangeLayout() {
    var s = row();
    var gap = StructureEdits.gapAt(s, 0, .24f, .3f);
    assertThrows(IllegalArgumentException.class, () -> StructureEdits.insert(s, gap, 32));
    assertThrows(IllegalArgumentException.class, () -> StructureEdits.insert(s, gap, 0));
    assertEquals(2, s.measures.size());
    assertTrue(s.reviewed);
  }

  @Test
  public void multiRestUsesBarLengthTempoRepeatsAndPageLeadWithoutCreatingTinyBoxes() {
    var s = row();
    s.path = "1-2,1";
    var rest = s.measures.get(0);
    rest.restMeasures = 64;
    rest.quarters = 3; // 3/4 at quarter = 60, 64 bars = 192 seconds.
    rest.bpm = 60;
    s.measures.get(1).page = 1;
    var t = new MeasureTimeline(s);
    assertEquals(2, s.measures.size());
    assertEquals(192, s.duration(rest), 0);
    assertEquals(192000, t.timeFor(1, 120, 0, 1));
    assertEquals(0, t.displayRegion(s, 190999, 120, 0, 1, 1).page);
    assertEquals(1, t.displayRegion(s, 191000, 120, 0, 1, 1).page);
    assertEquals(1, s.restProgress(rest, 0));
    assertEquals(33, s.restProgress(rest, .5));
    assertEquals(64, s.restProgress(rest, 1));
    assertEquals(0, t.at(196000, 120, 0, 1).measure());
    assertEquals(128000, t.timeFor(1, 120, 0, 1.5));
    assertEquals(128, t.clock(120, 0, 1.5).beatAt(128000), .0001);
  }

  @Test
  public void multiRestNumbersAdvanceByBarCountAndPreserveExistingRoutes() {
    var s = row();
    var rest = s.measures.get(1);
    rest.restMeasures = 16;
    rest.continuations.add(new ScoreStructure.Region(1, 0, .1f, .2f, .5f, .4f));
    s.measures.add(new ScoreStructure.Measure(1, 0, .5f, .2f, .75f, .4f));
    int[] starts = s.measureStarts();
    assertArrayEquals(new int[] {1, 2, 18, 19}, starts);
    s.path = "1-3,2";
    assertEquals("1-18,2", PlaybackOrder.toMeasureNumbers(s.path, starts));
    assertEquals(s.path, PlaybackOrder.fromMeasureNumbers("1-18,2", starts));
    assertArrayEquals(new int[] {0, 1, 2, 1}, s.order());
    assertThrows(
        IllegalArgumentException.class, () -> PlaybackOrder.fromMeasureNumbers("3", starts));
    assertThrows(
        IllegalArgumentException.class, () -> PlaybackOrder.fromMeasureNumbers("19", starts));
  }

  @Test
  public void deletionRetainsIncomingRestCount() {
    var s = row();
    s.measures.get(1).restMeasures = 32;
    s.delete(0);
    assertEquals(32, s.measures.get(0).restMeasures);
    assertEquals(128, s.duration(s.measures.get(0)), 0);
  }
}
