package org.folio.score;

import static org.junit.Assert.*;

import android.content.*;
import android.net.Uri;
import android.provider.DocumentsContract;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.*;
import org.folio.score.data.*;
import org.junit.*;
import org.junit.runner.RunWith;

/** Explicit old-APK seed and new-APK verify; never runs implicitly during a normal suite. */
@RunWith(AndroidJUnit4.class)
public final class Upgrade12Test {
  @org.junit.Before
  public void providerPermission() throws Exception {
    FixtureAccess.grant(
        InstrumentationRegistry.getInstrumentation().getTargetContext(),
        android.provider.DocumentsContract.buildTreeDocumentUri(
            "org.folio.score.test.documents", "root"));
  }

  @Test
  public void virtualCategoriesSeparateFromPhysicalDirectories() throws Exception {
    String phase = InstrumentationRegistry.getArguments().getString("upgrade12Phase", "");
    Assume.assumeTrue(phase.equals("seed") || phase.equals("verify"));
    Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();
    FolioApp app = (FolioApp) c.getApplicationContext();
    LibraryStore store = app.store;
    if (phase.equals("seed")) {
      assertEquals("1.1", c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName);
      assertEquals(2, store.getReadableDatabase().getVersion());
      DemoFactory.create(c, store);
      store.addFolder(new LibraryStore.Folder("upgrade12-parent", "", "练习"));
      store.addFolder(new LibraryStore.Folder("upgrade12-child", "upgrade12-parent", "演出"));
      Score s = store.get("demo-morning");
      s.folder = "upgrade12-child";
      s.title = "Migration 1.2";
      s.bpm = 107;
      store.save(s);
      store.saveInk(
          s.id,
          0,
          "[{\"color\":-16776961,\"width\":0.004,\"points\":[[0.2,0.3,0.7],[0.3,0.4,0.8]]}]");
      store.toggleBookmark(s.id, 1);
      store.cue(s.id, 2000, 2);
      Uri root =
          DocumentsContract.buildDocumentUriUsingTree(
              DocumentsContract.buildTreeDocumentUri("org.folio.score.test.documents", "root"),
              "root");
      Uri dir =
          DocumentsContract.createDocument(
              c.getContentResolver(),
              root,
              DocumentsContract.Document.MIME_TYPE_DIR,
              "upgrade12-" + UUID.randomUUID());
      FixtureAccess.grant(
          c,
          DocumentsContract.buildTreeDocumentUri(
              dir.getAuthority(), DocumentsContract.getDocumentId(dir)));
      var linked =
          new LinkedDirectories(c, store)
              .attach(
                  DocumentsContract.buildTreeDocumentUri(
                      dir.getAuthority(), DocumentsContract.getDocumentId(dir)),
                  "upgrade12-parent");
      Score physical = store.get("demo-strings");
      new LinkedDirectories(c, store).move(physical, linked.folder);
      c.getSharedPreferences("upgrade12-test", 0)
          .edit()
          .putString("physical", linked.folder)
          .putString("source", physical.sourceUri)
          .commit();
      c.getSharedPreferences("reader-inputs", 0)
          .edit()
          .putBoolean("leftPedalNextV1", true)
          .putString("previous", "C:66:0")
          .putString("next", "C:67:0")
          .putInt("eyeThreshold11", 85)
          .putString("eyeProfile11", "0.38,0.36,0.06,0.04,0.21,0.22,0.37,0.34,")
          .commit();
      return;
    }
    assertEquals(3, store.getReadableDatabase().getVersion());
    Score s = store.get("demo-morning");
    assertEquals("Migration 1.2", s.title);
    assertEquals("", s.folder);
    assertEquals(Set.of("upgrade12-child"), s.categories);
    assertEquals(107, s.bpm);
    assertTrue(store.ink(s.id, 0).contains("0.7"));
    assertTrue(store.bookmarks(s.id).contains(1));
    assertEquals(Integer.valueOf(2), store.cues(s.id).get(2000L));
    assertEquals(
        "练习 / 演出",
        store.categories().stream()
            .filter(f -> f.id().equals("upgrade12-child"))
            .findFirst()
            .orElseThrow()
            .name());
    String physicalId = c.getSharedPreferences("upgrade12-test", 0).getString("physical", "");
    Score physical = store.get("demo-strings");
    assertEquals(physicalId, physical.folder);
    assertTrue(physical.categories.isEmpty());
    assertEquals(
        c.getSharedPreferences("upgrade12-test", 0).getString("source", ""), physical.sourceUri);
    assertEquals(
        "",
        store.folders().stream()
            .filter(f -> f.id().equals(physicalId))
            .findFirst()
            .orElseThrow()
            .parent());
    assertFalse(store.categories().stream().anyMatch(f -> f.id().equals(physicalId)));
    assertEquals(85, c.getSharedPreferences("reader-inputs", 0).getInt("eyeThreshold11", 0));
    assertTrue(new java.io.File(store.directory(physical.id), "source.pdf").isFile());
  }
}
