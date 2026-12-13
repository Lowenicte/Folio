package org.folio.score;

import static org.junit.Assert.*;

import org.folio.score.structure.*;
import org.junit.Test;

public class StructurePlaybackTest {
  ScoreStructure example() {
    ScoreStructure s = new ScoreStructure();
    s.measures.add(new ScoreStructure.Measure(0, 0, .1f, .2f, .4f, .4f));
    s.measures.add(new ScoreStructure.Measure(1, 0, .1f, .2f, .7f, .4f));
    s.measures.add(new ScoreStructure.Measure(1, 0, .7f, .2f, .9f, .4f));
    return s;
  }

  @Test
  public void mergeAcrossPagesRetainsOneDurationAndProportionalSegments() {
    var s = example();
    s.merge(0, false);
    assertEquals(2, s.measures.size());
    var m = s.measures.get(0);
    assertEquals(4, s.duration(m), 0);
    assertEquals(0, m.regionAt(.2).page);
    assertEquals(1, m.regionAt(.5).page);
    assertEquals(.25, m.fractionIn(m.regionAt(.5), .5), .0001);
    assertEquals(1, m.regionAt(1).page);
    assertFalse(s.reviewed);
  }

  @Test
  public void deleteMovesNextEntranceAndRetainsNextTempoAndPickup() {
    var s = example();
    s.measures.get(1).quarters = 1;
    s.measures.get(1).bpm = 72;
    s.delete(0);
    var next = s.measures.get(0);
    assertEquals(0, next.page);
    assertEquals(.1, next.left, .0001);
    assertEquals(72, next.bpm);
    assertEquals(1, next.quarters, 0);
    assertEquals(1, next.continuations.size());
    s.delete(1);
    assertEquals(1, s.measures.size());
    s.delete(0);
    assertTrue(s.measures.isEmpty());
  }

  @Test
  public void previousMergeAndSameRowProduceOneRegion() {
    var s = example();
    s.merge(1, false);
    assertEquals(2, s.measures.size());
    assertTrue(s.measures.get(1).continuations.isEmpty());
    assertEquals(.9, s.measures.get(1).right, .0001);
  }

  @Test
  public void tempoChangesIntegrateTimeAndRepetitionsResolveScoreTempo() {
    var s = example();
    s.measures.get(1).bpm = 60;
    s.path = "1-3,1-2";
    var t = new MeasureTimeline(s);
    assertEquals(2000, t.timeFor(1, 120, 0, 1));
    assertEquals(6000, t.timeFor(2, 120, 0, 1));
    assertEquals(.5, t.at(4000, 120, 0, 1).fraction(), .00001);
    assertEquals(0, t.at(10000, 120, 0, 1).measure());
    assertEquals(1, t.at(12000, 120, 0, 1).measure());
    assertTrue(t.at(16000, 120, 0, 1).finished());
    var clock = t.clock(120, 0, 1);
    assertEquals(6, clock.beatAt(4000), .00001);
    assertEquals(4000, clock.timeAt(6), .00001);
    assertEquals(10500, clock.timeAt(13), .00001);
  }

  @Test
  public void earlyTurnHandlesCrossPageAndDoesNotReturnToOutgoingPage() {
    var s = example();
    s.merge(0, false);
    var t = new MeasureTimeline(s);
    // Page break at 1/3 of 2 seconds; one beat lead is 500 ms.
    assertEquals(0, t.displayRegion(s, 100, 120, 0, 1, 1).page);
    assertEquals(1, t.displayRegion(s, 200, 120, 0, 1, 1).page);
    assertEquals(1, t.displayRegion(s, 500, 120, 0, 1, 1).page);
    assertEquals(1, t.displayRegion(s, 1000, 120, 0, 1, 1).page);
    assertEquals(0, t.displayRegion(s, 500, 120, 0, 1, 0).page);
    assertEquals(1, t.displayRegion(s, 667, 120, 0, 1, 0).page);
  }

  @Test
  public void manualTurnFindsVisibleContinuationInTheRelevantRepeat() {
    var s = example();
    s.merge(0, false);
    s.path = "1-2,1-2";
    var timeline = new MeasureTimeline(s);
    assertEquals(667, timeline.timeForView(s, r -> r.page == 1, 4000, false, 120, 0, 1));
    assertEquals(4667, timeline.timeForView(s, r -> r.page == 1, 4000, true, 120, 0, 1));
    assertEquals(-1, timeline.timeForView(s, r -> r.page == 2, 4000, true, 120, 0, 1));
  }

  @Test
  public void leadUsesBeatsAcrossTempoBoundaryAndNeverSkipsFirstPage() {
    var s = example();
    s.measures.get(1).bpm = 60;
    var t = new MeasureTimeline(s);
    assertEquals(0, t.displayRegion(s, 1499, 120, 0, 1, 1).page);
    assertEquals(1, t.displayRegion(s, 1500, 120, 0, 1, 1).page);
    s.measures.get(2).page = 2;
    s.measures.get(0).quarters = .125;
    s.measures.get(1).quarters = .125;
    t = new MeasureTimeline(s);
    assertEquals(1, t.displayRegion(s, 0, 120, 0, 1, 8).page);
  }
}
