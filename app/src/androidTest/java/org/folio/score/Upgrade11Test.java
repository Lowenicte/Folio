package org.folio.score;

import static org.junit.Assert.*;

import android.content.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.folio.score.data.*;
import org.folio.score.ui.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;

/** Explicitly seed on the signed 1.0.1 APK, install 1.1 with -r, then verify. */
@RunWith(AndroidJUnit4.class)
public final class Upgrade11Test {
  @Test
  public void retainedLibraryAndCustomInputs() throws Exception {
    String phase = InstrumentationRegistry.getArguments().getString("upgrade11Phase", "");
    Assume.assumeTrue(phase.equals("seed") || phase.equals("verify"));
    var test = InstrumentationRegistry.getInstrumentation();
    Context context = test.getTargetContext();
    FolioApp app = (FolioApp) context.getApplicationContext();
    var prefs = context.getSharedPreferences("reader-inputs", 0);
    if (phase.equals("seed")) {
      assertEquals(
          "1.0.1",
          context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName);
      DemoFactory.create(context, app.store);
      Score score = app.store.get("demo-morning");
      score.title = "1.1 upgrade fixture";
      score.bpm = 103;
      score.position = 2;
      score.favorite = true;
      app.store.save(score);
      app.store.saveInk(
          score.id,
          0,
          "[{\"color\":-16776961,\"width\":0.004,\"points\":[[0.2,0.3,0.7],[0.3,0.4,0.8]]}]");
      app.store.toggleBookmark(score.id, 1);
      app.store.cue(score.id, 2300, 2);
      prefs
          .edit()
          .clear()
          .putBoolean("leftPedalNextV1", true)
          .putString("previous", "N:62:2")
          .putString("next", "C:67:3")
          .putBoolean("double", true)
          .putInt("doubleMs", 450)
          .commit();
      return;
    }
    assertEquals(
        "1.1", context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName);
    Score score = app.store.get("demo-morning");
    assertEquals("1.1 upgrade fixture", score.title);
    assertEquals(103, score.bpm);
    assertEquals(2, score.position);
    assertTrue(score.favorite);
    assertTrue(app.store.ink(score.id, 0).contains("0.7"));
    assertTrue(app.store.bookmarks(score.id).contains(1));
    assertEquals(Integer.valueOf(2), app.store.cues(score.id).get(2300L));
    assertEquals(1f, score.practiceSpeed, 0f);
    assertEquals(0, score.countInBars);
    ReaderActivity reader =
        (ReaderActivity)
            test.startActivitySync(
                new Intent(context, ReaderActivity.class)
                    .putExtra("score", score.id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      test.waitForIdleSync();
      JSONArray rules = new JSONArray(prefs.getString("midiControls11", "[]"));
      assertEquals(2, rules.length());
      JSONObject prev = rules.getJSONObject(0), next = rules.getJSONObject(1);
      assertEquals("N", prev.getString("kind"));
      assertEquals(62, prev.getInt("key"));
      assertEquals(2, prev.getInt("channel"));
      assertEquals("PREVIOUS", prev.getString("action"));
      assertEquals(67, next.getInt("key"));
      assertEquals(3, next.getInt("channel"));
      assertEquals("NEXT", next.getString("action"));
      assertTrue(next.getBoolean("twice"));
      assertEquals(450, next.getInt("window"));
    } finally {
      test.runOnMainSync(reader::finish);
    }
  }
}
