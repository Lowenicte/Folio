package org.folio.score;

import static org.junit.Assert.*;

import android.app.Instrumentation;
import android.content.*;
import android.graphics.*;
import android.graphics.pdf.PdfDocument;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import androidx.recyclerview.widget.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.folio.score.data.*;
import org.folio.score.importer.SafeFiles;
import org.folio.score.reader.*;
import org.folio.score.ui.*;
import org.junit.*;
import org.junit.runner.RunWith;

/** Runs only on the dedicated emulator. Fixtures are isolated and removed by id. */
@RunWith(AndroidJUnit4.class)
public class IterationTest {
  private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
  private final Context context = instrumentation.getTargetContext();
  private final FolioApp app = (FolioApp) context.getApplicationContext();
  private final int[] colors = {
    Color.RED,
    Color.BLUE,
    Color.GREEN,
    Color.YELLOW,
    Color.CYAN,
    Color.MAGENTA,
    0xFF404040,
    0xFF804020,
    0xFF208040,
    0xFF402080,
    0xFF802040,
    0xFF208080
  };

  private static Object field(Object object, String name) {
    try {
      Field f = object.getClass().getDeclaredField(name);
      f.setAccessible(true);
      return f.get(object);
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }

  private void idleWindow(ScoreCanvas canvas) throws Exception {
    Object window = field(canvas, "window");
    long deadline = SystemClock.uptimeMillis() + 10000;
    while (true) {
      boolean busy;
      synchronized (window) {
        busy = (boolean) field(window, "running");
      }
      if (!busy) break;
      if (SystemClock.uptimeMillis() > deadline) fail("Page window did not settle");
      SystemClock.sleep(25);
    }
    instrumentation.waitForIdleSync();
  }

  private void pixels(ScoreCanvas canvas, int upper, int lower) {
    Bitmap frame =
        Bitmap.createBitmap(canvas.getWidth(), canvas.getHeight(), Bitmap.Config.ARGB_8888);
    canvas.draw(new Canvas(frame));
    assertEquals(upper, frame.getPixel(frame.getWidth() / 2, frame.getHeight() / 3));
    assertEquals(lower, frame.getPixel(frame.getWidth() / 2, frame.getHeight() * 2 / 3));
    frame.recycle();
  }

  @Test
  public void warmedHalfTurnsAreImmediateAndColdTurnsRetainFrame() throws Exception {
    Score score = new Score(UUID.randomUUID().toString(), "Window regression fixture");
    score.pages = colors.length;
    score.half = true;
    File directory = app.store.directory(score.id);
    directory.mkdirs();
    PdfDocument pdf = new PdfDocument();
    try {
      for (int i = 0; i < colors.length; i++) {
        var page = pdf.startPage(new PdfDocument.PageInfo.Builder(600, 840, i).create());
        page.getCanvas().drawColor(colors[i]);
        pdf.finishPage(page);
      }
      try (OutputStream out = new FileOutputStream(new File(directory, "source.pdf"))) {
        pdf.writeTo(out);
      }
    } finally {
      pdf.close();
    }
    app.store.save(score);
    ReaderActivity reader =
        (ReaderActivity)
            instrumentation.startActivitySync(
                new Intent(context, ReaderActivity.class)
                    .putExtra("score", score.id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    CountDownLatch release = new CountDownLatch(1);
    try {
      instrumentation.waitForIdleSync();
      ScoreCanvas canvas = (ScoreCanvas) field(reader, "canvas");
      idleWindow(canvas);
      instrumentation.runOnMainSync(
          () -> {
            canvas.paper(PaperStyle.WHITE);
            pixels(canvas, colors[0], colors[0]);
            reader.turn(PageTurnController.Command.NEXT);
            // No wait or posted callback: warm half-turn must be ready in this same frame.
            pixels(canvas, colors[1], colors[0]);
            reader.turn(PageTurnController.Command.NEXT);
            pixels(canvas, colors[1], colors[1]);
          });
      idleWindow(canvas);
      Object window = field(canvas, "window");
      synchronized (window) {
        Map<?, ?> cache = (Map<?, ?>) field(window, "cache");
        assertTrue(cache.size() <= 5);
        long bytes = 0;
        for (Object p : cache.values()) bytes += ((PageWindow.Page) p).bitmap().getByteCount();
        assertTrue(bytes <= (long) (int) field(window, "pixelBudget") * 4 * 5 + 65536);
      }
      // Hold the actual render worker to exercise a slow miss deterministically.
      CountDownLatch entered = new CountDownLatch(1);
      ((ExecutorService) field(window, "worker"))
          .execute(
              () -> {
                entered.countDown();
                try {
                  release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                }
              });
      assertTrue(entered.await(3, TimeUnit.SECONDS));
      instrumentation.runOnMainSync(
          () -> {
            canvas.display(new PageTurnController(score.pages, 18, false));
            pixels(canvas, colors[1], colors[1]);
            canvas.display(new PageTurnController(score.pages, 12, false));
            pixels(canvas, colors[1], colors[1]);
          });
      SystemClock.sleep(220);
      instrumentation.runOnMainSync(() -> pixels(canvas, colors[1], colors[1]));
      release.countDown();
      idleWindow(canvas);
      instrumentation.runOnMainSync(() -> pixels(canvas, colors[6], colors[6]));
      // Backward and forward requests share the same latest-request path.
      instrumentation.runOnMainSync(
          () -> canvas.display(new PageTurnController(score.pages, 11, true)));
      idleWindow(canvas);
      instrumentation.runOnMainSync(() -> pixels(canvas, colors[6], colors[5]));
    } finally {
      release.countDown();
      instrumentation.runOnMainSync(reader::finish);
      instrumentation.waitForIdleSync();
      app.io.submit(() -> {}).get(5, TimeUnit.SECONDS);
      app.store.delete(score.id);
      SafeFiles.deleteTree(app.store.root(), directory);
    }
  }

  @Test
  public void hundredDirectoriesAreRecycledSearchableAndHierarchical() throws Exception {
    LibraryActivity activity =
        (LibraryActivity)
            instrumentation.startActivitySync(
                new Intent(context, LibraryActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      instrumentation.waitForIdleSync();
      List<LibraryStore.Folder> folders = new ArrayList<>();
      for (int i = 0; i < 120; i++)
        folders.add(
            new LibraryStore.Folder("folder" + i, "", String.format(Locale.ROOT, "曲集 %03d", i)));
      folders.add(new LibraryStore.Folder("child", "folder119", "下一级练习"));
      AtomicReference<String> selection = new AtomicReference<>();
      FolderBrowser[] holder = new FolderBrowser[1];
      instrumentation.runOnMainSync(
          () -> {
            holder[0] =
                new FolderBrowser(
                    (View) field(activity, "folderButton"), folders, List.of(), "", selection::set);
            holder[0].show();
          });
      instrumentation.waitForIdleSync();
      RecyclerView list = (RecyclerView) field(holder[0], "list");
      instrumentation.runOnMainSync(
          () -> {
            assertEquals(120, list.getAdapter().getItemCount());
            assertTrue(list.getChildCount() < 20);
            list.scrollToPosition(119);
          });
      instrumentation.waitForIdleSync();
      instrumentation.runOnMainSync(
          () -> {
            assertNotNull(list.findViewHolderForAdapterPosition(119));
            ((EditText) field(holder[0], "search")).setText("119");
            assertEquals(1, list.getAdapter().getItemCount());
          });
      instrumentation.waitForIdleSync();
      instrumentation.runOnMainSync(
          () -> list.findViewHolderForAdapterPosition(0).itemView.performClick());
      instrumentation.waitForIdleSync();
      instrumentation.runOnMainSync(
          () -> {
            assertEquals(1, list.getAdapter().getItemCount());
            assertTrue(((TextView) field(holder[0], "path")).getText().toString().contains("119"));
            list.findViewHolderForAdapterPosition(0).itemView.performClick();
          });
      instrumentation.waitForIdleSync();
      instrumentation.runOnMainSync(
          () -> {
            assertEquals(0, list.getAdapter().getItemCount());
            ((TextView) field(holder[0], "choose")).performClick();
          });
      assertEquals("child", selection.get());
    } finally {
      instrumentation.runOnMainSync(activity::finish);
    }
  }

  @Test
  public void libraryLayoutChoiceSurvivesActivityRestart() throws Exception {
    LibraryActivity activity =
        (LibraryActivity)
            instrumentation.startActivitySync(
                new Intent(context, LibraryActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    instrumentation.waitForIdleSync();
    app.io.submit(() -> {}).get(5, TimeUnit.SECONDS);
    instrumentation.waitForIdleSync();
    // Change through the same menu action, then recreate to check persistence and compact rows.
    var method = LibraryActivity.class.getDeclaredMethod("layout", int.class);
    method.setAccessible(true);
    instrumentation.runOnMainSync(
        () -> {
          try {
            method.invoke(activity, 0);
          } catch (Exception e) {
            throw new AssertionError(e);
          }
          assertEquals(
              1,
              ((GridLayoutManager) ((RecyclerView) field(activity, "recycler")).getLayoutManager())
                  .getSpanCount());
          activity.finish();
        });
    instrumentation.waitForIdleSync();
    LibraryActivity reopened =
        (LibraryActivity)
            instrumentation.startActivitySync(
                new Intent(context, LibraryActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    instrumentation.waitForIdleSync();
    try {
      instrumentation.runOnMainSync(() -> assertEquals(0, field(reopened, "listMode")));
    } finally {
      instrumentation.runOnMainSync(
          () -> {
            try {
              method.invoke(reopened, 1);
            } catch (Exception e) {
              throw new AssertionError(e);
            }
            reopened.finish();
          });
    }
  }
}
