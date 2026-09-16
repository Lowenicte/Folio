package org.folio.score;

import static org.junit.Assert.*;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.folio.score.data.*;
import org.junit.*;
import org.junit.runner.RunWith;

/** Run seedVersionOne against v0.1, install v0.2 with -r, then run verifyVersionTwo. */
@RunWith(AndroidJUnit4.class)
public final class UpgradeTest {
  private LibraryStore store() {
    Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();
    return ((FolioApp) c.getApplicationContext()).store;
  }

  @Test
  public void seedVersionOne() throws Exception {
    LibraryStore store = store();
    Assume.assumeTrue(store.getReadableDatabase().getVersion() == 1);
    Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();
    DemoFactory.create(c, store);
    Score s = store.get("demo-morning");
    s.title = "Upgrade fixture";
    s.position = 1;
    s.half = true;
    s.bpm = 108;
    store.save(s);
    store.saveInk(
        s.id,
        0,
        "[{\"color\":-16776961,\"width\":0.004,\"points\":[[0.2,0.3,0.7],[0.3,0.4,0.8]]}]");
    store.toggleBookmark(s.id, 1);
    store.cue(s.id, 1000, 1);
  }

  @Test
  public void verifyVersionTwo() {
    LibraryStore store = store();
    Score s = store.get("demo-morning");
    Assume.assumeTrue(s != null && s.title.equals("Upgrade fixture"));
    assertEquals(2, store.getReadableDatabase().getVersion());
    assertEquals(0, s.position);
    assertEquals(108, s.bpm);
    assertTrue(s.half);
    assertTrue(store.ink(s.id, 0).contains("0.7"));
    assertTrue(store.bookmarks(s.id).contains(1));
    assertEquals(Integer.valueOf(0), store.cues(s.id).get(1000L));
    assertEquals(2, s.json().optInt("turnModel"));
    assertEquals(.5f, s.split, 0f);
    assertTrue(
        new LinkedDirectories(
                InstrumentationRegistry.getInstrumentation().getTargetContext(), store)
            .links()
            .isEmpty());
  }
}
