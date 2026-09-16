package org.folio.score.audio;

import android.content.Context;
import android.media.*;
import android.os.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** One streaming AudioTrack for music and clicks. Position comes from its playback head. */
final class PcmEngine implements AutoCloseable {
  private final Context context;
  private final Metronome settings;
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private final Handler main = new Handler(Looper.getMainLooper());
  private volatile Playback current;
  private ClickSamples samples;
  Runnable completed;
  Consumer<String> error;

  PcmEngine(Context context, Metronome settings) {
    this.context = context.getApplicationContext();
    this.settings = settings;
  }

  private static final class Mark {
    final long frame;
    final int beat;

    Mark(long frame, int beat) {
      this.frame = frame;
      this.beat = beat;
    }
  }

  private static final class Playback {
    final PcmAudio audio;
    final int rate;
    final long start;
    final boolean loop;
    final PracticeTimeline timeline;
    final float speed;
    volatile float musicVolume;
    final Metronome countSettings;
    volatile boolean stopped, clicks;
    volatile AudioTrack track;
    volatile long written;
    long lastHead, wraps, played;

    Playback(
        PcmAudio audio,
        long ms,
        boolean clicks,
        boolean loop,
        long a,
        long b,
        int bars,
        float speed,
        float volume,
        Metronome settings) {
      this.audio = audio;
      this.clicks = clicks;
      this.loop = loop;
      rate = audio == null ? 48000 : audio.rate;
      start = Math.max(0, Math.round(ms * rate / 1000.0));
      this.speed = speed;
      musicVolume = volume;
      long lead =
          audio == null
              ? 0
              : Math.round(
                  Math.max(0, Math.min(4, bars))
                      * settings.beats
                      * 60.0
                      * rate
                      / Math.max(20, settings.bpm));
      timeline =
          new PracticeTimeline(
              start,
              audio == null ? Long.MAX_VALUE / 4 : audio.frames,
              loop,
              a * rate / 1000,
              b * rate / 1000,
              lead);
      countSettings = new Metronome(null);
      countSettings.bpm = settings.bpm;
      countSettings.beats = settings.beats;
      countSettings.volume = settings.volume;
      countSettings.sound = settings.sound;
      countSettings.audible = settings.audible;
    }

    synchronized long head() {
      if (stopped || track == null) return played;
      try {
        long head = Integer.toUnsignedLong(track.getPlaybackHeadPosition());
        if (head < lastHead && lastHead - head > 0x80000000L) wraps += 0x100000000L;
        lastHead = head;
        played = Math.max(played, Math.min(written, wraps + head));
      } catch (IllegalStateException ignored) {
      }
      return played;
    }

    long positionMs() {
      long frame = timeline.source(head());
      if (audio != null) frame = Math.min(frame, audio.frames);
      return frame * 1000 / rate;
    }
  }

  boolean counting() {
    Playback p = current;
    return p != null && p.timeline.counting(p.head());
  }

  long positionMs() {
    Playback p = current;
    return p == null ? 0 : p.positionMs();
  }

  void start(
      PcmAudio audio,
      long ms,
      boolean clicks,
      boolean loop,
      long a,
      long b,
      int bars,
      float speed,
      float volume) {
    stop();
    Playback p = new Playback(audio, ms, clicks, loop, a, b, bars, speed, volume, settings);
    current = p;
    worker.execute(() -> render(p));
  }

  void musicVolume(float volume) {
    Playback p = current;
    if (p != null) p.musicVolume = volume;
  }

  void clicks(boolean enabled) {
    Playback p = current;
    if (p != null) p.clicks = enabled;
  }

  long stop() {
    Playback p = current;
    if (p == null) return 0;
    long position;
    synchronized (p) {
      position = p.positionMs();
      p.stopped = true;
      if (p.track != null) {
        try {
          p.track.pause();
          p.track.flush();
        } catch (IllegalStateException ignored) {
        }
      }
    }
    current = null;
    return position;
  }

