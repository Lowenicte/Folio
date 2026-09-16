package org.folio.score;

import static org.junit.Assert.*;

import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.util.*;
import org.folio.score.data.*;
import org.folio.score.importer.*;
import org.folio.score.reader.PageSource;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class Organization12Test {
  final Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();
  final FolioApp app = (FolioApp) c.getApplicationContext();
  final LibraryStore store = app.store;
  final ContentResolver resolver = c.getContentResolver();

  Uri root() {
    return DocumentsContract.buildDocumentUriUsingTree(
        DocumentsContract.buildTreeDocumentUri("org.folio.score.test.documents", "root"), "root");
  }

  boolean exists(Uri uri) {
    try (var q =
        resolver.query(
            uri, new String[] {DocumentsContract.Document.COLUMN_DOCUMENT_ID}, null, null, null)) {
      return q != null && q.moveToFirst();
    } catch (Exception e) {
      return false;
    }
  }

  File image(String name, int color) throws Exception {
    File f = new File(c.getCacheDir(), name + ".png");
    Bitmap b = Bitmap.createBitmap(180, 240, Bitmap.Config.ARGB_8888);
    b.eraseColor(color);
    try (OutputStream out = new FileOutputStream(f)) {
      b.compress(Bitmap.CompressFormat.PNG, 100, out);
    }
    b.recycle();
    return f;
  }

  @org.junit.Before
  public void providerPermission() throws Exception {
    FixtureAccess.grant(
        InstrumentationRegistry.getInstrumentation().getTargetContext(),
        android.provider.DocumentsContract.buildTreeDocumentUri(
            "org.folio.score.test.documents", "root"));
  }

  @Test
  public void imageSingleFileLocationsCategoriesAndManagedDeletion() throws Exception {
    String run = "org12-" + UUID.randomUUID();
    Uri fixture =
        DocumentsContract.createDocument(
            resolver, root(), DocumentsContract.Document.MIME_TYPE_DIR, run);
    Uri tree =
        DocumentsContract.buildTreeDocumentUri(
            fixture.getAuthority(), DocumentsContract.getDocumentId(fixture));
    FixtureAccess.grant(c, tree);
    LinkedDirectories directories = new LinkedDirectories(c, store);
    var linked = directories.attach(tree, "");
    File first = image(run + "-1", Color.WHITE), second = image(run + "-2", Color.LTGRAY);
    String catA = UUID.randomUUID().toString(), catB = UUID.randomUUID().toString();
    List<Uri> cleanup = new ArrayList<>();
    List<String> scores = new ArrayList<>();
    store.addCategory(catA, "Study");
    store.addCategory(catB, "Performance");
    try {
      directories.createFolder(linked.folder, "A");
      directories.createFolder(linked.folder, "B");
      var a =
          directories.links().stream()
              .filter(l -> l.root.equals(linked.root) && store.path(l.folder).endsWith(" / A"))
              .findFirst()
              .orElseThrow();
      var b =
          directories.links().stream()
              .filter(l -> l.root.equals(linked.root) && store.path(l.folder).endsWith(" / B"))
              .findFirst()
              .orElseThrow();
      cleanup.add(a.uri());
      cleanup.add(b.uri());
      Score score =
          new ScoreImporter(c, store)
              .importImages(List.of(Uri.fromFile(second), Uri.fromFile(first)), run, "");
      scores.add(score.id);
      assertTrue(new File(store.directory(score.id), "source.cbz").isFile());
      assertEquals(2, score.pages);
      store.setCategories(score.id, List.of(catA, catB));
      score = store.get(score.id);
      store.saveInk(score.id, 0, "[]");
      store.toggleBookmark(score.id, 1);
      directories.move(score, a.folder);
      Uri old = Uri.parse(score.sourceUri);
      assertTrue(exists(old));
      assertTrue(score.sourceName.endsWith(".cbz"));
      directories.move(score, b.folder);
      assertFalse(exists(old));
      assertTrue(exists(Uri.parse(score.sourceUri)));
      assertEquals(Set.of(catA, catB), store.get(score.id).categories);
      assertTrue(store.bookmarks(score.id).contains(1));
      store.deleteCategory(catA);
      score = store.get(score.id);
      assertEquals(Set.of(catB), score.categories);
      old = Uri.parse(score.sourceUri);
      directories.move(score, "");
      assertFalse(exists(old));
      assertEquals("", score.sourceUri);
      assertTrue(ImageScoreFile.source(store, score).isFile());
      directories.move(score, a.folder);
      Uri kept = Uri.parse(score.sourceUri);
      directories.deleteScore(score, false);
      assertTrue(exists(kept));
      assertNull(store.get(score.id));
      assertFalse(store.directory(score.id).exists());
      var scan = directories.scan(linked, x -> {});
      assertEquals(scan.failures.toString(), 1, scan.added);
      Score imported =
          store.scores().stream()
              .filter(x -> x.sourceUri.equals(kept.toString()))
              .findFirst()
              .orElseThrow();
      scores.add(imported.id);
      assertEquals(2, imported.pages);
      try (PageSource source = new PageSource(store.directory(imported.id), imported)) {
        Bitmap page = source.render(1, 200);
        assertNotNull(page);
        page.recycle();
      }
      directories.deleteScore(imported, true);
      assertFalse(exists(kept));
      assertFalse(store.directory(imported.id).exists());
    } finally {
      for (String id : scores) {
        store.delete(id);
        SafeFiles.deleteTree(store.root(), store.directory(id));
      }
      store.deleteCategory(catA);
      store.deleteCategory(catB);
      first.delete();
      second.delete();
      for (var l : directories.links())
        if (l.root.equals(linked.root))
          store.getWritableDatabase().delete("folders", "id=?", new String[] {l.folder});
      for (Uri uri : cleanup) if (exists(uri)) DocumentsContract.deleteDocument(resolver, uri);
      if (exists(fixture)) DocumentsContract.deleteDocument(resolver, fixture);
    }
  }

  @Test
  public void multipleCategoriesBackupAndReadingMergeKeepMemberships() throws Exception {
    String run = "categories12-" + UUID.randomUUID();
    File image = image(run, Color.WHITE);
    Score score = new ScoreImporter(c, store).importImages(List.of(Uri.fromFile(image)), run, "");
    String a = UUID.randomUUID().toString(), b = UUID.randomUUID().toString();
    store.addCategory(a, "Backup A");
    store.addCategory(b, "Backup B");
    Set<String> before = new HashSet<>();
    for (Score s : store.scores()) before.add(s.id);
    Set<String> oldCats = new HashSet<>();
    for (var f : store.categories()) oldCats.add(f.id());
    try {
      store.setCategories(score.id, Set.of(a, b));
      Score snapshot = score.copy();
      snapshot.bpm = 111;
      store.saveReading(snapshot);
      assertEquals(Set.of(a, b), store.get(score.id).categories);
      var geometry = new org.folio.score.structure.ScoreStructure();
      geometry.measures.add(
          new org.folio.score.structure.ScoreStructure.Measure(0, 0, .1f, .2f, .9f, .4f));
      geometry.reviewed = true;
      java.nio.file.Files.write(
          new File(store.directory(score.id), "structure.json").toPath(),
          geometry.json().getBytes(java.nio.charset.StandardCharsets.UTF_8));
      ByteArrayOutputStream zip = new ByteArrayOutputStream();
      LibraryArchive.backup(store, zip);
      LibraryArchive.restore(c, store, new ByteArrayInputStream(zip.toByteArray()));
      Score restored =
          store.scores().stream()
              .filter(s -> s.title.equals(run) && !s.id.equals(score.id))
              .findFirst()
              .orElseThrow();
      assertEquals("", restored.folder);
      assertEquals("", restored.sourceUri);
      assertEquals(3, restored.categories.size());
      assertFalse(restored.categories.contains(a));
      assertEquals(111, restored.bpm);
      var restoredGeometry =
          org.folio.score.structure.ScoreStructure.parse(
              new String(
                  java.nio.file.Files.readAllBytes(
                      new File(store.directory(restored.id), "structure.json").toPath()),
                  java.nio.charset.StandardCharsets.UTF_8),
              restored.pages);
      assertTrue(restoredGeometry.reviewed);
      assertEquals(1, restoredGeometry.measures.size());
      store.setCategories(score.id, Set.of(b));
      assertEquals(Set.of(b), store.get(score.id).categories);
      store.deleteCategory(b);
      assertTrue(store.get(score.id).categories.isEmpty());
      assertTrue(store.directory(score.id).exists());
    } finally {
      for (Score s : store.scores())
        if (!before.contains(s.id) || s.id.equals(score.id)) {
          store.delete(s.id);
          SafeFiles.deleteTree(store.root(), store.directory(s.id));
        }
      for (var f : store.categories())
        if (!oldCats.contains(f.id()) || f.id().equals(a) || f.id().equals(b))
          store.deleteCategory(f.id());
      image.delete();
    }
  }

  private Uri pdf(Uri parent, String name) throws Exception {
    Uri uri = DocumentsContract.createDocument(resolver, parent, "application/pdf", name);
    android.graphics.pdf.PdfDocument pdf = new android.graphics.pdf.PdfDocument();
    try {
      var p =
          pdf.startPage(
              new android.graphics.pdf.PdfDocument.PageInfo.Builder(200, 300, 1).create());
      p.getCanvas().drawColor(Color.WHITE);
      pdf.finishPage(p);
      try (OutputStream out = resolver.openOutputStream(uri, "wt")) {
        pdf.writeTo(out);
      }
    } finally {
      pdf.close();
    }
    return uri;
  }

  @Test
  public void unmanagedCopiesManagedMovesAndCollisionsKeepSources() throws Exception {
    String run = "boundary12-" + UUID.randomUUID();
    Uri fixture =
        DocumentsContract.createDocument(
            resolver, root(), DocumentsContract.Document.MIME_TYPE_DIR, run);
    Uri managed =
        DocumentsContract.createDocument(
            resolver, fixture, DocumentsContract.Document.MIME_TYPE_DIR, "Managed");
    Uri tree =
        DocumentsContract.buildTreeDocumentUri(
            managed.getAuthority(), DocumentsContract.getDocumentId(managed));
    FixtureAccess.grant(c, tree);
    LinkedDirectories dirs = new LinkedDirectories(c, store);
    var linked = dirs.attach(tree, "");
    List<Uri> cleanup = new ArrayList<>();
    List<String> ids = new ArrayList<>();
    try {
      dirs.createFolder(linked.folder, "A");
      dirs.createFolder(linked.folder, "B");
      var a =
          dirs.links().stream()
              .filter(l -> l.root.equals(linked.root) && store.path(l.folder).endsWith(" / A"))
              .findFirst()
              .orElseThrow();
      var b =
          dirs.links().stream()
              .filter(l -> l.root.equals(linked.root) && store.path(l.folder).endsWith(" / B"))
              .findFirst()
              .orElseThrow();
      cleanup.add(a.uri());
      cleanup.add(b.uri());
      Uri original = pdf(fixture, "unmanaged.pdf");
      cleanup.add(0, original);
      Score copied = dirs.importInto(original, a.folder);
      ids.add(copied.id);
      assertTrue(exists(original));
      assertTrue(exists(Uri.parse(copied.sourceUri)));
      dirs.deleteScore(copied, true);
      assertTrue(exists(original));
      Uri source = pdf(a.uri(), "managed.pdf");
      Score moved = dirs.importInto(source, b.folder);
      ids.add(moved.id);
      assertFalse(exists(source));
      assertTrue(exists(Uri.parse(moved.sourceUri)));
      Uri collision = pdf(a.uri(), "managed.pdf");
      cleanup.add(0, collision);
      int count = store.scores().size();
      try {
        dirs.importInto(collision, b.folder);
        fail("Same name must not overwrite");
      } catch (IOException expected) {
      }
      assertEquals(count, store.scores().size());
      assertTrue(exists(collision));
      assertTrue(exists(Uri.parse(moved.sourceUri)));
      Score forged = moved.copy();
      forged.sourceUri = original.toString();
      try {
        dirs.deleteScore(forged, true);
        fail("Unmanaged URI must not be deleted");
      } catch (IOException expected) {
      }
      assertTrue(exists(original));
      assertNotNull(store.get(moved.id));
      dirs.deleteScore(moved, true);
    } finally {
      for (String id : ids) {
        store.delete(id);
        SafeFiles.deleteTree(store.root(), store.directory(id));
      }
      for (var l : dirs.links())
        if (l.root.equals(linked.root))
          store.getWritableDatabase().delete("folders", "id=?", new String[] {l.folder});
      for (Uri uri : cleanup) if (exists(uri)) DocumentsContract.deleteDocument(resolver, uri);
      if (exists(managed)) DocumentsContract.deleteDocument(resolver, managed);
      if (exists(fixture)) DocumentsContract.deleteDocument(resolver, fixture);
    }
  }
}
