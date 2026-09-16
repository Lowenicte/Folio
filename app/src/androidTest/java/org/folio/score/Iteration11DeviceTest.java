package org.folio.score;

import static org.junit.Assert.*;

import android.content.*;
import android.graphics.*;
import android.graphics.pdf.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.*;
import java.util.*;
import org.folio.score.audio.*;
import org.folio.score.data.*;
import org.folio.score.input.*;
import org.folio.score.online.*;
import org.folio.score.ui.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class Iteration11DeviceTest {
  final android.app.Instrumentation test = InstrumentationRegistry.getInstrumentation();
  final Context context = test.getTargetContext();
  final FolioApp app = (FolioApp) context.getApplicationContext();

  Object field(Object owner, String name) throws Exception {
    var f = owner.getClass().getDeclaredField(name);
    f.setAccessible(true);
    return f.get(owner);
  }

  @Test
  public void mutopiaParserExtractsTitleLicenseVariantsAndPagination() {
    String html =
        "<table class='table-bordered result-table'><tr><td>Etude &amp; Prelude</td><td>by"
            + " Composer</td><td>Op.1</td><td></td><td>for Piano</td></tr><tr><td><a"
            + " href='../legal.html#publicdomain'>Public Domain</a><a"
            + " href='piece-info.cgi?id=7'>More</a><a"
            + " href='https://www.mutopiaproject.org/ftp/a-a4.pdf'>A4</a><a"
            + " href='https://www.mutopiaproject.org/ftp/a-let.pdf'>Letter</a></td></tr></table><a"
            + " href='make-table.cgi?startat=10&amp;searchingfor=Piano'>Next 10</a>";
    var r = MutopiaProvider.parse(html, MutopiaProvider.query("Piano"));
    assertEquals(1, r.works().size());
    assertEquals("Etude & Prelude", r.works().get(0).title());
    assertEquals("Public Domain", r.works().get(0).license());
    assertEquals(2, r.works().get(0).files().size());
    assertTrue(r.next().contains("startat=10&"));
    assertFalse(MutopiaProvider.isPdf("https://evil.invalid/file.pdf"));
  }

  @Test
  public void scorePracticeSettingsAndProvenanceSurviveStoreMergeAndJsonRoundTrip()
      throws Exception {
    String id = UUID.randomUUID().toString();
    Score s = new Score(id, "Original 1.1 test");
    File dir = app.store.directory(id);
    dir.mkdirs();
    try {
      PdfDocument pdf = new PdfDocument();
      try {
        var page = pdf.startPage(new PdfDocument.PageInfo.Builder(300, 400, 1).create());
        page.getCanvas().drawColor(Color.WHITE);
        pdf.finishPage(page);
        try (OutputStream out = new FileOutputStream(new File(dir, "source.pdf"))) {
          pdf.writeTo(out);
        }
      } finally {
        pdf.close();
      }
      s.onlineSource =
          new JSONObject()
              .put("page", "https://example.org/score")
              .put("license", "CC0")
              .toString();
      s.loopA = 100;
      s.loopB = 900;
      s.countInBars = 2;
      s.practiceSpeed = .7f;
      s.subdivision = 3;
      s.clickAudible = false;
      app.store.save(s);
      Score copy = s.copy();
      copy.bpm = 90;
      app.store.saveReading(copy);
      Score saved = app.store.get(id);
      assertEquals(s.onlineSource, saved.onlineSource);
      assertEquals(2, saved.countInBars);
      assertEquals(.7, saved.practiceSpeed, .001);
      assertFalse(saved.clickAudible);
      var legacy = Score.from(new JSONObject().put("id", "old").put("title", "old"));
      assertEquals(1, legacy.practiceSpeed, 0);
      assertEquals(0, legacy.countInBars);
    } finally {
      app.store.delete(id);
      org.folio.score.importer.SafeFiles.deleteTree(app.store.root(), dir);
    }
  }

  @Test
  public void midiMappingsDispatchAudioAndMetronomeAndSurviveReopen() throws Exception {
    var prefs = context.getSharedPreferences("reader-inputs", 0);
    prefs.edit().clear().putBoolean("midi", true).commit();
    if (app.store.get("demo-morning") == null) DemoFactory.create(context, app.store);
    ReaderActivity a =
        (ReaderActivity)
            test.startActivitySync(
                new Intent(context, ReaderActivity.class)
                    .putExtra("score", "demo-morning")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      test.waitForIdleSync();
      HandsFreeControls inputs = (HandsFreeControls) field(a, "inputs");
      PracticeTransport transport = (PracticeTransport) field(a, "transport");
      var list = (List<MidiControl>) field(inputs, "controls");
      var c = list.get(0);
      c.action = ReaderAction.METRONOME;
      var receive =
          HandsFreeControls.class.getDeclaredMethod("receive", int.class, int.class, int.class);
      receive.setAccessible(true);
      test.runOnMainSync(
          () -> {
            try {
              receive.invoke(inputs, 0xb0, c.key, 127);
              assertTrue(transport.metronome.running());
              receive.invoke(inputs, 0xb0, c.key, 0);
            } catch (Exception e) {
              throw new AssertionError(e);
            }
          });
      Thread.sleep(150);
      test.runOnMainSync(
          () -> {
            try {
              receive.invoke(inputs, 0xb0, c.key, 127);
              assertFalse(transport.metronome.running());
            } catch (Exception e) {
              throw new AssertionError(e);
            }
          });
      assertTrue(prefs.contains("midiControls11"));
    } finally {
      test.runOnMainSync(a::finish);
      prefs.edit().clear().commit();
    }
  }

  private File wav() throws Exception {
    File f = new File(context.getCacheDir(), "practice11.wav");
    int frames = 48000 * 4;
    ByteBuffer b = ByteBuffer.allocate(44 + frames * 4).order(ByteOrder.LITTLE_ENDIAN);
    b.put("RIFF".getBytes())
        .putInt(b.capacity() - 8)
        .put("WAVEfmt ".getBytes())
        .putInt(16)
        .putShort((short) 1)
        .putShort((short) 2)
        .putInt(48000)
        .putInt(192000)
        .putShort((short) 4)
        .putShort((short) 16)
        .put("data".getBytes())
        .putInt(frames * 4);
    try (OutputStream out = new FileOutputStream(f)) {
      out.write(b.array());
    }
    return f;
  }

  @Test
  public void realAudioCountInDelaysSourceAndAbLoopBoundsPosition() throws Exception {
    var foreground =
        test.startActivitySync(
            new Intent(context, LibraryActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    test.waitForIdleSync();
    Thread.sleep(300);
    File file = wav();
    PcmAudio pcm = PcmAudio.prepare(context, file, () -> false);
    PracticeTransport[] box = new PracticeTransport[1];
    List<String> errors = new ArrayList<>();
    test.runOnMainSync(
        () -> {
          var t = new PracticeTransport(context);
          box[0] = t;
          t.listener =
              new PracticeTransport.Listener() {
                public void changed() {}

                public void error(String e) {
                  errors.add(e);
                }
              };
          t.loadPrepared(file, pcm);
          t.metronome.bpm = 120;
          t.metronome.beats = 2;
          t.countInBars = 1;
          t.toggleAudio();
        });
    try {
      Thread.sleep(450);
      test.runOnMainSync(() -> assertEquals(0, box[0].audioPosition()));
      Thread.sleep(1150);
      test.runOnMainSync(
          () -> {
            assertTrue(errors.toString(), errors.isEmpty());
            assertTrue(box[0].audioPosition() > 200);
            box[0].countInBars = 0;
            box[0].loopRange(500, 1100);
            box[0].loop(true);
            box[0].speed(.7f);
          });
      Thread.sleep(1300);
      test.runOnMainSync(
          () -> {
            assertTrue(errors.toString(), errors.isEmpty());
            assertTrue(box[0].audioPosition() >= 500 && box[0].audioPosition() < 1100);
          });
    } finally {
      test.runOnMainSync(() -> box[0].close());
      test.runOnMainSync(foreground::finish);
      file.delete();
    }
  }

  @Test
  public void visualOnlyMetronomeProducesBeatMarkersWithoutChangingMusic() throws Exception {
    Metronome settings = new Metronome(context);
    settings.audible = false;
    settings.subdivision = 3;
    short[] music = new short[48000 * 2];
    Arrays.fill(music, (short) 1000);
    List<Integer> marks = new ArrayList<>();
    new PcmMixer(new ClickSamples(context), 48000)
        .mix(music, 0, 48000, 0, true, settings, (f, b) -> marks.add(f));
    assertFalse(marks.isEmpty());
    for (short s : music) assertEquals(1000, s);
  }

  @Test
  public void onlineScreenOpensAndBookmarkCanBeSaved() throws Exception {
    OnlineActivity a =
        (OnlineActivity)
            test.startActivitySync(
                new Intent(context, OnlineActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      test.waitForIdleSync();
      Thread.sleep(300);
      Bitmap shot = test.getUiAutomation().takeScreenshot();
      try (OutputStream out =
          new FileOutputStream(new File(context.getExternalFilesDir(null), "online-1.1.png"))) {
        shot.compress(Bitmap.CompressFormat.PNG, 100, out);
      }
      shot.recycle();
      test.runOnMainSync(
          () -> {
            try {
              var save =
                  OnlineActivity.class.getDeclaredMethod(
                      "saveBookmark", String.class, String.class);
              save.setAccessible(true);
              save.invoke(a, "Example", "https://example.org/score");
            } catch (Exception e) {
              throw new AssertionError(e);
            }
          });
      assertTrue(
          context
              .getSharedPreferences("online", 0)
              .getString("bookmarks", "")
              .contains("example.org"));
    } finally {
      test.runOnMainSync(a::finish);
      context.getSharedPreferences("online", 0).edit().clear().commit();
    }
  }
}
