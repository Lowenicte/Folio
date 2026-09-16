package org.folio.score.audio;

import android.content.Context;

/** Metronome settings shared by the transport and its single PCM output. */
public final class Metronome {
  public volatile PulseClock pulseClock;

  public interface BeatListener {
    void onBeat(int beat);
  }

  public volatile int bpm = 80, beats = 4, offsetMs = 0, sound = 0;
  public volatile float volume = .8f;
  public volatile boolean audible = true, visual = true, accent = true;
  public volatile int subdivision = 1;
  public volatile BeatListener listener;
  private volatile boolean active;

  public Metronome(Context context) {}

  public boolean running() {
    return active;
  }

  void active(boolean value) {
    active = value;
  }
}
