package org.folio.score;

import static org.junit.Assert.*;

import android.content.Context;
import android.net.Uri;
import android.provider.DocumentsContract;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.util.*;
import org.folio.score.data.*;
import org.folio.score.importer.*;
import org.junit.*;
import org.junit.runner.RunWith;

/**
 * Opt-in integration test against a real SAF folder on a dedicated emulator only. First link an
 * EMPTY folder named FolioDirectoryTests through the app's picker. Run with -e class
 * org.folio.score.DirectoryTest. Never uses arbitrary user directories.
 */
@RunWith(AndroidJUnit4.class)
public final class DirectoryTest {
  @Test
  public void realProviderScanMoveCollisionAndBackup() throws Exception {
    Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    LibraryStore store = ((FolioApp) context.getApplicationContext()).store;
    LinkedDirectories directories = new LinkedDirectories(context, store);
    LinkedDirectories.Link root = null;
    for (var l : directories.links())
      if (l.folder.equals(l.root)
          && new ScoreImporter(context, store).name(l.uri()).equals("FolioDirectoryTests"))
        root = l;
    Assume.assumeNotNull(root);
    assertTrue(
        "Use an empty test folder",
        directories.children(Uri.parse(root.tree), root.uri()).isEmpty());
    if (store.get("demo-morning") == null) DemoFactory.create(context, store);
    String run = "Folio-fixture-" + UUID.randomUUID();
    Uri fixture =
        DocumentsContract.createDocument(
            context.getContentResolver(),
            root.uri(),
            DocumentsContract.Document.MIME_TYPE_DIR,
            run);
    List<String> createdScores = new ArrayList<>();
    try {
      Uri nested =
          DocumentsContract.createDocument(
              context.getContentResolver(),
              fixture,
              DocumentsContract.Document.MIME_TYPE_DIR,
              "Nested");
      Uri target =
          DocumentsContract.createDocument(
              context.getContentResolver(),
              fixture,
              DocumentsContract.Document.MIME_TYPE_DIR,
              "Target");
      File demo = new File(store.directory("demo-morning"), "source.pdf");
      Uri first = pdf(context, nested, "First.pdf", demo);
      pdf(context, fixture, "Second.pdf", demo);
      var scan = directories.scan(root, s -> {});
      assertEquals(scan.failures.toString(), 2, scan.added);
      assertTrue(scan.failures.isEmpty());
      assertEquals(0, directories.scan(root, s -> {}).added);
      Score one = null;
      for (Score s : store.scores())
        if (s.sourceRoot.equals(root.root)) {
          createdScores.add(s.id);
          if (s.sourceName.equals("First.pdf")) one = s;
        }
      assertNotNull(one);
      String id = one.id;
      store.saveInk(id, 0, "[]");
      store.toggleBookmark(id, 0);
      store.cue(id, 1000, 1);
      LinkedDirectories.Link destination = null;
      for (var l : directories.links()) if (l.document.equals(target.toString())) destination = l;
      assertNotNull(destination);
      directories.move(one, destination.folder);
      assertEquals(0, directories.children(Uri.parse(root.tree), nested).size());
      assertEquals(1, directories.children(Uri.parse(root.tree), target).size());
      assertEquals(id, store.get(id).id);
      assertTrue(store.bookmarks(id).contains(0));
      assertEquals(Integer.valueOf(1), store.cues(id).get(1000L));
      assertEquals(0, directories.scan(root, s -> {}).added);
      // Same-name collision must leave both files and metadata untouched.
      Uri collision = pdf(context, nested, "First.pdf", demo);
      int before = store.scores().size();
      try {
        directories.importInto(collision, destination.folder);
        fail("Collision must be rejected");
      } catch (IOException expected) {
      }
      assertEquals(before, store.scores().size());
      assertEquals(1, directories.children(Uri.parse(root.tree), nested).size());
      Uri fresh = pdf(context, nested, "Third.pdf", demo);
      Score added = directories.importInto(fresh, destination.folder);
      createdScores.add(added.id);
      assertEquals(1, directories.children(Uri.parse(root.tree), nested).size());
      assertEquals(2, directories.children(Uri.parse(root.tree), target).size());
      assertEquals("Third.pdf", added.sourceName);
      // A new externally-created file is found by the next scan.
      pdf(context, nested, "Fourth.pdf", demo);
      assertEquals(2, directories.scan(root, s -> {}).added); // collision source + Fourth
      for (Score s : store.scores())
        if (s.sourceRoot.equals(root.root) && !createdScores.contains(s.id))
          createdScores.add(s.id);
      assertEquals(0, directories.scan(root, s -> {}).added);
      ByteArrayOutputStream backup = new ByteArrayOutputStream();
      LibraryArchive.backup(store, backup);
      assertTrue(backup.size() > 1000);
    } finally {
      for (String id : createdScores) {
        store.delete(id);
        SafeFiles.deleteTree(store.root(), store.directory(id));
      }
      DocumentsContract.deleteDocument(context.getContentResolver(), fixture);
      // Remove only categories created below this uniquely named fixture.
      Set<String> ids = new HashSet<>();
      for (var f : store.folders()) if (f.name().equals(run)) ids.add(f.id());
      boolean changed = true;
      while (changed) {
        changed = false;
        for (var f : store.folders()) if (ids.contains(f.parent())) changed |= ids.add(f.id());
      }
      for (String id : ids)
        store.getWritableDatabase().delete("folders", "id=?", new String[] {id});
    }
  }

  private Uri pdf(Context context, Uri parent, String name, File source) throws Exception {
    Uri uri =
        DocumentsContract.createDocument(
            context.getContentResolver(), parent, "application/pdf", name);
    try (InputStream in = new FileInputStream(source);
        OutputStream out = context.getContentResolver().openOutputStream(uri, "wt")) {
      SafeFiles.copy(in, out, SafeFiles.MAX_FILE);
    }
    return uri;
  }
}
