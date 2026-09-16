package org.folio.score;

import static org.junit.Assert.*;

import android.content.*;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.folio.score.data.*;
import org.folio.score.importer.*;
import org.folio.score.reader.*;
import org.folio.score.ui.*;
import org.junit.*;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@FixMethodOrder(org.junit.runners.MethodSorters.NAME_ASCENDING)
public class DeviceTest {
  private Context context;
  private LibraryStore store;

  @Before
  public void setup() {
    context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    store = ((FolioApp) context.getApplicationContext()).store;
  }

  @Test
  public void a_libraryInkBackupAndPdfRoundTrip() throws Exception {
    if (store.get("demo-morning") == null) DemoFactory.create(context, store);
    Score s = store.get("demo-morning");
    assertEquals(3, s.pages);
    Ink.Stroke line = new Ink.Stroke(Color.BLUE, .004f);
    line.points.add(new Ink.Point(.2f, .2f, .5f));
    line.points.add(new Ink.Point(.5f, .3f, 1f));
    String json = Ink.encode(List.of(line));
    store.saveInk(s.id, 0, json);
    store.toggleBookmark(s.id, 1);
    store.cue(s.id, 1200, 3);
    s.favorite = true;
    s.bpm = 112;
    store.save(s);
    assertEquals(json, store.ink(s.id, 0));
    assertTrue(store.bookmarks(s.id).contains(1));
    assertEquals(Integer.valueOf(3), store.cues(s.id).get(1200L));
    File pdf = new File(context.getCacheDir(), "annotated-test.pdf");
    try (OutputStream out = new FileOutputStream(pdf)) {
      LibraryArchive.annotatedPdf(store, s, out);
    }
    try (PdfRenderer reader =
        new PdfRenderer(ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY))) {
      assertEquals(3, reader.getPageCount());
    }
    ByteArrayOutputStream backup = new ByteArrayOutputStream();
    LibraryArchive.backup(store, backup);
    int before = store.scores().size();
    assertEquals(
        before,
        LibraryArchive.restore(context, store, new ByteArrayInputStream(backup.toByteArray())));
    assertEquals(before * 2, store.scores().size());
    Score restored =
        store.scores().stream()
            .filter(x -> !x.id.equals(s.id) && x.title.equals(s.title))
            .findFirst()
            .orElseThrow();
    assertEquals(json, store.ink(restored.id, 0));
    assertTrue(store.bookmarks(restored.id).contains(1));
    assertEquals(112, restored.bpm);
  }

  @Test
  public void b_importPdfImageZipAndMalformedArchive() throws Exception {
    Score demo = store.get("demo-morning");
    assertNotNull(demo);
    ScoreImporter importer = new ScoreImporter(context, store);
    Score pdf =
        importer.importFile(Uri.fromFile(new File(store.directory(demo.id), "source.pdf")), "");
    assertEquals(3, pdf.pages);
    File zipFile = new File(context.getCacheDir(), "image-pages.zip");
    Bitmap b = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888);
    try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(zipFile))) {
      for (String name : List.of("page10.png", "page2.png", "page1.png")) {
        b.eraseColor(
            name.contains("10") ? Color.BLUE : name.contains("2") ? Color.GREEN : Color.RED);
        zip.putNextEntry(new ZipEntry(name));
        b.compress(Bitmap.CompressFormat.PNG, 100, zip);
        zip.closeEntry();
      }
    }
    b.recycle();
    Score images = importer.importFile(Uri.fromFile(zipFile), "");
    assertEquals(3, images.pages);
    try (PageSource source = new PageSource(store.directory(images.id), images)) {
      Bitmap page = source.render(0, 300);
      assertTrue(Color.red(page.getPixel(100, 100)) > 220);
      page.recycle();
      page = source.render(1, 300);
      assertTrue(Color.green(page.getPixel(100, 100)) > 220);
      page.recycle();
    }
    File evil = new File(context.getCacheDir(), "bad.zip");
    try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(evil))) {
      z.putNextEntry(new ZipEntry("../escape.png"));
      z.write(new byte[] {1, 2, 3});
      z.closeEntry();
    }
    int before = store.scores().size();
    try {
      importer.importFile(Uri.fromFile(evil), "");
      fail("unsafe zip accepted");
    } catch (IOException expected) {
    }
    assertEquals(before, store.scores().size());
  }

  @Test
  public void c_musicXmlAndGuitarProRender() throws Exception {
    InstrumentationRegistry.getInstrumentation()
        .runOnMainSync(() -> GpConverter.initialize(context));
    File source = new File(context.getCacheDir(), "test.musicxml");
    try (OutputStream out = new FileOutputStream(source)) {
      out.write(XML.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    Score imported = new ScoreImporter(context, store).importFile(Uri.fromFile(source), "");
    assertTrue(imported.pages > 0);
    assertEquals(96, imported.bpm);
    File gp = new File(context.getCacheDir(), "test.gp");
    GpFixture.write(source, gp);
    Score guitar = new ScoreImporter(context, store).importFile(Uri.fromFile(gp), "");
    assertTrue(guitar.pages > 0);
    assertEquals("Guitar Pro", guitar.kind);
    assertTrue(new File(store.directory(guitar.id), "original.gp").isFile());
  }

  @Test
  public void d_pressureInkHalfPageAndRestart() throws Exception {
    var instrumentation = InstrumentationRegistry.getInstrumentation();
    Score score = store.get("demo-morning");
    score.position = 0;
    score.half = true;
    store.save(score);
    ReaderActivity reader =
        (ReaderActivity)
            instrumentation.startActivitySync(
                new Intent(context, ReaderActivity.class)
                    .putExtra("score", score.id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    instrumentation.waitForIdleSync();
    SystemClock.sleep(700);
    ScoreCanvas page = findCanvas(reader.getWindow().getDecorView());
    assertNotNull(page);
    int before = Ink.decode(store.ink(score.id, 0)).size();
    instrumentation.runOnMainSync(
        () -> {
          long now = SystemClock.uptimeMillis();
          for (int i = 0; i < 12; i++) {
            android.view.MotionEvent.PointerProperties props =
                new android.view.MotionEvent.PointerProperties();
            props.id = 0;
            props.toolType = android.view.MotionEvent.TOOL_TYPE_STYLUS;
            android.view.MotionEvent.PointerCoords coords =
                new android.view.MotionEvent.PointerCoords();
            coords.x = page.getWidth() * (.45f + i * .008f);
            coords.y = page.getHeight() * (.5f + (float) Math.sin(i * .6f) * .04f);
            coords.pressure = .3f + i * .05f;
            coords.size = .01f;
            int action =
                i == 0
                    ? android.view.MotionEvent.ACTION_DOWN
                    : i == 11
                        ? android.view.MotionEvent.ACTION_UP
                        : android.view.MotionEvent.ACTION_MOVE;
            android.view.MotionEvent event =
                android.view.MotionEvent.obtain(
                    now,
                    now + i * 10,
                    action,
                    1,
                    new android.view.MotionEvent.PointerProperties[] {props},
                    new android.view.MotionEvent.PointerCoords[] {coords},
                    0,
                    0,
                    1,
                    1,
                    0,
                    0,
                    android.view.InputDevice.SOURCE_STYLUS,
                    0);
            page.dispatchTouchEvent(event);
            event.recycle();
          }
        });
    ((FolioApp) context.getApplicationContext())
        .io
        .submit(() -> {})
        .get(5, java.util.concurrent.TimeUnit.SECONDS);
    assertEquals(before + 1, Ink.decode(store.ink(score.id, 0)).size());
    instrumentation.runOnMainSync(() -> reader.turn(PageTurnController.Command.NEXT));
    instrumentation.waitForIdleSync();
    SystemClock.sleep(300);
    screenshot("reader-half-ink.png");
    instrumentation.runOnMainSync(reader::finish);
    instrumentation.waitForIdleSync();
    ((FolioApp) context.getApplicationContext()).io.submit(() -> {}).get();
    assertEquals(1, store.get(score.id).position);
    assertEquals(before + 1, Ink.decode(store.ink(score.id, 0)).size());
  }

  @Test
  public void e_audioClockPauseSeekLoopAndMetronome() throws Exception {
    var instrumentation = InstrumentationRegistry.getInstrumentation();
    ReaderActivity reader =
        (ReaderActivity)
            instrumentation.startActivitySync(
                new Intent(context, ReaderActivity.class)
                    .putExtra("score", "demo-morning")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    instrumentation.waitForIdleSync();
    java.nio.ByteBuffer wav =
        java.nio.ByteBuffer.allocate(44 + 48000 * 2 * 3).order(java.nio.ByteOrder.LITTLE_ENDIAN);
    wav.put("RIFF".getBytes())
        .putInt(wav.capacity() - 8)
        .put("WAVEfmt ".getBytes())
        .putInt(16)
        .putShort((short) 1)
        .putShort((short) 1)
        .putInt(48000)
        .putInt(96000)
        .putShort((short) 2)
        .putShort((short) 16)
        .put("data".getBytes())
        .putInt(wav.capacity() - 44);
    File audio = new File(context.getCacheDir(), "silence.wav");
    try (OutputStream out = new FileOutputStream(audio)) {
      out.write(wav.array());
    }
    java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(1),
        beats = new java.util.concurrent.CountDownLatch(2);
    org.folio.score.audio.PracticeTransport[] holder =
        new org.folio.score.audio.PracticeTransport[1];
    instrumentation.runOnMainSync(
        () -> {
          var t = new org.folio.score.audio.PracticeTransport(context);
          holder[0] = t;
          t.metronome.bpm = 120;
          t.metronome.volume = 0;
          t.metronome.listener = beat -> beats.countDown();
          t.listener =
              new org.folio.score.audio.PracticeTransport.Listener() {
                public void changed() {
                  if (t.hasAudio() && !t.loading()) ready.countDown();
                }

                public void error(String message) {
                  throw new AssertionError(message);
                }
              };
          t.load(audio);
        });
    assertTrue(ready.await(5, java.util.concurrent.TimeUnit.SECONDS));
    var transport = holder[0];
    instrumentation.runOnMainSync(
        () -> {
          transport.loop(true);
          transport.clicks(true);
          transport.play();
        });
    assertTrue(beats.await(3, java.util.concurrent.TimeUnit.SECONDS));
    assertTrue(transport.playing());
    assertTrue(transport.position() > 300);
    assertTrue(transport.looping());
    instrumentation.runOnMainSync(
        () -> {
          transport.pause();
          transport.seek(1200);
        });
    assertFalse(transport.playing());
    assertFalse(transport.metronome.running());
    assertTrue(Math.abs(transport.position() - 1200) < 100);
    instrumentation.runOnMainSync(transport::startMetronome);
    SystemClock.sleep(180);
    assertTrue(transport.metronome.running());
    assertFalse(transport.audioPlaying());
    assertTrue(Math.abs(transport.audioPosition() - 1200) < 100);
    instrumentation.runOnMainSync(transport::toggleAudio);
    assertTrue(transport.audioPlaying());
    assertTrue(transport.metronome.running());
    instrumentation.runOnMainSync(transport::toggleAudio);
    assertFalse(transport.audioPlaying());
    assertTrue(transport.metronome.running());
    instrumentation.runOnMainSync(
        () -> {
          transport.close();
          reader.finish();
        });
  }

  private ScoreCanvas findCanvas(android.view.View view) {
    if (view instanceof ScoreCanvas) return (ScoreCanvas) view;
    if (view instanceof android.view.ViewGroup group)
      for (int i = 0; i < group.getChildCount(); i++) {
        ScoreCanvas found = findCanvas(group.getChildAt(i));
        if (found != null) return found;
      }
    return null;
  }

  @Test
  public void f_halfTurnShowsTwoSourcesAndInkStaysOnItsPage() throws Exception {
    Score s = new Score(UUID.randomUUID().toString(), "Half-turn verification");
    s.pages = 2;
    s.kind = "图片包";
    s.half = true;
    File directory = store.directory(s.id);
    directory.mkdirs();
    for (int p = 0; p < 2; p++) {
      Bitmap image = Bitmap.createBitmap(600, 840, Bitmap.Config.ARGB_8888);
      image.eraseColor(p == 0 ? Color.RED : Color.BLUE);
      try (OutputStream out = new FileOutputStream(ScoreImporter.pageFile(directory, p))) {
        image.compress(Bitmap.CompressFormat.PNG, 100, out);
      }
      image.recycle();
    }
    store.save(s);
    var instrumentation = InstrumentationRegistry.getInstrumentation();
    ReaderActivity reader =
        (ReaderActivity)
            instrumentation.startActivitySync(
                new Intent(context, ReaderActivity.class)
                    .putExtra("score", s.id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    instrumentation.waitForIdleSync();
    SystemClock.sleep(600);
    ScoreCanvas canvas = findCanvas(reader.getWindow().getDecorView());
    instrumentation.runOnMainSync(
        () -> {
          canvas.paper(PaperStyle.WHITE);
          reader.turn(PageTurnController.Command.NEXT);
        });
    SystemClock.sleep(500);
    instrumentation.runOnMainSync(
        () -> {
          Bitmap actual =
              Bitmap.createBitmap(canvas.getWidth(), canvas.getHeight(), Bitmap.Config.ARGB_8888);
          canvas.draw(new Canvas(actual));
          assertEquals(Color.BLUE, actual.getPixel(actual.getWidth() / 2, actual.getHeight() / 3));
          assertEquals(
              Color.RED, actual.getPixel(actual.getWidth() / 2, actual.getHeight() * 2 / 3));
          actual.recycle();
          stylusLine(canvas, .30f);
          stylusLine(canvas, .70f);
          assertTrue(canvas.pen());
        });
    ((FolioApp) context.getApplicationContext()).io.submit(() -> {}).get();
    assertEquals(1, Ink.decode(store.ink(s.id, 0)).size());
    assertEquals(1, Ink.decode(store.ink(s.id, 1)).size());
    assertTrue(Ink.decode(store.ink(s.id, 0)).get(0).points.get(0).y() > .5f);
    assertTrue(Ink.decode(store.ink(s.id, 1)).get(0).points.get(0).y() < .5f);
    instrumentation.runOnMainSync(() -> reader.turn(PageTurnController.Command.NEXT));
    SystemClock.sleep(300);
    instrumentation.runOnMainSync(
        () -> {
          Bitmap actual =
              Bitmap.createBitmap(canvas.getWidth(), canvas.getHeight(), Bitmap.Config.ARGB_8888);
          canvas.draw(new Canvas(actual));
          assertEquals(
              Color.BLUE, actual.getPixel(actual.getWidth() / 2, actual.getHeight() * 2 / 3));
          actual.recycle();
          reader.finish();
        });
    ((FolioApp) context.getApplicationContext()).io.submit(() -> {}).get();
    assertEquals(2, store.get(s.id).position);
  }

  private void stylusLine(ScoreCanvas canvas, float y) {
    long now = SystemClock.uptimeMillis();
    for (int n = 0; n < 3; n++) {
      var props = new android.view.MotionEvent.PointerProperties();
      props.id = 0;
      props.toolType = android.view.MotionEvent.TOOL_TYPE_STYLUS;
      var point = new android.view.MotionEvent.PointerCoords();
      point.x = canvas.getWidth() * (.48f + n * .01f);
      point.y = canvas.getHeight() * y;
      point.pressure = .6f;
      point.size = .01f;
      var event =
          android.view.MotionEvent.obtain(
              now,
              now + n * 16,
              n == 0 ? 0 : n == 2 ? 1 : 2,
              1,
              new android.view.MotionEvent.PointerProperties[] {props},
              new android.view.MotionEvent.PointerCoords[] {point},
              0,
              0,
              1,
              1,
              0,
              0,
              android.view.InputDevice.SOURCE_STYLUS,
              0);
      canvas.dispatchTouchEvent(event);
      event.recycle();
    }
  }

  @Test
  public void g_tempoTextLayerSamplesAndLegacyMetadata() throws Exception {
    Score score = store.get("demo-strings");
    TempoResult tempo = TempoScanner.scan(context, store.directory(score.id), score);
    assertEquals(96, tempo.bpm);
    assertTrue(tempo.status.contains("PDF"));
    if (TempoDetector.available()) {
      Bitmap header = Bitmap.createBitmap(2200, 650, Bitmap.Config.ARGB_8888);
      Canvas text = new Canvas(header);
      text.drawColor(Color.WHITE);
      Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
      p.setColor(Color.BLACK);
      p.setTextSize(72);
      text.drawText("Tempo = 132", 120, 210, p);
      assertEquals(132, TempoDetector.recognize(context, header).bpm);
    }
    var samples = new org.folio.score.audio.ClickSamples(context);
    for (int sound = 0; sound < 3; sound++)
      for (boolean accent : new boolean[] {true, false}) {
        short[] pcm = samples.get(sound, accent);
        assertTrue(pcm.length > 1000);
        int peak = 0;
        for (short value : pcm) peak = Math.max(peak, Math.abs((int) value));
        assertTrue(peak > 28000);
        assertTrue(peak < 30000);
        short[] boosted = samples.playback(sound, accent);
        double before = 0, after = 0;
        assertEquals(pcm.length, boosted.length);
        for (int i = 0; i < pcm.length; i++) {
          before += (double) pcm[i] * pcm[i];
          after += (double) boosted[i] * boosted[i];
          assertTrue(Math.abs((int) boosted[i]) < 32113);
        }
        assertTrue(Math.sqrt(after / before) >= 1.30);
        assertTrue(Math.sqrt(after / before) <= 1.50);
      }
    org.json.JSONObject old = score.json();
    old.remove("turnModel");
    old.put("position", 1);
    assertEquals(0, Score.from(old).position);
    old.put("turnModel", 2);
    assertEquals(1, Score.from(old).position);
  }

  @Test
  public void z_captureLibraryAndReader() throws Exception {
    for (Score s : store.scores())
      if (!s.id.startsWith("demo-")) {
        store.delete(s.id);
        SafeFiles.deleteTree(store.root(), store.directory(s.id));
      }
    store.getWritableDatabase().delete("folders", "id<>?", new String[] {"demo-folder"});
    Score original = store.get("demo-morning");
    original.position = 0;
    original.half = false;
    store.save(original);
    var instrumentation = InstrumentationRegistry.getInstrumentation();
    LibraryActivity library =
        (LibraryActivity)
            instrumentation.startActivitySync(
                new Intent(context, LibraryActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    instrumentation.waitForIdleSync();
    SystemClock.sleep(1500);
    screenshot("library-tablet.png");
    ReaderActivity reader =
        (ReaderActivity)
            instrumentation.startActivitySync(
                new Intent(context, ReaderActivity.class)
                    .putExtra("score", "demo-morning")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    instrumentation.waitForIdleSync();
    SystemClock.sleep(1500);
    screenshot("reader-tablet.png");
    instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_RIGHT);
    instrumentation.waitForIdleSync();
    SystemClock.sleep(600);
    instrumentation.runOnMainSync(reader::finish);
    instrumentation.waitForIdleSync();
    ((FolioApp) context.getApplicationContext())
        .io
        .submit(() -> {})
        .get(5, java.util.concurrent.TimeUnit.SECONDS);
    assertEquals(2, store.get("demo-morning").position);
    instrumentation.runOnMainSync(library::finish);
  }

  private void screenshot(String name) throws Exception {
    Bitmap b = InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
    try (OutputStream out =
        new FileOutputStream(new File(context.getExternalFilesDir(null), name))) {
      b.compress(Bitmap.CompressFormat.PNG, 100, out);
    }
    b.recycle();
  }

  static final String XML =
      """
<?xml version="1.0" encoding="utf-8"?>
<score-partwise version="4.0"><work><work-title>Folio Original Study</work-title></work><identification><creator type="composer">Folio</creator></identification><part-list><score-part id="P1"><part-name>Guitar</part-name><score-instrument id="I1"><instrument-name>Guitar</instrument-name></score-instrument><midi-instrument id="I1"><midi-channel>1</midi-channel><midi-program>25</midi-program></midi-instrument></score-part></part-list><part id="P1"><measure number="1"><attributes><divisions>1</divisions><key><fifths>0</fifths></key><time><beats>4</beats><beat-type>4</beat-type></time><clef><sign>G</sign><line>2</line></clef></attributes><direction><direction-type><metronome><beat-unit>quarter</beat-unit><per-minute>96</per-minute></metronome></direction-type><sound tempo="96"/></direction><note><pitch><step>C</step><octave>4</octave></pitch><duration>1</duration><type>quarter</type></note><note><pitch><step>D</step><octave>4</octave></pitch><duration>1</duration><type>quarter</type></note><note><pitch><step>E</step><octave>4</octave></pitch><duration>1</duration><type>quarter</type></note><note><pitch><step>G</step><octave>4</octave></pitch><duration>1</duration><type>quarter</type></note></measure></part></score-partwise>
""";
}
