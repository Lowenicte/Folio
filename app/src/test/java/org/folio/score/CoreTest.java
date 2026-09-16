package org.folio.score;

import static org.junit.Assert.*;

import java.io.*;
import java.util.*;
import org.folio.score.importer.*;
import org.folio.score.reader.PageTurnController;
import org.junit.Test;

public class CoreTest {
  @Test
  public void beatGridDoesNotDriftAndSeekDoesNotInventAnImmediateBeat() {
    for (int rate : new int[] {22050, 44100, 48000, 96000}) {
      for (int bpm : new int[] {20, 80, 137, 299}) {
        for (int offset : new int[] {-275, 0, 1500}) {
          for (long n : new long[] {1, 2, 13, 10000, 100000}) {
            long frame = org.folio.score.audio.BeatGrid.start(n, rate, bpm, offset);
            assertEquals(n, org.folio.score.audio.BeatGrid.beat(frame, rate, bpm, offset));
            assertEquals(n - 1, org.folio.score.audio.BeatGrid.beat(frame - 1, rate, bpm, offset));
            double ideal = Math.round(offset * (double) rate / 1000) + n * 60.0 * rate / bpm;
            assertTrue(frame >= ideal - .001 && frame - ideal < 1.001);
          }
        }
      }
    }
    assertEquals(-1, org.folio.score.audio.BeatGrid.beat(0, 48000, 120, 500));
    assertEquals(24000, org.folio.score.audio.BeatGrid.start(0, 48000, 120, 500));
  }

  @Test
  public void combinedPcmHasHeadroomAndNeverWrapsSign() {
    assertEquals(3000, org.folio.score.audio.PcmMixer.combine(1000, 2000));
    assertEquals(0, org.folio.score.audio.PcmMixer.combine(-1000, 1000));
    int peak = org.folio.score.audio.PcmMixer.combine(32767, 32767);
    assertTrue(peak > 30000 && peak <= 32767);
    assertEquals(-peak, org.folio.score.audio.PcmMixer.combine(-32767, -32767));
  }

  @Test
  public void boostedClicksRemainMonotonicSymmetricAndWithinPcmRange() {
    int previous = 0;
    for (int sample = 0; sample <= 32767; sample++) {
      int actual = org.folio.score.audio.ClickGain.boost((short) sample);
      assertTrue(actual >= previous);
      assertTrue(actual < 32113);
      assertEquals(-actual, org.folio.score.audio.ClickGain.boost((short) -sample));
      previous = actual;
    }
    assertEquals(1450, org.folio.score.audio.ClickGain.boost((short) 1000));
    assertTrue(org.folio.score.audio.ClickGain.boost(Short.MIN_VALUE) > Short.MIN_VALUE);
  }

  @Test
  public void halfPageTransitionsPreserveBoundariesAndModeSwitch() {
    PageTurnController c = new PageTurnController(3, 0, true);
    assertFalse(c.turn(PageTurnController.Command.PREVIOUS));
    for (int i = 1; i < 5; i++) {
      assertTrue(c.turn(PageTurnController.Command.NEXT));
      assertEquals(i, c.position());
      assertEquals(i / 2, c.page());
      assertEquals((i + 1) / 2, c.upperPage());
      assertEquals(i / 2, c.lowerPage());
    }
    assertFalse(c.turn(PageTurnController.Command.NEXT));
    c.half(false);
    assertEquals(4, c.position());
    assertFalse(c.lower());
    c.turn(PageTurnController.Command.PREVIOUS);
    assertEquals(2, c.position());
    c.half(true);
    assertEquals(2, c.position());
    c.turn(PageTurnController.Command.PREVIOUS);
    assertEquals(1, c.position());
    assertTrue(c.lower());
  }

  @Test
  public void restoredOutOfRangePositionsAndSinglePageAreClamped() {
    PageTurnController c = new PageTurnController(1, 900, false);
    assertEquals(0, c.position());
    assertFalse(c.turn(PageTurnController.Command.NEXT));
    c.half(true);
    assertFalse(c.turn(PageTurnController.Command.NEXT));
    assertEquals(0, c.position());
    c.jump(-10);
    assertEquals(0, c.position());
  }

  @Test
  public void imageOrderIsNumericWithinNestedPaths() {
    List<String> names =
        new ArrayList<>(
            List.of(
                "suite/page10.jpg",
                "suite/page2.jpg",
                "suite/page1.jpg",
                "suite/page99999999999999999999999999.jpg"));
    names.sort(new NaturalOrder());
    assertEquals("suite/page2.jpg", names.get(1));
    assertEquals("suite/page10.jpg", names.get(2));
  }

  @Test
  public void tempoOnlyAcceptsExplicitPlausibleMarkings() {
    assertEquals(96, TempoParser.parse("Andante  ♩ = 96"));
    assertEquals(120, TempoParser.parse("120 bpm"));
    assertEquals(72, TempoParser.parse("Tempo: 72"));
    assertEquals(0, TempoParser.parse("Op. 96 No. 2"));
    assertEquals(0, TempoParser.parse("Copyright 2026"));
    assertEquals(0, TempoParser.parse("BPM 400"));
    assertEquals(96, TempoParser.parse("♩ ＝ ９６"));
    assertEquals(72, TempoParser.parse("♩. = 72"));
    assertEquals(0, TempoParser.parse("Tempo 80\nTempo 120"));
    assertEquals(0, TempoParser.parse("Allegro"));
    assertEquals(96, TempoParser.parse(TempoParser.repairPdfText("T\ne\nm\np\no\n=\n9\n6 · 4/4")));
    assertEquals("Tempo 80\nAllegro", TempoParser.repairPdfText("Tempo 80\nAllegro"));
  }

  @Test
  public void unsafeZipPathsCannotEscapeStaging() throws Exception {
    File root = new File(System.getProperty("java.io.tmpdir"), "folio-test");
    for (String path : List.of("../outside", "/root", "a/../../outside", "a\\evil")) {
      try {
        SafeFiles.child(root, path);
        fail(path);
      } catch (IOException expected) {
      }
    }
    assertTrue(SafeFiles.child(root, "suite/page01.jpg").getPath().contains("suite"));
  }

  @Test
  public void byteLimitsApplyToActualDecompressedBytes() throws Exception {
    try {
      SafeFiles.copy(new ByteArrayInputStream(new byte[1025]), new ByteArrayOutputStream(), 1024);
      fail();
    } catch (IOException expected) {
    }
    assertEquals(
        1024,
        SafeFiles.copy(
            new ByteArrayInputStream(new byte[1024]), new ByteArrayOutputStream(), 1024));
  }
}
