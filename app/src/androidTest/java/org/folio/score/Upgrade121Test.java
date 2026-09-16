package org.folio.score;

import static org.junit.Assert.*;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.util.Set;
import org.folio.score.data.*;
import org.junit.*;
import org.junit.runner.RunWith;

/** Opt-in preservation check across actual 1.2 -> 1.2.1 APK installation. */
@RunWith(AndroidJUnit4.class)
public final class Upgrade121Test {
  @Test
  public void patchPreservesLibraryAndInputPreferences() throws Exception {
    String phase = InstrumentationRegistry.getArguments().getString("upgrade121Phase", "");
    Assume.assumeTrue(phase.equals("seed") || phase.equals("verify"));
    Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();
    var store = ((FolioApp) c.getApplicationContext()).store;
    var prefs = c.getSharedPreferences("reader-inputs", 0);
    String version = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
    if (phase.equals("seed")) {
      assertEquals("1.2", version);
      DemoFactory.create(c, store);
      store.addCategory("patch121-a", "练习");
      store.addCategory("patch121-b", "演出");
      Score score = store.get("demo-morning");
      score.title = "Patch upgrade fixture";
      score.categories.clear();
      score.categories.addAll(Set.of("patch121-a", "patch121-b"));
      score.bpm = 108;
      score.favorite = true;
      score.position = 2;
      store.save(score);
      store.toggleBookmark(score.id, 1);
      store.cue(score.id, 1800, 2);
      store.saveInk(
          score.id,
          0,
          "[{\"color\":-16776961,\"width\":0.004,\"points\":[[0.2,0.3,0.7],[0.3,0.4,0.8]]}]");
      prefs
          .edit()
          .putInt("eyeThreshold11", 85)
          .putInt("mouthThreshold12", 90)
          .putString("mouthProfile12", "0.02,0.32")
          .putString("next", "C:67:0")
          .putString("previous", "C:66:0")
          .commit();
    } else {
      assertEquals("1.2.1", version);
      assertEquals(3, store.getReadableDatabase().getVersion());
      Score score = store.get("demo-morning");
      assertEquals("Patch upgrade fixture", score.title);
      assertEquals(Set.of("patch121-a", "patch121-b"), score.categories);
      assertEquals(108, score.bpm);
      assertEquals(2, score.position);
      assertTrue(score.favorite);
      assertTrue(store.bookmarks(score.id).contains(1));
      assertEquals(Integer.valueOf(2), store.cues(score.id).get(1800L));
      assertTrue(store.ink(score.id, 0).contains("0.7"));
      assertTrue(new File(store.directory(score.id), "source.pdf").isFile());
      assertEquals(85, prefs.getInt("eyeThreshold11", 0));
      assertEquals(90, prefs.getInt("mouthThreshold12", 0));
      assertEquals("0.02,0.32", prefs.getString("mouthProfile12", ""));
      assertEquals("C:67:0", prefs.getString("next", ""));
      assertEquals("C:66:0", prefs.getString("previous", ""));
    }
  }
}
