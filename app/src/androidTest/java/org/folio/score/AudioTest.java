package org.folio.score;

import static org.junit.Assert.*;

import android.app.*;
import android.content.*;
import android.graphics.pdf.PdfDocument;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.TextView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.lang.reflect.*;
import java.nio.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import org.folio.score.audio.*;
import org.folio.score.data.*;
import org.folio.score.importer.SafeFiles;
import org.folio.score.ui.ReaderActivity;
import org.junit.*;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class AudioTest {
  private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
  private final Context context = instrumentation.getTargetContext();
  private final FolioApp app = (FolioApp) context.getApplicationContext();

  private static Object field(Object object, String name) {
    try {
      Field f = object.getClass().getDeclaredField(name);
      f.setAccessible(true);
      return f.get(object);
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }

  private void until(BooleanSupplier condition) throws Exception {
    long end = SystemClock.uptimeMillis() + 10000;
    boolean[] result = new boolean[1];
    do {
      instrumentation.runOnMainSync(() -> result[0] = condition.getAsBoolean());
      if (result[0]) return;
      SystemClock.sleep(20);
    } while (SystemClock.uptimeMillis() < end);
    fail("Timed out waiting for audio/UI state");
  }

  private File wav(int rate, int channels, File directory) throws IOException {
    File file = new File(directory, "test-" + UUID.randomUUID() + ".wav");
    int frames = rate * 3;
    ByteBuffer b = ByteBuffer.allocate(44 + frames * channels * 2).order(ByteOrder.LITTLE_ENDIAN);
    b.put("RIFF".getBytes())
        .putInt(b.capacity() - 8)
        .put("WAVEfmt ".getBytes())
        .putInt(16)
        .putShort((short) 1)
        .putShort((short) channels)
        .putInt(rate)
        .putInt(rate * channels * 2)
        .putShort((short) (channels * 2))
        .putShort((short) 16)
        .put("data".getBytes())
        .putInt(b.capacity() - 44);
    for (int i = 0; i < frames; i++)
      for (int c = 0; c < channels; c++)
        b.putShort((short) (c == 0 ? 0 : i % (rate / 2) < 100 ? 1000 : 0));
    try (OutputStream out = new FileOutputStream(file)) {
      out.write(b.array());
    }
    return file;
  }

  @Test
  public void platformPcmDecoderPreservesFramesAndCacheCanBeReused() throws Exception {
    for (int rate : new int[] {22050, 44100, 48000})
      for (int channels : new int[] {1, 2}) {
        File file = wav(rate, channels, context.getCacheDir());
        try (PcmAudio pcm = PcmAudio.prepare(context, file, () -> false);
            PcmAudio same = PcmAudio.prepare(context, file, () -> false);
            RandomAccessFile data = new RandomAccessFile(pcm.file, "r")) {
          assertEquals(rate, pcm.rate);
          assertEquals(rate * 3L, pcm.frames);
          assertEquals(3000, pcm.durationMs());
          assertEquals(pcm.file, same.file);
          data.seek(PcmAudio.HEADER);
          byte[] first = new byte[4];
          data.readFully(first);
          ByteBuffer frame = ByteBuffer.wrap(first).order(ByteOrder.LITTLE_ENDIAN);
          assertEquals(0, frame.getShort());
          assertEquals(channels == 1 ? 0 : 1000, frame.getShort());
        } finally {
          file.delete();
        }
      }
  }

  @Test
  public void cursorButtonHidesControlsWithLinkedAccompaniment() throws Exception {
    var fixture = new StructureDeviceTest();
    var score = fixture.fixture();
    var directory = app.store.directory(score.id);
    score.audio = wav(48000, 2, directory).getName();
    app.store.save(score);
    var structure = fixture.model();
    structure.reviewed = true;
    java.nio.file.Files.write(
        new File(directory, "structure.json").toPath(),
        structure.json().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    ReaderActivity reader = fixture.open(score);
    try {
      var transport = (PracticeTransport) field(reader, "transport");
      until(() -> !transport.loading());
      instrumentation.runOnMainSync(
          () -> {
            transport.clicks(true);
            assertTrue(transport.cursorEnabled());
            if (!(boolean) field(reader, "chrome")) reader.center();
            ((View) field(reader, "bpmText")).performClick();
            assertTrue(transport.audioPlaying());
            assertTrue(transport.metronome.running());
            assertFalse((boolean) field(reader, "chrome"));
            reader.center();
            ((View) field(reader, "bpmText")).performClick();
            assertFalse(transport.playing());
            assertTrue((boolean) field(reader, "chrome"));
            ((View) field(reader, "audioButton")).performClick();
            assertTrue(transport.audioPlaying());
            assertFalse((boolean) field(reader, "chrome"));
          });
    } finally {
      fixture.close(reader);
      fixture.remove(score);
    }
  }

  @Test
  public void scoreJumpKeepsMappedAudioAndDropsUnmappedAudioWithoutInterruptingClicks()
      throws Exception {
    File file = wav(48000, 2, context.getCacheDir());
    PcmAudio pcm = PcmAudio.prepare(context, file, () -> false);
    var transport = new PracticeTransport(context);
    try {
      instrumentation.runOnMainSync(
          () -> {
            transport.loadPrepared(file, pcm);
            transport.clicks(true);
            transport.countInBars = 2;
            transport.toggleAudio();
            assertTrue(transport.audioPlaying());
            transport.jumpScore(0, true);
            assertTrue(transport.audioPlaying());
            assertFalse(transport.counting());
            transport.jumpScore(1800, true);
            assertTrue(transport.audioPlaying());
            assertTrue(transport.position() >= 1800 && transport.position() < 2200);
            transport.jumpScore(3000, true);
            assertFalse(transport.audioPlaying());
            assertTrue(transport.metronome.running());
            assertTrue(transport.position() >= 3000 && transport.position() < 3400);
            transport.seek(500);
            transport.toggleAudio();
            assertTrue(transport.audioPlaying());
            transport.jumpScore(1000, false);
            assertFalse(transport.audioPlaying());
            assertTrue(transport.playing());
            assertTrue(transport.clicks());
            assertTrue(transport.position() >= 1000 && transport.position() < 1400);
          });
    } finally {
      instrumentation.runOnMainSync(transport::close);
      file.delete();
    }
  }

  @Test
  public void mixedClicksAndMusicUseExactlyTheSameFrameCoordinates() throws Exception {
    ClickSamples samples = new ClickSamples(context);
    Metronome settings = new Metronome(context);
    settings.bpm = 137;
    settings.offsetMs = 275;
    settings.volume = .15f;
    for (int rate : new int[] {44100, 48000}) {
      PcmMixer mixer = new PcmMixer(samples, rate);
      int frames = rate * 3;
      short[] music = new short[frames * 2];
      List<Long> expected = new ArrayList<>();
      for (long beat = 0; ; beat++) {
        long frame = BeatGrid.start(beat, rate, settings.bpm, settings.offsetMs);
        if (frame >= frames) break;
        expected.add(frame);
        music[(int) frame * 2 + 1] = 1000;
      }
      List<Long> actual = new ArrayList<>();
      // Deliberately vary buffer boundaries; the phase must not depend on block size.
      for (int offset = 0; offset < frames; ) {
        int count = Math.min(317, frames - offset), base = offset;
        mixer.mix(
            music, offset, count, offset, true, settings, (i, beat) -> actual.add((long) base + i));
        offset += count;
      }
      assertEquals(expected, actual);
      for (long frame : expected)
        assertEquals(1000, music[(int) frame * 2 + 1] - music[(int) frame * 2]);
      List<Long> afterSeek = new ArrayList<>();
      long start = rate / 3;
      mixer.mix(
          new short[rate * 2],
          0,
          rate,
          start,
          true,
          settings,
          (i, beat) -> afterSeek.add(start + i));
      assertFalse(afterSeek.isEmpty());
      assertTrue(afterSeek.get(0) > start);
      assertEquals(expected.get(1), afterSeek.get(0));
    }
  }

  @Test
  public void compressedAacUsesPlatformCodecAndHasASeekableTimeline() throws Exception {
    File encoded = new File(context.getCacheDir(), "aac-" + UUID.randomUUID() + ".m4a");
    MediaCodec encoder = MediaCodec.createEncoderByType("audio/mp4a-latm");
    MediaMuxer muxer =
        new MediaMuxer(encoded.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
    boolean muxStarted = false;
    try {
      MediaFormat format = MediaFormat.createAudioFormat("audio/mp4a-latm", 44100, 2);
      format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
      format.setInteger(MediaFormat.KEY_BIT_RATE, 128000);
      encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
      encoder.start();
      int sent = 0, track = -1;
      boolean inputEnd = false, outputEnd = false;
      MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
      long deadline = SystemClock.elapsedRealtime() + 15000;
      while (!outputEnd) {
        assertTrue(SystemClock.elapsedRealtime() < deadline);
        if (!inputEnd) {
          int index = encoder.dequeueInputBuffer(10000);
          if (index >= 0) {
            ByteBuffer buffer = encoder.getInputBuffer(index).order(ByteOrder.LITTLE_ENDIAN);
            buffer.clear();
            int count = Math.min(buffer.remaining() / 4, 44100 * 3 - sent);
            for (int i = 0; i < count; i++) {
              short value = (short) (Math.sin((sent + i) * 2 * Math.PI * 440 / 44100) * 2000);
              buffer.putShort(value).putShort(value);
            }
            encoder.queueInputBuffer(
                index,
                0,
                count * 4,
                sent * 1000000L / 44100,
                count == 0 ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
            sent += count;
            inputEnd = count == 0;
          }
        }
        int index = encoder.dequeueOutputBuffer(info, 10000);
        if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
          track = muxer.addTrack(encoder.getOutputFormat());
          muxer.start();
          muxStarted = true;
        } else if (index >= 0) {
          if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
            ByteBuffer b = encoder.getOutputBuffer(index);
            b.position(info.offset).limit(info.offset + info.size);
            muxer.writeSampleData(track, b, info);
          }
          outputEnd = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
          encoder.releaseOutputBuffer(index, false);
        }
      }
    } finally {
      encoder.release();
      if (muxStarted) muxer.stop();
      muxer.release();
    }
    try (PcmAudio pcm = PcmAudio.prepare(context, encoded, () -> false);
        RandomAccessFile f = new RandomAccessFile(pcm.file, "r")) {
      assertEquals(44100, pcm.rate);
      assertTrue(pcm.durationMs() >= 2950 && pcm.durationMs() <= 3100);
      f.seek(PcmAudio.HEADER + 44100 * 4);
      byte[] chunk = new byte[4096];
      f.readFully(chunk);
      boolean nonzero = false;
      for (byte value : chunk) nonzero |= value != 0;
      assertTrue(nonzero);
    } finally {
      encoded.delete();
    }
  }

  private View described(View root, String description) {
    if (description.contentEquals(
        root.getContentDescription() == null ? "" : root.getContentDescription())) return root;
    if (root instanceof ViewGroup group)
      for (int i = 0; i < group.getChildCount(); i++) {
        View result = described(group.getChildAt(i), description);
        if (result != null) return result;
      }
    return null;
  }

  private void bind(ReaderActivity reader, File file) throws Exception {
    Method result =
        ReaderActivity.class.getDeclaredMethod(
            "onActivityResult", int.class, int.class, Intent.class);
    result.setAccessible(true);
    instrumentation.runOnMainSync(
        () -> {
          try {
            result.invoke(reader, 21, Activity.RESULT_OK, new Intent().setData(Uri.fromFile(file)));
          } catch (Exception e) {
            throw new AssertionError(e);
          }
        });
    app.io.submit(() -> {}).get(10, TimeUnit.SECONDS);
    instrumentation.waitForIdleSync();
  }

  @Test
  public void rewindCancelsPlaybackRequestedDuringPreparation() throws Exception {
    File file = wav(44100, 1, context.getCacheDir());
    PracticeTransport[] holder = new PracticeTransport[1];
    CountDownLatch release = new CountDownLatch(1), entered = new CountDownLatch(1);
    instrumentation.runOnMainSync(() -> holder[0] = new PracticeTransport(context));
    PracticeTransport transport = holder[0];
    ((ExecutorService) field(transport, "decoder"))
        .submit(
            () -> {
              entered.countDown();
              try {
                release.await();
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
            });
    assertTrue(entered.await(5, TimeUnit.SECONDS));
    try {
      instrumentation.runOnMainSync(
          () -> {
            transport.load(file);
            transport.toggleAudio();
            assertTrue(transport.audioQueued());
            transport.rewind();
            assertFalse(transport.audioQueued());
          });
      release.countDown();
      until(() -> !transport.loading());
      instrumentation.runOnMainSync(
          () -> {
            assertFalse(transport.playing());
            assertEquals(0, transport.audioPosition());
          });
    } finally {
      release.countDown();
      instrumentation.runOnMainSync(transport::close);
      file.delete();
    }
  }

  @Test
  public void deletingScoreCleansAudioCacheAfterLastReaderCloses() throws Exception {
    for (boolean pinned : new boolean[] {false, true}) {
      Score score = new Score(UUID.randomUUID().toString(), "Audio deletion fixture");
      File directory = app.store.directory(score.id);
      directory.mkdirs();
      File source = wav(44100, 1, directory);
      score.audio = source.getName();
      app.store.save(score);
      PcmAudio first = PcmAudio.prepare(context, source, () -> false);
      PcmAudio second = PcmAudio.prepare(context, source, () -> false);
      File cache = first.file;
      try {
        if (!pinned) {
          first.close();
          second.close();
        }
        new LinkedDirectories(context, app.store).deleteScore(score, false);
        assertNull(app.store.get(score.id));
        assertFalse(directory.exists());
        assertEquals(pinned, cache.exists());
        first.close();
        assertEquals(pinned, cache.exists());
        second.close();
        assertFalse(cache.exists());
      } finally {
        first.close();
        second.close();
        app.store.delete(score.id);
        SafeFiles.deleteTree(app.store.root(), directory);
      }
    }
  }

  @Test
  public void directButtonsShareOutputAndRewindResetsAllPositions() throws Exception {
    Score score = new Score(UUID.randomUUID().toString(), "Controls and shared audio fixture");
    score.pages = 3;
    File directory = app.store.directory(score.id);
    directory.mkdirs();
    PdfDocument pdf = new PdfDocument();
    try (OutputStream out = new FileOutputStream(new File(directory, "source.pdf"))) {
      for (int i = 0; i < 3; i++)
        pdf.finishPage(pdf.startPage(new PdfDocument.PageInfo.Builder(600, 840, i).create()));
      pdf.writeTo(out);
    } finally {
      pdf.close();
    }
    score.audio = wav(48000, 2, directory).getName();
    app.store.save(score);
    ReaderActivity reader =
        (ReaderActivity)
            instrumentation.startActivitySync(
                new Intent(context, ReaderActivity.class)
                    .putExtra("score", score.id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      instrumentation.waitForIdleSync();
      PracticeTransport transport = (PracticeTransport) field(reader, "transport");
      until(() -> transport.hasAudio() && !transport.loading());
      View root = reader.getWindow().getDecorView();
      instrumentation.runOnMainSync(
          () -> {
            transport.loop(true);
            described(root, "节拍器播放或暂停").performClick();
            assertTrue(transport.metronome.running());
            assertFalse(transport.audioPlaying());
            described(root, "伴奏播放或暂停").performClick();
            assertTrue(transport.metronome.running());
            assertTrue(transport.audioPlaying());
          });
      until(() -> transport.audioPosition() > 100);
      Object engine = field(transport, "engine"), run = field(engine, "current");
      Object output = field(run, "track");
      assertNotNull(output);
      instrumentation.runOnMainSync(
          () -> {
            described(root, "节拍器播放或暂停").performClick();
            assertFalse(transport.metronome.running());
            assertTrue(transport.audioPlaying());
            described(root, "节拍器播放或暂停").performClick();
            assertTrue(transport.metronome.running());
            assertSame(run, field(engine, "current"));
            assertSame(output, field(run, "track"));
            described(root, "开启或关闭批注").performClick();
            assertTrue(((TextView) field(reader, "penButton")).isSelected());
          });
      for (String settings : new String[] {"节拍器详细设置", "伴奏详细设置", "批注详细设置"}) {
        instrumentation.runOnMainSync(() -> described(root, settings).performClick());
        instrumentation.waitForIdleSync();
        assertTrue(transport.audioPlaying());
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        instrumentation.waitForIdleSync();
      }
      instrumentation.runOnMainSync(
          () -> {
            transport.seek(1200);
            reader.turn(org.folio.score.reader.PageTurnController.Command.NEXT);
            described(root, "回到开头：暂停并重置伴奏、节拍和页码").performClick();
            assertFalse(transport.playing());
            assertFalse(transport.metronome.running());
            assertEquals(0, transport.audioPosition());
            assertEquals(0, transport.position());
            assertEquals(
                0, ((org.folio.score.reader.PageTurnController) field(reader, "turns")).position());
            assertFalse(((TextView) field(reader, "bpmText")).isSelected());
            assertFalse(((TextView) field(reader, "audioButton")).isSelected());
          });
      // A failed replacement keeps the old binding; successful binding uses prepared PCM directly.
      File old = new File(directory, score.audio);
      File invalid = new File(context.getCacheDir(), "invalid-" + UUID.randomUUID() + ".wav");
      File replacement = wav(44100, 1, context.getCacheDir());
      try {
        try (FileOutputStream out = new FileOutputStream(invalid)) {
          out.write(new byte[] {1, 2, 3});
        }
        bind(reader, invalid);
        assertEquals(score.audio, app.store.get(score.id).audio);
        assertTrue(old.isFile());
        bind(reader, replacement);
        assertNotEquals(score.audio, app.store.get(score.id).audio);
        assertFalse(old.exists());
        instrumentation.runOnMainSync(
            () -> {
              assertFalse(transport.loading());
              assertEquals(3000, transport.duration());
              assertFalse(transport.playing());
            });
      } finally {
        invalid.delete();
        replacement.delete();
      }
    } finally {
      instrumentation.runOnMainSync(reader::finish);
      instrumentation.waitForIdleSync();
      app.io.submit(() -> {}).get(5, TimeUnit.SECONDS);
      app.store.delete(score.id);
      SafeFiles.deleteTree(app.store.root(), directory);
    }
  }
}
