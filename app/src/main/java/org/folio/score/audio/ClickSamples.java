package org.folio.score.audio;

import android.content.Context;
import java.io.*;
import java.nio.*;

/** CC0 samples by Ludwig Peter Müller; immutable predecoded PCM, no allocation per beat. */
public final class ClickSamples {
  public static final String[] NAMES = {"木块", "鼓棒", "石英"};
  private final short[][][] samples = new short[3][2][];
  private final short[][][] playback = new short[3][2][];

  public ClickSamples(Context context) throws IOException {
    String[] files = {"wood", "stick", "quartz"};
    for (int sound = 0; sound < 3; sound++)
      for (int beat = 0; beat < 2; beat++) {
        try (InputStream in =
                context
                    .getAssets()
                    .open("metronome/" + files[sound] + (beat == 0 ? "_hi.pcm" : "_lo.pcm"));
            ByteArrayOutputStream out = new ByteArrayOutputStream()) {
          byte[] buffer = new byte[4096];
          int count;
          while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
          byte[] bytes = out.toByteArray();
          short[] data = new short[bytes.length / 2];
          ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(data);
          samples[sound][beat] = data;
          short[] boosted = new short[data.length];
          for (int i = 0; i < data.length; i++) boosted[i] = ClickGain.boost(data[i]);
          playback[sound][beat] = boosted;
        }
      }
  }

  public short[] playback(int sound, boolean accent) {
    return playback[Math.max(0, Math.min(2, sound))][accent ? 0 : 1];
  }

  public short[] get(int sound, boolean accent) {
    return samples[Math.max(0, Math.min(2, sound))][accent ? 0 : 1];
  }
}
