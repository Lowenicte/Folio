package org.folio.score.audio;

import android.content.Context;
import android.media.*;
import android.os.*;
import java.io.File;
import java.util.concurrent.*;

/** Main-thread controls; all audible sources share PcmEngine's one output and frame clock. */
public final class PracticeTransport {
  public interface Listener {
    void changed();

    void error(String message);
  }

  public final Metronome metronome;
  private final Context context;
  private final AudioManager manager;
  private AudioFocusRequest focus;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService decoder = Executors.newSingleThreadExecutor();
  private final PcmEngine engine;
  private PcmAudio audio;
  private File audioFile;
  private boolean playing, loading, clickEnabled, loop, audioEnabled = true, playAfterLoad;
  private volatile boolean closed;
  private volatile int loadGeneration;
  private long audioPosition, metroPosition;
  private boolean cursorEnabled;

  public void cursorEnabled(boolean enabled) {
    cursorEnabled = enabled;
    if (!enabled && playing && !clickEnabled && !audioPlaying()) pause();
  }

  public boolean cursorEnabled() {
    return cursorEnabled;
  }

  public Listener listener;
  public int countInBars;
  private long loopStartMs, loopEndMs;
  private float speed = 1f, musicVolume = 1f;

  public long loopStart() {
    return loopStartMs;
  }

  public long loopEnd() {
    return loopEndMs;
  }

  public float speed() {
    return speed;
  }

  public float musicVolume() {
    return musicVolume;
  }

  public void musicVolume(float value) {
    musicVolume = Math.max(0, Math.min(1, value));
    engine.musicVolume(musicVolume);
  }

  public void speed(float value) {
    boolean restart = playing;
    pause();
    speed = Math.max(.5f, Math.min(1.5f, value));
    if (restart) play();
    notifyChanged();
  }

  public void loopRange(long a, long b) {
    boolean restart = playing;
    pause();
    loopStartMs = Math.max(0, a);
    loopEndMs = Math.max(0, b);
    if (restart) play();
    notifyChanged();
  }

  public PracticeTransport(Context context) {
    this.context = context.getApplicationContext();
    metronome = new Metronome(context);
    manager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
    engine = new PcmEngine(context, metronome);
    engine.completed =
        () -> {
          pause();
          seek(0);
        };
    engine.error =
        message -> {
          pause();
          if (listener != null) listener.error(message);
        };
  }

  public boolean counting() {
    return playing && engine.counting();
  }

  public boolean playing() {
    return playing;
  }

  public boolean hasAudio() {
    return audioFile != null;
  }

  public boolean loading() {
    return loading;
  }

  public boolean audioQueued() {
    return playAfterLoad;
  }

  public boolean clicks() {
    return clickEnabled;
  }

  public boolean looping() {
    return loop;
  }

  public long duration() {
    return audio == null ? 0 : audio.durationMs();
  }

  public boolean audioPlaying() {
    return playing && audioEnabled && audio != null;
  }

  public long audioPosition() {
    return audioPlaying() ? engine.positionMs() : audioPosition;
  }

  public long position() {
    return playing
        ? engine.positionMs()
        : audioEnabled && audio != null ? audioPosition : metroPosition;
  }

  public void load(File file) {
    pause();
    int token = ++loadGeneration;
    if (audio != null) audio.close();
    audio = null;
    audioFile = file;
    audioPosition = 0;
    loading = true;
    notifyChanged();
    decoder.execute(
        () -> {
          try {
            PcmAudio result =
                PcmAudio.prepare(
                    context,
                    file,
                    () ->
                        closed
                            || token != loadGeneration
                            || Thread.currentThread().isInterrupted());
            main.post(
                () -> {
                  if (closed || token != loadGeneration) {
                    result.close();
                    return;
                  }
                  audio = result;
                  loading = false;
                  boolean requested = playAfterLoad;
                  playAfterLoad = false;
                  notifyChanged();
                  if (requested) toggleAudio();
                });
          } catch (Exception e) {
            org.folio.score.diagnostics.Diagnostics.failure("PracticeTransport", e);
            main.post(
                () -> {
                  if (closed || token != loadGeneration) return;
                  loading = false;
                  playAfterLoad = false;
                  audioFile = null;
                  notifyChanged();
                  if (listener != null)
                    listener.error(
                        "伴奏准备失败：" + (e.getMessage() == null ? "不支持此音频" : e.getMessage()));
                });
          }
        });
  }

  /** Takes ownership of a successfully decoded binding; avoids decoding it again after import. */
  public void loadPrepared(File file, PcmAudio prepared) {
    if (closed) {
      prepared.close();
      return;
    }
    pause();
    loadGeneration++;
    if (audio != null) audio.close();
    audio = prepared;
    audioFile = file;
    audioPosition = metroPosition = 0;
    loading = false;
    notifyChanged();
  }

