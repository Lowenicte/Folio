package org.folio.score;

import static org.junit.Assert.*;

import android.content.Context;
import android.graphics.*;
import android.os.ParcelFileDescriptor;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.folio.omr.mobile.MobileRuntime;
import org.folio.score.importer.TempoDetector;
import org.folio.score.input.CameraInput;
import org.folio.score.input.CameraPrivacy;
import org.junit.Test;

/**
 * Dedicated blank emulator only; private corpus fixtures are supplied through adb, never bundled.
 */
public class OpenSourceDeviceTest {
  private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

  @Test
  public void cameraModelsRequireSeparateRevocableConsent() throws Exception {
    boolean previous = CameraPrivacy.accepted(context);
    try {
      CameraPrivacy.setAccepted(context, false);
      assertFalse(CameraPrivacy.accepted(context));
      try {
        CameraInput.faceModel(context);
        fail("Face model must not initialize before consent");
      } catch (IllegalStateException expected) {
        assertTrue(expected.getMessage().contains("consent"));
      }
      try {
        CameraInput.handModel(context);
        fail("Hand model must not initialize before consent");
      } catch (IllegalStateException expected) {
        assertTrue(expected.getMessage().contains("consent"));
      }
      CameraPrivacy.setAccepted(context, true);
      try (var face = CameraInput.faceModel(context);
          var hand = CameraInput.handModel(context)) {
        assertNotNull(face);
        assertNotNull(hand);
      }
      CameraPrivacy.setAccepted(context, false);
      assertFalse(CameraPrivacy.accepted(context));
    } finally {
      CameraPrivacy.setAccepted(context, previous);
    }
  }

  @Test
  public void openSourceOcrReadsTempoAndCleansTemporaryFiles() throws Exception {
    assertTrue(TempoDetector.available());
    for (String label : List.of("Tempo = 132", "BPM 88")) {
      Bitmap image = Bitmap.createBitmap(1800, 480, Bitmap.Config.ARGB_8888);
      try {
        Canvas canvas = new Canvas(image);
        canvas.drawColor(Color.WHITE);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.BLACK);
        paint.setTextSize(80);
        canvas.drawText(label, 100, 180, paint);
        var result = TempoDetector.recognize(context, image);
        assertEquals(result.status, label.endsWith("132") ? 132 : 88, result.bpm);
      } finally {
        image.recycle();
      }
    }
    assertEquals(0, context.getCacheDir().listFiles((d, n) -> n.startsWith("tempo-ocr-")).length);
  }

  @Test
  public void sanitizedRuntimePreservesReferenceCorpus() throws Exception {
    var runtime = MobileRuntime.install(context);
    File fonts = new File(runtime.root(), "jre/lib/fonts");
    assertEquals(8, fonts.listFiles((d, n) -> n.endsWith(".ttf")).length);
    assertFalse(new File(fonts, "LucidaSansRegular.ttf").exists());
    File parent = new File(context.getExternalFilesDir(null), "license-regression");
    assertTrue(parent.mkdirs() || parent.isDirectory());
    for (String name : List.of("railgun", "beethoven28")) {
      File work = new File(parent, name);
      assertTrue("Use a fresh test destination", work.mkdir());
      File input = new File(work, "input.tiff");
      try (var in =
          new ParcelFileDescriptor.AutoCloseInputStream(
              InstrumentationRegistry.getInstrumentation()
                  .getUiAutomation()
                  .executeShellCommand("cat /data/local/tmp/folio-" + name + ".tiff"))) {
        Files.copy(in, input.toPath());
      }
      assertTrue(input.length() > 1000);
      File output = new File(work, "output"),
          trace = new File(work, "trace"),
          log = new File(work, "engine.log");
      Process process =
          MobileRuntime.start(
              context,
              runtime,
              work,
              1000,
              "org.folio.omr.engine.HeadlessEngine",
              List.of(input.getAbsolutePath(), output.getAbsolutePath(), trace.getAbsolutePath()),
              log);
      try {
        assertTrue("Corpus timeout", process.waitFor(10, TimeUnit.MINUTES));
        assertEquals("See " + log, 0, process.exitValue());
        assertTrue(new File(trace, "COMPLETE").isFile());
      } finally {
        if (process.isAlive()) process.destroyForcibly();
      }
      assertTrue(input.delete());
    }
  }
}
