package org.folio.score.audio;

/** Mixes the click into accompaniment frames before they enter the ONE output track. */
public final class PcmMixer {
  public interface BeatSink {
    void beat(int frameOffset, int beat);
  }

  private final short[][][] samples = new short[3][2][];
  private final int rate;

  public PcmMixer(ClickSamples source, int rate) {
    this.rate = rate;
    for (int sound = 0; sound < 3; sound++)
      for (int accent = 0; accent < 2; accent++) {
        short[] original = source.playback(sound, accent == 0);
        if (rate == 48000) samples[sound][accent] = original;
        else {
          short[] converted =
              new short[Math.max(1, (int) Math.round(original.length * rate / 48000.0))];
          for (int i = 0; i < converted.length; i++) {
            double at = i * 48000.0 / rate;
            int left = Math.min(original.length - 1, (int) at),
                right = Math.min(original.length - 1, left + 1);
            converted[i] =
                (short)
                    Math.round(original[left] + (original[right] - original[left]) * (at - left));
          }
          samples[sound][accent] = converted;
        }
      }
  }

  public void mix(
      short[] stereo,
      int offset,
      int count,
      long mediaFrame,
      boolean enabled,
      Metronome settings,
      BeatSink sink) {
    if (!enabled) return;
    int bpm = Math.max(20, Math.min(300, settings.bpm));
    int beats = Math.max(1, settings.beats), sound = Math.max(0, Math.min(2, settings.sound));
    int subdivision = Math.max(1, Math.min(4, settings.subdivision));
    bpm *= subdivision;
    int offsetMs = settings.offsetMs;
    float volume = Math.max(0, Math.min(1, settings.volume));
    PulseClock clock = settings.pulseClock;
    for (int i = 0; i < count; i++) {
      long frame = mediaFrame + i;
      long beat =
          clock == null
              ? BeatGrid.beat(frame, rate, bpm, offsetMs)
              : (long) Math.floor(clock.beatAt(frame * 1000.0 / rate) * subdivision + 1e-9);
      if (beat < 0) continue;
      long age =
          frame
              - (clock == null
                  ? BeatGrid.start(beat, rate, bpm, offsetMs)
                  : (long)
                      Math.ceil(clock.timeAt(beat / (double) subdivision) * rate / 1000 - 1e-7));
      int index = (int) Math.floorMod(beat / subdivision, beats);
      if (age == 0 && beat % subdivision == 0 && sink != null) sink.beat(i, index);
      short[] click =
          samples[sound][index == 0 && beat % subdivision == 0 && settings.accent ? 0 : 1];
      if (age < 0 || age >= click.length) continue;
      int value =
          settings.audible
              ? Math.round(click[(int) age] * volume * (beat % subdivision == 0 ? 1f : .55f))
              : 0;
      if (value == 0) continue;
      int sample = (offset + i) * 2;
      stereo[sample] = combine(stereo[sample], value);
      stereo[sample + 1] = combine(stereo[sample + 1], value);
    }
  }

  public static short combine(int music, int click) {
    int value = music + click;
    double magnitude = Math.abs(value);
    if (magnitude > 30000) magnitude = 30000 + 2767 * (1 - Math.exp(-(magnitude - 30000) / 2767));
    return (short) Math.copySign(Math.round(magnitude), value);
  }
}
