package org.folio.score;

import static org.junit.Assert.*;

import java.util.*;
import org.folio.score.input.*;
import org.folio.score.reader.PageTurnController;
import org.junit.Test;

public class InputTest {
  @Test
  public void fragmentedMidiRunningStatusRealtimeAndSysex() {
    List<String> events = new ArrayList<>();
    MidiParser parser = new MidiParser((s, k, v) -> events.add(s + ":" + k + ":" + v));
    byte[] bytes = {
      (byte) 0xB2,
      67,
      (byte) 0xF8,
      127,
      67,
      80,
      67,
      0,
      (byte) 0x90,
      60,
      100,
      60,
      0,
      (byte) 0xF0,
      1,
      2,
      (byte) 0xF7,
      66,
      127,
      (byte) 0xB0,
      66,
      127
    };
    for (byte b : bytes) parser.accept(new byte[] {b}, 0, 1);
    assertEquals(
        List.of("178:67:127", "178:67:80", "178:67:0", "144:60:100", "144:60:0", "176:66:127"),
        events);
    parser.reset();
    parser.accept(new byte[] {67, 127}, 0, 2);
    assertEquals(6, events.size());
  }

  @Test
  public void pedalHysteresisHeldValuesAndZeroVelocityNotes() {
    PressGate gate = new PressGate();
    assertTrue(gate.accept(0xB0, 64, 0, false, 350));
    for (int v : new int[] {127, 80, 64, 50, 41})
      assertFalse(gate.accept(0xB0, v, 100, false, 350));
    assertFalse(gate.accept(0xB0, 39, 120, false, 350));
    assertTrue(gate.accept(0xB0, 90, 160, false, 350));
    gate.reset();
    assertTrue(gate.accept(0x93, 1, 0, false, 350));
    assertFalse(gate.accept(0x93, 0, 100, false, 350));
    assertTrue(gate.accept(0x93, 70, 200, false, 350));
  }

  @Test
  public void doublePressRequiresReleaseAndExpires() {
    PressGate gate = new PressGate();
    assertFalse(gate.accept(0xB0, 127, 0, true, 350));
    assertFalse(gate.accept(0xB0, 127, 200, true, 350));
    assertFalse(gate.accept(0xB0, 0, 210, true, 350));
    assertTrue(gate.accept(0xB0, 127, 300, true, 350));
    gate.accept(0xB0, 0, 400, true, 350);
    assertFalse(gate.accept(0xB0, 127, 700, true, 350));
    gate.accept(0xB0, 0, 800, true, 350);
    assertFalse(gate.accept(0xB0, 127, 1100, true, 350));
    gate.reset();
    assertTrue(gate.accept(0xB0, 127, 1200, false, 350));
  }

  @Test
  public void bindingsMatchMessageTypeAndChannel() {
    MidiBinding pedal = new MidiBinding(false, 67, -1), note = MidiBinding.decode("N:60:3", 66);
    assertTrue(pedal.matches(0xBF, 67));
    assertFalse(pedal.matches(0x90, 67));
    assertTrue(note.matches(0x93, 60));
    assertTrue(note.matches(0x83, 60));
    assertFalse(note.matches(0x92, 60));
    assertEquals("C:66:-1", MidiBinding.decode("bad", 66).encode());
  }

  private void open(CameraGestures.Wink gate, long start) {
    for (long t = start; t <= start + 250; t += 50)
      assertEquals(0, gate.update(.1f, .1f, true, t, 350));
  }

  @Test
  public void deliberateWinkNeedsBaselineHoldAndReopen() {
    var gate = new CameraGestures.Wink();
    open(gate, 0);
    assertEquals(0, gate.update(.1f, .4f, true, 300, 350));
    for (long t = 350; t < 700; t += 50) assertEquals(0, gate.update(.1f, .9f, true, t, 350));
    assertEquals(1, gate.update(.1f, .9f, true, 700, 350));
    for (long t = 750; t < 1600; t += 50) assertEquals(0, gate.update(.1f, .9f, true, t, 350));
    open(gate, 1600);
    for (long t = 1900; t < 2250; t += 50) assertEquals(0, gate.update(.9f, .1f, true, t, 350));
    assertEquals(-1, gate.update(.9f, .1f, true, 2250, 350));
  }

  @Test
  public void naturalBlinkLostFaceAndStaleFramesDoNotTurn() {
    var gate = new CameraGestures.Wink();
    open(gate, 0);
    for (long t = 300; t < 900; t += 50) assertEquals(0, gate.update(.9f, .9f, true, t, 350));
    open(gate, 900);
    gate.update(.9f, .1f, true, 1200, 350);
    gate.update(.9f, .1f, false, 1300, 350);
    for (long t = 1350; t < 1900; t += 50) assertEquals(0, gate.update(.9f, .1f, true, t, 350));
    open(gate, 1900);
    gate.update(.1f, .9f, true, 2200, 350);
    assertEquals(0, gate.update(.1f, .9f, true, 2700, 350));
  }

  @Test
  public void waveNeedsTravelAndCannotRepeatWithoutWithdrawal() {
    var wave = new CameraGestures.Wave();
    assertFalse(wave.update(.2f, .3f, true, 0));
    assertFalse(wave.update(.3f, .3f, true, 100));
    assertFalse(wave.update(.36f, .3f, true, 200));
    assertTrue(wave.update(.5f, .3f, true, 300));
    for (int t = 400; t < 2000; t += 100)
      assertFalse(wave.update(t % 200 == 0 ? .2f : .5f, .3f, true, t));
    wave.update(0, 0, false, 2000);
    wave.update(0, 0, false, 2100);
    wave.update(0, 0, false, 2250);
    wave.update(.6f, .3f, true, 2300);
    wave.update(.5f, .3f, true, 2400);
    wave.update(.44f, .3f, true, 2500);
    assertTrue(wave.update(.3f, .3f, true, 2600));
  }

  @Test
  public void stationaryPalmVerticalMotionAndJumpingTracksDoNotTurn() {
    var wave = new CameraGestures.Wave();
    for (int t = 0; t < 2000; t += 100) assertFalse(wave.update(.5f, .3f, true, t));
    assertFalse(wave.update(.9f, .3f, true, 2100));
    assertFalse(wave.update(.6f, .8f, true, 2200));
  }

  @Test
  public void spreadTurnsRespectOddEvenCountsAndPortraitHalfPreference() {
    for (int pages = 1; pages <= 12; pages++)
      for (boolean slide : new boolean[] {false, true}) {
        var p = new PageTurnController(pages, 0, true);
        p.spread(true, slide);
        int moves = 0;
        while (p.turn(PageTurnController.Command.NEXT)) {
          moves++;
          assertTrue(p.page() < pages);
          assertTrue(p.upperPage() < pages);
          assertFalse(p.mixed());
          assertTrue(moves < pages);
        }
        assertEquals(slide ? Math.max(0, pages - 2) : (pages - 1) / 2, moves);
        while (p.turn(PageTurnController.Command.PREVIOUS)) moves--;
        assertEquals(0, moves);
        assertEquals(0, p.position());
        p.spread(false, slide);
        assertTrue(p.half());
        if (pages > 1) {
          assertTrue(p.turn(PageTurnController.Command.NEXT));
          assertTrue(p.mixed());
        }
      }
  }
}
