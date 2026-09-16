package org.folio.score;

import static org.junit.Assert.*;

import android.content.*;
import android.graphics.*;
import android.os.SystemClock;
import android.util.Size;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.lang.reflect.*;
import java.nio.*;
import java.util.*;
import org.folio.score.data.DemoFactory;
import org.folio.score.input.*;
import org.folio.score.reader.*;
import org.folio.score.ui.ReaderActivity;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class Camera101DeviceTest {
  final android.app.Instrumentation test = InstrumentationRegistry.getInstrumentation();
  final Context context = test.getTargetContext();

  Object field(Object owner, String name) throws Exception {
    Field f = owner.getClass().getDeclaredField(name);
    f.setAccessible(true);
    return f.get(owner);
  }

  @Test
  public void vendorSixMegapixelFrameIsBoundedAndPreservesRgbaColors() {
    int size = 2448, stride = (size + 8) * 4;
    Bitmap one = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
    one.eraseColor(Color.rgb(240, 30, 80));
    ByteBuffer color = ByteBuffer.allocate(4).order(ByteOrder.nativeOrder());
    one.copyPixelsToBuffer(color);
    int packed = color.getInt(0);
    one.recycle();
    ByteBuffer frame = ByteBuffer.allocateDirect(stride * size).order(ByteOrder.nativeOrder());
    for (int y = 0; y < size; y++)
      for (int x = 0; x < size; x++) frame.putInt(y * stride + x * 4, packed);
    Bitmap out = RgbaFrame.copy(frame, size, size, stride, 4, 640);
    assertEquals(640, out.getWidth());
    assertEquals(640, out.getHeight());
    assertEquals(Color.rgb(240, 30, 80), out.getPixel(0, 0));
    assertEquals(Color.rgb(240, 30, 80), out.getPixel(639, 639));
    out.recycle();
  }

  @Test
  public void resolutionFilterExcludesVendorHighResolutionWhenSmallSizesExist() {
    var filter = CameraInput.resolutions().getResolutionFilter();
    var selected =
        filter.filter(
            Arrays.asList(new Size(2448, 2448), new Size(1280, 720), new Size(640, 480)), 90);
    assertEquals(List.of(new Size(640, 480)), selected);
    assertEquals(
        List.of(new Size(1280, 720)),
        filter.filter(Arrays.asList(new Size(2448, 2448), new Size(1280, 720)), 0));
  }

  @Test
  public void cameraCommandsActuallyTurnWithSettingsOpenAndPauseStillBlocks() throws Exception {
    FolioApp app = (FolioApp) context.getApplicationContext();
    if (app.store.get("demo-morning") == null) DemoFactory.create(context, app.store);
    context.getSharedPreferences("reader-inputs", 0).edit().clear().commit();
    ReaderActivity reader =
        (ReaderActivity)
            test.startActivitySync(
                new Intent(context, ReaderActivity.class)
                    .putExtra("score", "demo-morning")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      var inputs = (HandsFreeControls) field(reader, "inputs");
      var turns = (PageTurnController) field(reader, "turns");
      CameraInput.Listener listener =
          (CameraInput.Listener) field(field(inputs, "camera"), "listener");
      test.runOnMainSync(
          () -> {
            reader.dispatch(PageTurnController.Command.FIRST, "test_reset");
            inputs.show();
          });
      test.waitForIdleSync();
      SystemClock.sleep(200);
      test.runOnMainSync(
          () -> {
            assertTrue(inputs.hasFocusedSettings());
            listener.turn(1, "wave");
            assertTrue(turns.position() > 0);
          });
      int position = turns.position();
      test.runOnMainSync(inputs::pause);
      SystemClock.sleep(850);
      test.runOnMainSync(
          () -> {
            listener.turn(-1, "wink");
            assertEquals(position, turns.position());
          });
      test.runOnMainSync(
          () -> {
            try {
              var dialog = (android.app.AlertDialog) field(inputs, "dialog");
              android.widget.ScrollView scroll = findScroll(dialog.getWindow().getDecorView());
              if (scroll != null) scroll.fullScroll(android.view.View.FOCUS_DOWN);
            } catch (Exception e) {
              throw new AssertionError(e);
            }
          });
      test.waitForIdleSync();
      SystemClock.sleep(200);
      Bitmap shot = test.getUiAutomation().takeScreenshot();
      try (var out =
          new FileOutputStream(
              new File(context.getExternalFilesDir(null), "101-turn-settings.png"))) {
        shot.compress(Bitmap.CompressFormat.PNG, 100, out);
      }
      shot.recycle();
    } finally {
      test.runOnMainSync(reader::finish);
      test.waitForIdleSync();
    }
  }

  @Test
  public void existingPedalPairMigratesOnceAndActualCommandsAreReversed() throws Exception {
    var prefs = context.getSharedPreferences("reader-inputs", 0);
    prefs
        .edit()
        .clear()
        .putString("previous", "C:67:0")
        .putString("next", "C:66:0")
        .putBoolean("midi", true)
        .commit();
    FolioApp app = (FolioApp) context.getApplicationContext();
    if (app.store.get("demo-morning") == null) DemoFactory.create(context, app.store);
    for (int attempt = 0; attempt < 2; attempt++) {
      ReaderActivity reader =
          (ReaderActivity)
              test.startActivitySync(
                  new Intent(context, ReaderActivity.class)
                      .putExtra("score", "demo-morning")
                      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      try {
        test.waitForIdleSync();
        assertEquals("C:66:0", prefs.getString("previous", ""));
        assertEquals("C:67:0", prefs.getString("next", ""));
        assertTrue(prefs.getBoolean("leftPedalNextV1", false));
        var inputs = (HandsFreeControls) field(reader, "inputs");
        var turns = (PageTurnController) field(reader, "turns");
        Method receive =
            HandsFreeControls.class.getDeclaredMethod("receive", int.class, int.class, int.class);
        receive.setAccessible(true);
        test.runOnMainSync(
            () -> {
              reader.dispatch(PageTurnController.Command.FIRST, "test_reset");
              try {
                receive.invoke(inputs, 0xB0, 67, 127);
                assertTrue(turns.position() > 0);
                receive.invoke(inputs, 0xB0, 67, 0);
                receive.invoke(inputs, 0xB0, 66, 127);
                assertEquals(0, turns.position());
              } catch (Exception e) {
                throw new AssertionError(e);
              }
            });
      } finally {
        test.runOnMainSync(reader::finish);
        test.waitForIdleSync();
      }
    }
    prefs.edit().clear().commit();
  }

  private android.widget.ScrollView findScroll(android.view.View v) {
    if (v instanceof android.widget.ScrollView) return (android.widget.ScrollView) v;
    if (v instanceof android.view.ViewGroup)
      for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) {
        var found = findScroll(((android.view.ViewGroup) v).getChildAt(i));
        if (found != null) return found;
      }
    return null;
  }
}
