package org.folio.score.audio;

/** Immutable source-time map shared by the audio mixer and visual cursor. */
public interface PulseClock {
  double beatAt(double milliseconds);

  double timeAt(double beat);
}
