package org.folio.score;

import static org.junit.Assert.*;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.util.*;
import org.folio.score.data.*;
import org.folio.score.input.*;
import org.folio.score.online.*;
import org.folio.score.ui.*;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class Ui12Test {
  final Instrumentation test = InstrumentationRegistry.getInstrumentation();
  final Context c = test.getTargetContext();
  final FolioApp app = (FolioApp) c.getApplicationContext();

  Object field(Object object, String key) {
    try {
      var f = object.getClass().getDeclaredField(key);
      f.setAccessible(true);
      return f.get(object);
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }

  void set(Object object, String key, Object value) {
    try {
      var f = object.getClass().getDeclaredField(key);
      f.setAccessible(true);
      f.set(object, value);
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }

  void call(Object object, String method) {
    try {
      var f = object.getClass().getDeclaredMethod(method);
      f.setAccessible(true);
      f.invoke(object);
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }

  TextView text(View v, String label) {
    if (v instanceof TextView t && !(v instanceof EditText) && t.getText().toString().equals(label))
      return t;
    if (v instanceof ViewGroup g)
      for (int i = 0; i < g.getChildCount(); i++) {
        TextView found = text(g.getChildAt(i), label);
        if (found != null) return found;
      }
    return null;
  }

  void shot(String name) throws Exception {
    Bitmap image = test.getUiAutomation().takeScreenshot();
    try (var out = new FileOutputStream(new File(c.getExternalFilesDir(null), name))) {
      image.compress(Bitmap.CompressFormat.PNG, 100, out);
    }
    image.recycle();
  }

  @Test
  public void fourInputTabsSeparateControlsAndShareDiagnostics() throws Exception {
    if (app.store.get("demo-morning") == null) DemoFactory.create(c, app.store);
    c.getSharedPreferences("reader-inputs", 0).edit().clear().commit();
    ReaderActivity reader =
        (ReaderActivity)
            test.startActivitySync(
                new Intent(c, ReaderActivity.class)
                    .putExtra("score", "demo-morning")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      test.waitForIdleSync();
      HandsFreeControls inputs = (HandsFreeControls) field(reader, "inputs");
      test.runOnMainSync(inputs::show);
      test.waitForIdleSync();
      Dialog dialog = (Dialog) field(inputs, "dialog");
      View root = dialog.getWindow().getDecorView();
      for (String label : new String[] {"MIDI", "眨眼", "挥手", "张嘴"}) assertNotNull(text(root, label));
      assertNotNull(text(root, "问题反馈 · 记录与保存诊断"));
      assertTrue(text(root, "MIDI").getLeft() < text(root, "张嘴").getLeft());
      assertTrue(text(root, "张嘴").getLeft() < text(root, "挥手").getLeft());
      assertTrue(text(root, "挥手").getLeft() < text(root, "眨眼").getLeft());
      for (String label : new String[] {"眨眼", "挥手", "张嘴"}) {
        test.runOnMainSync(() -> text(root, label).performClick());
        test.waitForIdleSync();
        Thread.sleep(120);
        String enabled = label.equals("眨眼") ? "启用眨眼翻页" : label.equals("挥手") ? "启用空中滑动" : "启用张嘴翻页";
        assertTrue(text(root, enabled).isShown());
        assertFalse(text(root, "启用 MIDI 控制（蓝牙 / USB）").isShown());
        shot(
            "controls12-"
                + (label.equals("眨眼") ? "eyes" : label.equals("挥手") ? "hand" : "mouth")
                + ".png");
      }
      assertNull(field(field(inputs, "camera"), "analysis"));
      test.runOnMainSync(dialog::dismiss);
      test.runOnMainSync(
          () -> {
            if (!(boolean) field(reader, "chrome")) reader.center();
          });
      test.waitForIdleSync();
      Thread.sleep(350);
      for (String name : new String[] {"tempoControl", "audioControl", "penControl"}) {
        ViewGroup split = (ViewGroup) field(reader, name);
        assertEquals(split.getChildAt(0).getTop(), split.getChildAt(2).getTop());
        assertEquals(split.getChildAt(0).getHeight(), split.getChildAt(2).getHeight());
      }
      shot("reader-1.2.1.png");
    } finally {
      test.runOnMainSync(reader::finish);
      test.waitForIdleSync();
    }
  }

  @Test
  public void libraryIntersectsLocationWithMultiCategoryAndOnlineDestinationDefaults()
      throws Exception {
    if (app.store.get("demo-morning") == null) DemoFactory.create(c, app.store);
    Score original = app.store.get("demo-morning").copy(),
        second = app.store.get("demo-strings").copy();
    String category = UUID.randomUUID().toString(), location = UUID.randomUUID().toString();
    app.store.addCategory(category, "演出曲目");
    app.store.addFolder(new LibraryStore.Folder(location, "", "测试目录"));
    Score one = original.copy();
    one.folder = "";
    one.categories.add(category);
    app.store.save(one);
    Score two = second.copy();
    two.folder = location;
    two.categories.add(category);
    app.store.save(two);
    LibraryActivity a =
        (LibraryActivity)
            test.startActivitySync(
                new Intent(c, LibraryActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      app.io.submit(() -> {}).get();
      test.waitForIdleSync();
      test.runOnMainSync(
          () -> {
            set(a, "filter", "cat:" + category);
            set(a, "folder", "");
            call(a, "renderFolders");
            call(a, "renderScores");
          });
      var list = (androidx.recyclerview.widget.RecyclerView) field(a, "recycler");
      assertEquals(2, list.getAdapter().getItemCount());
      test.runOnMainSync(
          () -> {
            set(a, "folder", location);
            call(a, "renderFolders");
            call(a, "renderScores");
          });
      assertEquals(1, list.getAdapter().getItemCount());
      assertTrue(((TextView) field(a, "sectionTitle")).getText().toString().contains("演出曲目"));
      test.runOnMainSync(
          () -> {
            set(a, "folder", "");
            set(a, "filter", "all");
            call(a, "renderFolders");
            call(a, "renderScores");
          });
      Thread.sleep(200);
      shot("library-1.2.png");
    } finally {
      test.runOnMainSync(a::finish);
      app.store.save(original);
      app.store.save(second);
      app.store.deleteCategory(category);
      app.store.getWritableDatabase().delete("folders", "id=?", new String[] {location});
    }
    OnlineActivity online =
        (OnlineActivity)
            test.startActivitySync(
                new Intent(c, OnlineActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      test.waitForIdleSync();
      shot("online-1.2.png");
      test.runOnMainSync(
          () ->
              LibraryPickers.destination(
                  online, app.store, "", Set.of(), "保存这份 PDF", "下载", target -> {}));
      test.waitForIdleSync();
      Thread.sleep(350);
      shot("destination-1.2.png");
      test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
    } finally {
      test.runOnMainSync(online::finish);
      test.waitForIdleSync();
    }
  }

  @Test
  public void recursiveDirectoryScopeIncludesChildrenAndExcludesOtherRoots() throws Exception {
    String prefix = "recursive-" + UUID.randomUUID();
    String a = prefix + "-a", b = prefix + "-b", d = prefix + "-deep", other = prefix + "-other";
    List<LibraryStore.Folder> dirs =
        List.of(
            new LibraryStore.Folder(a, "", "曲谱文件"),
            new LibraryStore.Folder(b, a, "练习"),
            new LibraryStore.Folder(d, b, "钢琴"),
            new LibraryStore.Folder(other, "", "其他目录"));
    for (var f : dirs) app.store.addFolder(f);
    app.store.addCategory(prefix, "递归筛选测试");
    List<Score> fixtures = new ArrayList<>();
    int n = 0;
    for (String folder : new String[] {"", a, b, d, other}) {
      Score score = new Score(prefix + n, prefix + " 谱 " + n++);
      score.folder = folder;
      score.pages = 1;
      score.favorite = folder.equals(b);
      score.opened = folder.equals(d) ? 100 : 0;
      if (folder.equals(d)) score.categories.add(prefix);
      app.store.save(score);
      fixtures.add(score);
    }
    LibraryActivity aui =
        (LibraryActivity)
            test.startActivitySync(
                new Intent(c, LibraryActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      app.io.submit(() -> {}).get();
      test.waitForIdleSync();
      var list = (androidx.recyclerview.widget.RecyclerView) field(aui, "recycler");
      String[] locations = {"", a, b, d, other};
      int[] totals = {5, 3, 2, 1, 1};
      for (int i = 0; i < locations.length; i++) {
        final String location = locations[i];
        test.runOnMainSync(
            () -> {
              set(aui, "query", prefix);
              set(aui, "folder", location);
              set(aui, "filter", "all");
              call(aui, "renderFolders");
              call(aui, "renderScores");
            });
        assertEquals(totals[i], list.getAdapter().getItemCount());
      }
      test.runOnMainSync(
          () -> {
            set(aui, "folder", a);
            set(aui, "filter", "cat:" + prefix);
            call(aui, "renderScores");
          });
      assertEquals(1, list.getAdapter().getItemCount());
      test.runOnMainSync(
          () -> {
            set(aui, "filter", "favorites");
            call(aui, "renderScores");
          });
      assertEquals(1, list.getAdapter().getItemCount());
      test.runOnMainSync(
          () -> {
            set(aui, "filter", "recent");
            call(aui, "renderScores");
          });
      assertEquals(1, list.getAdapter().getItemCount());
      test.runOnMainSync(
          () -> {
            set(aui, "filter", "uncategorized");
            call(aui, "renderScores");
          });
      assertEquals(2, list.getAdapter().getItemCount());
      test.runOnMainSync(
          () -> {
            set(aui, "filter", "all");
            call(aui, "renderScores");
            ((TextView) field(aui, "folderButton")).performClick();
          });
      test.waitForIdleSync();
      Thread.sleep(180);
      shot("folders-1.2.1.png");
      test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
      // A malformed parent cycle must still terminate and return each member once.
      assertEquals(
          Set.of("x", "y"),
          LibraryStore.descendants(
              List.of(
                  new LibraryStore.Folder("x", "y", "x"), new LibraryStore.Folder("y", "x", "y")),
              "x"));
    } finally {
      test.runOnMainSync(aui::finish);
      for (Score score : fixtures) app.store.delete(score.id);
      app.store.deleteCategory(prefix);
      for (var f : dirs)
        app.store.getWritableDatabase().delete("folders", "id=?", new String[] {f.id()});
    }
  }

  View popupWith(String label) {
    for (View root : android.view.inspector.WindowInspector.getGlobalWindowViews())
      if (text(root, label) != null) return root;
    throw new AssertionError("Missing popup: " + label);
  }

  @Test
  public void folderHeadingUsesLeafAndHomeShortcutOnlyNavigates() throws Exception {
    OnlineActivity a =
        (OnlineActivity)
            test.startActivitySync(
                new Intent(c, OnlineActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    var selected = new java.util.concurrent.atomic.AtomicReference<String>();
    var browser = new java.util.concurrent.atomic.AtomicReference<FolderBrowser>();
    try {
      test.runOnMainSync(
          () -> {
            FolderBrowser b =
                new FolderBrowser(
                    a.findViewById(android.R.id.content),
                    List.of(
                        new LibraryStore.Folder("a", "", "曲谱文件"),
                        new LibraryStore.Folder("b", "a", "练习"),
                        new LibraryStore.Folder("c", "b", "钢琴")),
                    List.of(),
                    "c",
                    selected::set);
            browser.set(b);
            b.show();
          });
      test.waitForIdleSync();
      assertEquals("钢琴", ((TextView) field(browser.get(), "path")).getText().toString());
      test.runOnMainSync(() -> text((View) field(browser.get(), "body"), "本机").performClick());
      assertEquals("本机", ((TextView) field(browser.get(), "path")).getText().toString());
      assertNull(selected.get());
      test.waitForIdleSync();
      Thread.sleep(180);
      shot("folders-1.3.png");
      test.runOnMainSync(() -> text((View) field(browser.get(), "body"), "选择本机").performClick());
      assertEquals("", selected.get());
    } finally {
      test.runOnMainSync(a::finish);
      test.waitForIdleSync();
    }
  }

  EditText search(View root) {
    if (root instanceof EditText edit) return edit;
    if (root instanceof ViewGroup group)
      for (int i = 0; i < group.getChildCount(); i++) {
        EditText found = search(group.getChildAt(i));
        if (found != null) return found;
      }
    return null;
  }

  @Test
  public void categoryDropdownSavesMultipleChoicesAndDismissCancels() throws Exception {
    OnlineActivity online =
        (OnlineActivity)
            test.startActivitySync(
                new Intent(c, OnlineActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    String a = UUID.randomUUID().toString(), b = UUID.randomUUID().toString();
    app.store.addCategory(a, "练习收藏");
    app.store.addCategory(b, "演出收藏");
    java.util.concurrent.atomic.AtomicReference<LibraryPickers.Target> saved =
        new java.util.concurrent.atomic.AtomicReference<>();
    try {
      test.runOnMainSync(
          () ->
              LibraryPickers.destination(
                  online, app.store, "", Set.of(), "下载位置测试", "下载", saved::set));
      test.waitForIdleSync();
      Thread.sleep(200);
      View destination = popupWith("下载位置测试");
      TextView tags = text(destination, "未分类  ▾");
      assertNotNull(tags);
      test.runOnMainSync(tags::performClick);
      test.waitForIdleSync();
      Thread.sleep(180);
      View popup = popupWith("乐谱分类 · 可多选");
      test.runOnMainSync(
          () -> {
            ((CheckBox) text(popup, "练习收藏")).setChecked(true);
            search(popup).setText("演出收藏");
            ((CheckBox) text(popup, "演出收藏")).setChecked(true);
            search(popup).setText("");
          });
      assertTrue(((CheckBox) text(popup, "练习收藏")).isChecked());
      assertEquals("未分类  ▾", tags.getText().toString());
      test.waitForIdleSync();
      Thread.sleep(180);
      shot("categories-1.2.1.png");
      test.runOnMainSync(() -> text(popup, "保存").performClick());
      assertTrue(tags.getText().toString().contains("练习收藏"));
      test.runOnMainSync(tags::performClick);
      test.waitForIdleSync();
      View cancelled = popupWith("乐谱分类 · 可多选");
      test.runOnMainSync(() -> ((CheckBox) text(cancelled, "练习收藏")).setChecked(false));
      test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
      test.waitForIdleSync();
      test.runOnMainSync(() -> text(destination, "下载").performClick());
      test.waitForIdleSync();
      assertNotNull(saved.get());
      assertEquals(Set.of(a, b), saved.get().categories);
      assertEquals("", saved.get().folder);
    } finally {
      test.runOnMainSync(online::finish);
      app.store.deleteCategory(a);
      app.store.deleteCategory(b);
    }
  }

  void touch(View view, int action, float x, float y, long down) {
    MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
    try {
      view.dispatchTouchEvent(event);
    } finally {
      event.recycle();
    }
  }

  void drag(View view, boolean returnInside) {
    long down = SystemClock.uptimeMillis();
    float startX = view.getWidth() / 2f, y = view.getHeight() / 2f;
    float dx = ViewConfiguration.get(c).getScaledTouchSlop() + Ui.dp(c, 8);
    touch(view, MotionEvent.ACTION_DOWN, startX, y, down);
    touch(view, MotionEvent.ACTION_MOVE, startX - dx, y, down);
    touch(view, MotionEvent.ACTION_UP, returnInside ? startX : startX - dx, y, down);
  }

  void tap(View view) {
    long down = SystemClock.uptimeMillis();
    touch(view, MotionEvent.ACTION_DOWN, view.getWidth() / 2f, view.getHeight() / 2f, down);
    touch(view, MotionEvent.ACTION_UP, view.getWidth() / 2f, view.getHeight() / 2f, down);
  }

  @Test
  public void dropdownDragCancelsAndTapStillOpens() throws Exception {
    OnlineActivity online =
        (OnlineActivity)
            test.startActivitySync(
                new Intent(c, OnlineActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    java.util.concurrent.atomic.AtomicInteger clicks =
        new java.util.concurrent.atomic.AtomicInteger();
    TextView[] select = new TextView[1];
    Spinner[] spinner = new Spinner[1];
    Dialog[] dialog = new Dialog[1];
    try {
      test.runOnMainSync(
          () -> {
            LinearLayout body = Ui.column(online);
            select[0] = Ui.select(online, "目标目录", clicks::incrementAndGet);
            body.addView(select[0], new LinearLayout.LayoutParams(-1, -2));
            spinner[0] = Ui.spinner(online);
            spinner[0].setAdapter(
                new ArrayAdapter<>(
                    online,
                    android.R.layout.simple_spinner_dropdown_item,
                    new String[] {"选项一", "选项二"}));
            body.addView(spinner[0], new LinearLayout.LayoutParams(-1, -2));
            dialog[0] =
                new AlertDialog.Builder(online)
                    .setTitle("触控回归")
                    .setView(body)
                    .setPositiveButton("关闭", null)
                    .show();
          });
      test.waitForIdleSync();
      Thread.sleep(250);
      test.runOnMainSync(
          () -> {
            drag(select[0], false);
            drag(select[0], true);
            long down = SystemClock.uptimeMillis();
            touch(select[0], MotionEvent.ACTION_DOWN, 20, 20, down);
            touch(select[0], MotionEvent.ACTION_CANCEL, 20, 20, down);
            touch(select[0], MotionEvent.ACTION_UP, 20, 20, down);
          });
      assertEquals(0, clicks.get());
      test.runOnMainSync(() -> tap(select[0]));
      assertEquals(1, clicks.get());
      int windows = android.view.inspector.WindowInspector.getGlobalWindowViews().size();
      test.runOnMainSync(
          () -> {
            drag(spinner[0], false);
            drag(spinner[0], true);
          });
      test.waitForIdleSync();
      assertEquals(windows, android.view.inspector.WindowInspector.getGlobalWindowViews().size());
      test.runOnMainSync(() -> tap(spinner[0]));
      test.waitForIdleSync();
      View popup = popupWith("选项二");
      assertNotNull(popup);
      assertTrue(android.view.inspector.WindowInspector.getGlobalWindowViews().size() > windows);
      test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
    } finally {
      test.runOnMainSync(
          () -> {
            if (dialog[0] != null) dialog[0].dismiss();
            online.finish();
          });
    }
  }
}