  public void clicks(boolean enabled) {
    clickEnabled = enabled;
    engine.clicks(enabled);
    metronome.active(playing && enabled);
    if (!enabled && playing && !audioPlaying() && !cursorEnabled) pause();
    notifyChanged();
  }

  public void toggleMetronome() {
    if (metronome.running()) clicks(false);
    else startMetronome();
  }

  public void startMetronome() {
    if (!audioPlaying()) audioEnabled = false;
    clicks(true);
    play();
  }

  public void toggleAudio() {
    if (audioFile == null) {
      if (listener != null) listener.error("请先选择伴奏文件");
      return;
    }
    if (loading) {
      playAfterLoad = !playAfterLoad;
      notifyChanged();
      return;
    }
    boolean wasAudio = audioPlaying(), keepClicks = playing && (clickEnabled || cursorEnabled);
    pause();
    audioEnabled = !wasAudio;
    if (cursorEnabled) audioPosition = metroPosition;
    if (audioEnabled || keepClicks) play();
  }

  public void loop(boolean enabled) {
    if (loop == enabled) return;
    boolean restart = audioPlaying();
    if (restart) pause();
    loop = enabled;
    if (restart) play();
    notifyChanged();
  }

  public void toggle() {
    if (playing || playAfterLoad) pause();
    else play();
  }

  public void play() {
    if (closed || playing) return;
    if (audioEnabled && loading) {
      playAfterLoad = true;
      notifyChanged();
      return;
    }
    if (audio == null) audioEnabled = false;
    if (!audioEnabled && !clickEnabled && !cursorEnabled) {
      if (listener != null) listener.error("请开启节拍输出、光标、自动翻页或伴奏");
      return;
    }
    focus =
        new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setOnAudioFocusChangeListener(
                change -> {
                  if (change < 0) pause();
                },
                main)
            .build();
    if (manager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
      if (listener != null) listener.error("其他应用正在独占音频，请稍后重试");
      return;
    }
    if (audioEnabled && audioPosition >= duration()) audioPosition = 0;
    playing = true;
    metronome.active(clickEnabled);
    startEngine(audioEnabled && audioPosition == 0 ? countInBars : 0);
    notifyChanged();
  }

  private void startEngine(int countIn) {
    engine.start(
        audioEnabled ? audio : null,
        audioEnabled ? audioPosition : metroPosition,
        clickEnabled,
        audioEnabled && loop,
        audioEnabled ? loopStartMs : 0,
        audioEnabled ? loopEndMs : 0,
        countIn,
        audioEnabled ? speed : 1f,
        musicVolume);
  }

  /** Jump the score clock while keeping audio focus and the current click output settings. */
  public void jumpScore(long ms, boolean audioAligned) {
    if (!playing) return;
    boolean keepAudio = audioAligned && audioPlaying() && ms >= 0 && ms < duration();
    if (keepAudio && loop) {
      long end = loopEndMs > loopStartMs && loopEndMs <= duration() ? loopEndMs : duration();
      long start = loopStartMs < end ? loopStartMs : 0;
      keepAudio = ms >= start && ms < end;
    }
    if (audioPlaying() && !keepAudio) audioPosition = engine.positionMs();
    audioEnabled = keepAudio;
    metroPosition = Math.max(0, ms);
    if (keepAudio) audioPosition = metroPosition;
    startEngine(0);
    notifyChanged();
  }

  public void pause() {
    playAfterLoad = false;
    if (playing) {
      long position = engine.stop();
      if (audioEnabled) audioPosition = position;
      metroPosition = position;
      playing = false;
    }
    metronome.active(false);
    if (focus != null) {
      manager.abandonAudioFocusRequest(focus);
      focus = null;
    }
    notifyChanged();
  }

  public void seek(long ms) {
    boolean restart = playing;
    pause();
    ms = Math.max(0, ms);
    if (audioEnabled && audio != null) ms = Math.min(ms, duration());
    audioPosition = metroPosition = ms;
    if (restart) play();
    else notifyChanged();
  }

  /** Reset playback and metrical phase, preserving BPM, beat count, loop and first-beat offset. */
  public void rewind() {
    pause();
    audioPosition = metroPosition = 0;
    notifyChanged();
  }

  public void close() {
    if (closed) return;
    closed = true;
    loadGeneration++;
    listener = null;
    pause();
    metronome.listener = null;
    engine.close();
    decoder.shutdownNow();
    if (audio != null) audio.close();
    audio = null;
    audioFile = null;
  }

  private void notifyChanged() {
    if (listener != null) listener.changed();
  }
}