  private void render(Playback p) {
    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
    AudioTrack track = null;
    RandomAccessFile input = null;
    try {
      if (p.stopped) return;
      if (samples == null) samples = new ClickSamples(context);
      PcmMixer mixer = new PcmMixer(samples, p.rate);
      if (p.audio != null) input = new RandomAccessFile(p.audio.file, "r");
      int block = Math.max(80, p.rate / 100);
      int minimum =
          AudioTrack.getMinBufferSize(
              p.rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
      if (minimum <= 0) throw new IOException("设备不支持此采样率");
      track =
          new AudioTrack.Builder()
              .setAudioAttributes(
                  new AudioAttributes.Builder()
                      .setUsage(AudioAttributes.USAGE_MEDIA)
                      .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                      .build())
              .setAudioFormat(
                  new AudioFormat.Builder()
                      .setSampleRate(p.rate)
                      .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                      .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                      .build())
              .setBufferSizeInBytes(Math.max(minimum, block * 4 * 2))
              .setTransferMode(AudioTrack.MODE_STREAM)
              .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
              .build();
      synchronized (p) {
        if (p.stopped) return;
        p.track = track;
      }
      if (p.speed != 1f)
        track.setPlaybackParams(
            new PlaybackParams()
                .setSpeed(p.speed)
                .setPitch(1f)
                .setAudioFallbackMode(PlaybackParams.AUDIO_FALLBACK_MODE_FAIL));
      short[] buffer = new short[block * 2];
      byte[] bytes = new byte[block * 4];
      ArrayDeque<Mark> marks = new ArrayDeque<>();
      boolean started = false;
      long lastProgressAt = SystemClock.elapsedRealtime(), previousHead = 0;
      while (!p.stopped) {
        long head = p.head();
        if (head != previousHead || !started) {
          lastProgressAt = SystemClock.elapsedRealtime();
          previousHead = head;
        }
        if (started && SystemClock.elapsedRealtime() - lastProgressAt > 10000)
          throw new IOException("音频输出没有继续推进");
        while (!marks.isEmpty() && marks.peek().frame <= head) {
          Mark mark = marks.remove();
          main.post(
              () -> {
                if (current == p
                    && !p.stopped
                    && (p.clicks || p.timeline.counting(mark.frame))
                    && settings.listener != null) settings.listener.onBeat(mark.beat);
              });
        }
        long cursor = p.timeline.source(p.written);
        int count = block;
        if (p.audio != null && !p.loop && !p.timeline.counting(p.written))
          count = (int) Math.max(0, Math.min(count, p.audio.frames - cursor));
        if (count == 0) {
          if (head >= p.written) {
            main.post(
                () -> {
                  if (current == p && !p.stopped && completed != null) completed.run();
                });
            break;
          }
          SystemClock.sleep(2);
          continue;
        }
        Arrays.fill(buffer, (short) 0);
        int filled = 0;
        while (filled < count) {
          long output = p.written + filled;
          long sourceFrame = p.timeline.source(output);
          boolean counting = p.timeline.counting(output);
          int segment = p.timeline.segment(output, count - filled);
          if (segment <= 0) break;
          if (p.audio != null && !counting) {
            segment = (int) Math.min(segment, p.audio.frames - sourceFrame);
            long address = PcmAudio.HEADER + sourceFrame * 4;
            if (input.getFilePointer() != address) input.seek(address);
            input.readFully(bytes, 0, segment * 4);
            for (int i = 0; i < segment * 2; i++)
              buffer[filled * 2 + i] =
                  (short)
                      Math.round(
                          (short) ((bytes[i * 2] & 255) | (bytes[i * 2 + 1] << 8)) * p.musicVolume);
          }
          long outputFrame = p.written + filled;
          mixer.mix(
              buffer,
              filled,
              segment,
              counting ? output : sourceFrame,
              counting || p.clicks,
              counting ? p.countSettings : settings,
              (offset, beat) -> marks.add(new Mark(outputFrame + offset, beat)));
          filled += segment;
        }
        int sent = 0;
        while (!p.stopped && sent < count * 2) {
          int n = track.write(buffer, sent, count * 2 - sent, AudioTrack.WRITE_NON_BLOCKING);
          if (n < 0 || n % 2 != 0) throw new IOException("AudioTrack 写入失败：" + n);
          sent += n;
          p.written += n / 2;
          if (n > 0 && !started) {
            synchronized (p) {
              if (!p.stopped) track.play();
            }
            started = true;
          }
          if (n == 0) {
            SystemClock.sleep(2);
            // Do not hold up the UI or lose the stop request while the output queue is full.
            if (SystemClock.elapsedRealtime() - lastProgressAt > 10000)
              throw new IOException("音频输出阻塞");
          }
        }
      }
    } catch (Exception e) {
      main.post(
          () -> {
            if (current == p && !p.stopped && error != null)
              error.accept("音频播放失败：" + e.getMessage());
          });
    } finally {
      synchronized (p) {
        p.head();
        p.track = null;
        if (track != null) {
          try {
            track.pause();
            track.flush();
          } catch (IllegalStateException ignored) {
          }
          track.release();
        }
      }
      if (input != null)
        try {
          input.close();
        } catch (IOException ignored) {
        }
    }
  }

  @Override
  public void close() {
    stop();
    worker.shutdown();
  }
}
