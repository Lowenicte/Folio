package org.folio.score;

import static org.junit.Assert.*;

import android.net.Uri;
import android.os.SystemClock;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.folio.score.audio.PracticeTransport;
import org.folio.score.structure.*;
import org.junit.Test;

/** Also inherits the existing renderer, atomic persistence and transport regression checks. */
public class Structure14DeviceTest extends StructureDeviceTest {
  @Test
  public void schemaMigrationAndCrossPageRoundtripRejectInvalidRegion() throws Exception {
    var data = model();
    data.merge(0, false);
    data.measures.get(0).bpm = 90;
    data.turnLeadBeats = .5;
    var copy = ScoreStructure.parse(data.json(), 3);
    assertEquals(1, copy.measures.get(0).continuations.size());
    assertEquals(90, copy.measures.get(0).bpm);
    assertEquals(.5, copy.turnLeadBeats, 0);
    String legacy = "{\"schema\":1,\"measures\":[[0,0,0.1,0.2,0.9,0.4,4]],\"reviewed\":true}";
    assertTrue(ScoreStructure.parse(legacy, 1).reviewed);
    copy.measures.get(0).continuations.get(0).page = 3;
    assertThrows(org.json.JSONException.class, () -> ScoreStructure.parse(copy.json(), 3));
  }

  @Test
  public void silentCursorContinuesWhenClicksAreDisabled() throws Exception {
    var s = fixture();
    var data = model();
    data.reviewed = true;
    Files.write(
        new File(app.store.directory(s.id), "structure.json").toPath(),
        data.json().getBytes(StandardCharsets.UTF_8));
    var a = open(s);
    try {
      var controls = (StructureControls) field(a, "structure");
      var transport = (PracticeTransport) field(a, "transport");
      test.runOnMainSync(
          () -> {
            transport.clicks(false);
            controls.togglePlayback();
          });
      assertTrue(transport.playing());
      assertFalse(transport.clicks());
      until(() -> transport.position() > 150);
      test.runOnMainSync(
          () -> {
            transport.clicks(true);
            transport.clicks(false);
          });
      assertTrue(transport.playing());
      assertNotNull(transport.metronome.pulseClock);
      test.runOnMainSync(controls::togglePlayback);
      assertFalse(transport.playing());
    } finally {
      close(a);
      remove(s);
    }
  }

  @Test
  public void importedFileRequiresReviewAndOffersEditing() throws Exception {
    var s = fixture();
    var a = open(s);
    try {
      var data = model();
      data.method = "audiveris-5.11.0";
      File input = new File(c.getCacheDir(), "import14.json");
      Files.write(input.toPath(), data.json().getBytes(StandardCharsets.UTF_8));
      var controls = (StructureControls) field(a, "structure");
      test.runOnMainSync(() -> controls.importFile(Uri.fromFile(input)));
      until(() -> !(boolean) field(controls, "busy"));
      test.waitForIdleSync();
      test.runOnMainSync(
          () ->
              ((android.app.AlertDialog) field(controls, "pendingImport"))
                  .getButton(-1)
                  .performClick());
      until(() -> (boolean) field(controls, "editing"));
      var imported = (ScoreStructure) field(controls, "data");
      assertEquals("audiveris-5.11.0", imported.method);
      assertFalse(imported.reviewed);
      assertTrue(imported.enabled);
      assertFalse(controls.following());
      assertEquals(2, imported.measures.size());
      SystemClock.sleep(250);
      shot("structure14-edit.png");
      input.delete();
    } finally {
      close(a);
      remove(s);
    }
  }

  @Test
  public void actualAudiverisPdfImportAndPaperViewport() throws Exception {
    File pdf = new File(c.getExternalFilesDir(null), "omr14.pdf"),
        json = new File(c.getExternalFilesDir(null), "omr14.json");
    org.junit.Assume.assumeTrue("Optional private PDF fixture", pdf.exists() && json.exists());
    String text = new String(Files.readAllBytes(json.toPath()), StandardCharsets.UTF_8);
    int pages = new org.json.JSONObject(text).getInt("pageCount");
    var s =
        new org.folio.score.data.Score(java.util.UUID.randomUUID().toString(), "Audiveris · 实谱验证");
    s.pages = pages;
    s.bpm = 120;
    app.store.directory(s.id).mkdirs();
    Files.copy(pdf.toPath(), new File(app.store.directory(s.id), "source.pdf").toPath());
    app.store.save(s);
    var a = open(s);
    try {
      var controls = (StructureControls) field(a, "structure");
      test.runOnMainSync(() -> controls.importFile(Uri.fromFile(json)));
      until(() -> !(boolean) field(controls, "busy"));
      test.runOnMainSync(
          () ->
              ((android.app.AlertDialog) field(controls, "pendingImport"))
                  .getButton(-1)
                  .performClick());
      until(() -> (boolean) field(controls, "editing"));
      var data = (ScoreStructure) field(controls, "data");
      assertTrue(data.method.startsWith("audiveris"));
      assertTrue(data.measures.size() > 100);
      SystemClock.sleep(250);
      shot("structure14-real-edit.png");
      test.runOnMainSync(
          () -> {
            set(controls, "editing", false);
            ((org.folio.score.reader.ScoreCanvas) field(a, "canvas")).structureEditing(false);
            data.reviewed = true;
            data.enabled = true;
            call(controls, "save");
            ((PracticeTransport) field(a, "transport")).seek(800);
            controls.tick();
            call(a, "center");
          });
      SystemClock.sleep(300);
      shot("structure14-real-cursor.png");
      test.runOnMainSync(
          () ->
              ((org.folio.score.reader.ScoreCanvas) field(a, "canvas"))
                  .paper(org.folio.score.reader.PaperStyle.NIGHT));
      test.runOnMainSync(
          () -> ((org.folio.score.reader.ScoreCanvas) field(a, "canvas")).structureEditing(true));
      SystemClock.sleep(100);
      shot("structure14-real-night.png");
    } finally {
      close(a);
      remove(s);
    }
  }
}
