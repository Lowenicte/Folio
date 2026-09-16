package org.folio.score.audio;

/** +45% linear gain with a smooth peak knee, computed once when samples are loaded. */
public final class ClickGain {
  private ClickGain() {}

  public static short boost(short sample) {
    double value = sample / 32768.0 * 1.45;
    double magnitude = Math.abs(value);
    if (magnitude > .8) magnitude = .8 + .18 * (1 - Math.exp(-(magnitude - .8) / .18));
    return (short) Math.copySign(Math.round(magnitude * 32768), value);
  }
}
