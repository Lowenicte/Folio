package org.folio.score.data;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.Consumer;
import org.folio.score.importer.*;

/** SAF directory links; all calls run on the application's serial I/O executor. */
public final class LinkedDirectories {
  public static final class Link {
    public final String folder, tree, document, root;

    Link(String folder, String tree, String document, String root) {
      this.folder = folder;
      this.tree = tree;
      this.document = document;
      this.root = root;
    }

    public Uri uri() {
      return Uri.parse(document);
    }
  }

  public static final class Entry {
    public final Uri uri, parent;
    public final String name, mime;
    public final int flags;

    Entry(Uri uri, Uri parent, String name, String mime, int flags) {
      this.uri = uri;
      this.parent = parent;
      this.name = name;
      this.mime = mime;
      this.flags = flags;
    }
  }

  public static final class ScanResult {
    public int added, existing;
    public final List<String> failures = new ArrayList<>();

    public String summary() {
      return "新增 "
          + added
          + " 份 · 已有 "
          + existing
          + " 份"
          + (failures.isEmpty() ? "" : " · " + failures.size() + " 项未完成");
    }
  }

  private final Context context;
  private final ContentResolver resolver;
  private final LibraryStore store;

  public LinkedDirectories(Context context, LibraryStore store) {
    this.context = context;
    this.resolver = context.getContentResolver();
    this.store = store;
  }

  public List<Link> links() {
    List<Link> result = new ArrayList<>();
    try (Cursor c =
        store
            .getReadableDatabase()
            .rawQuery("SELECT folder,tree,document,root FROM directory_links", null)) {
      while (c.moveToNext())
        result.add(new Link(c.getString(0), c.getString(1), c.getString(2), c.getString(3)));
    }
    return result;
  }

  public Link link(String folder) {
    for (Link l : links()) if (l.folder.equals(folder)) return l;
    return null;
  }

  private void saveLink(Link link) {
    ContentValues v = new ContentValues();
    v.put("folder", link.folder);
    v.put("tree", link.tree);
    v.put("document", link.document);
    v.put("root", link.root);
    store.getWritableDatabase().insertOrThrow("directory_links", null, v);
  }

  public List<Entry> children(Uri tree, Uri parent) throws IOException {
    Uri query =
        DocumentsContract.buildChildDocumentsUriUsingTree(
            tree, DocumentsContract.getDocumentId(parent));
    List<Entry> result = new ArrayList<>();
    try (Cursor c =
        resolver.query(
            query,
            new String[] {
              Document.COLUMN_DOCUMENT_ID,
              Document.COLUMN_DISPLAY_NAME,
              Document.COLUMN_MIME_TYPE,
              Document.COLUMN_FLAGS
            },
            null,
            null,
            null)) {
      if (c == null) throw new IOException("目录不可访问，请重新关联授权");
      while (c.moveToNext())
        result.add(
            new Entry(
                DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)),
                parent,
                c.getString(1),
                c.getString(2),
                c.getInt(3)));
    }
    result.sort((a, b) -> new NaturalOrder().compare(a.name, b.name));
    return result;
  }

  public Link attach(Uri tree, String parentFolder) throws Exception {
    Uri document =
        DocumentsContract.buildDocumentUriUsingTree(
            tree, DocumentsContract.getTreeDocumentId(tree));
    for (Link l : links()) if (identity(l.uri()).equals(identity(document))) return l;
    // Nested grants would duplicate the same files under different root categories.
    for (Link l : links())
      if (l.folder.equals(l.root)) {
        if (isWithin(l.uri(), document) || isWithin(document, l.uri()))
          throw new IOException("该目录与已管理目录重叠，请在现有目录中重新扫描");
      }
    String name = new ScoreImporter(context, store).name(document),
        id = UUID.randomUUID().toString();
    var db = store.getWritableDatabase();
    db.beginTransaction();
    try {
      store.addFolder(new LibraryStore.Folder(id, "", name));
      Link link = new Link(id, tree.toString(), document.toString(), id);
      saveLink(link);
      db.setTransactionSuccessful();
      return link;
    } finally {
      db.endTransaction();
    }
  }

  private boolean isWithin(Uri parent, Uri child) {
    if (!Objects.equals(parent.getAuthority(), child.getAuthority())) return false;
    try {
      if (android.os.Build.VERSION.SDK_INT >= 29)
        return DocumentsContract.isChildDocument(resolver, parent, child);
      var path = DocumentsContract.findDocumentPath(resolver, child);
      return path != null && path.getPath().contains(DocumentsContract.getDocumentId(parent));
    } catch (Exception ignored) {
      return false;
    }
  }

  private static String identity(Uri uri) {
    try {
      return uri.getAuthority() + ":" + DocumentsContract.getDocumentId(uri);
    } catch (Exception ignored) {
      return uri.toString();
    }
  }

  public ScanResult scan(Link start, Consumer<String> progress) throws Exception {
    ScanResult result = new ScanResult();
    Map<String, Score> known = new HashMap<>();
    for (Score s : store.scores())
      if (!s.sourceUri.isEmpty()) known.put(identity(Uri.parse(s.sourceUri)), s);
    Map<String, Link> directories = new HashMap<>();
    for (Link l : links()) directories.put(identity(l.uri()), l);
    walk(start, known, directories, new HashSet<>(), new int[] {0}, 0, result, progress);
    return result;
  }

  private void walk(
      Link link,
      Map<String, Score> known,
      Map<String, Link> directories,
      Set<String> seen,
      int[] visited,
      int depth,
      ScanResult result,
      Consumer<String> progress)
      throws Exception {
    if (depth > 40) throw new IOException("目录超过 40 层，请选择更具体的根目录");
    if (!seen.add(identity(link.uri()))) return;
    for (Entry e : children(Uri.parse(link.tree), link.uri())) {
      if (++visited[0] > 10000) throw new IOException("扫描超过 10000 项，请选择更具体的目录");
      if (Document.MIME_TYPE_DIR.equals(e.mime)) {
        Link child = directories.get(identity(e.uri));
        if (child == null) {
          String id = UUID.randomUUID().toString();
          var db = store.getWritableDatabase();
          db.beginTransaction();
          try {
            store.addFolder(new LibraryStore.Folder(id, link.folder, e.name));
            child = new Link(id, link.tree, e.uri.toString(), link.root);
            saveLink(child);
            db.setTransactionSuccessful();
          } finally {
            db.endTransaction();
          }
          directories.put(identity(e.uri), child);
        }
        try {
          walk(child, known, directories, seen, visited, depth + 1, result, progress);
        } catch (Exception error) {
          result.failures.add(e.name + "：" + error.getMessage());
        }
      } else if (supported(e.name)) {
        if (known.containsKey(identity(e.uri))) {
          result.existing++;
          continue;
        }
        progress.accept("发现乐谱 · " + e.name);
        try {
          Score s = new ScoreImporter(context, store).importFile(e.uri, link.folder);
          bind(s, e.uri, e.parent, link, e.name);
          store.save(s);
          known.put(identity(e.uri), s);
          result.added++;
        } catch (Exception error) {
          result.failures.add(e.name + "：" + error.getMessage());
        }
      }
    }
  }

  public void createFolder(String parent, String name) throws Exception {
    if (name.contains("/") || name.contains("\\") || name.equals(".") || name.equals(".."))
      throw new IOException("分类名不能包含路径分隔符");
    Link link = link(parent);
    String id = UUID.randomUUID().toString();
    if (link == null) {
      store.addFolder(new LibraryStore.Folder(id, parent, name));
      return;
    }
    for (Entry e : children(Uri.parse(link.tree), link.uri()))
      if (e.name.equalsIgnoreCase(name)) throw new IOException("目录中已有同名文件或文件夹");
    Uri created =
        DocumentsContract.createDocument(resolver, link.uri(), Document.MIME_TYPE_DIR, name);
    if (created == null) throw new IOException("无法在此目录创建文件夹");
    var db = store.getWritableDatabase();
    db.beginTransaction();
    try {
      store.addFolder(new LibraryStore.Folder(id, parent, name));
      saveLink(new Link(id, link.tree, created.toString(), link.root));
      db.setTransactionSuccessful();
    } finally {
      db.endTransaction();
    }
  }

  public static boolean supported(String name) {
    return Set.of("pdf", "cbz", "gp", "gp3", "gp4", "gp5", "gpx", "xml", "musicxml", "mxl")
        .contains(ScoreImporter.extension(name));
  }

  private static String mime(String name) {
    String ext = ScoreImporter.extension(name);
    return ext.equals("pdf")
        ? "application/pdf"
        : ext.equals("cbz") ? "application/vnd.comicbook+zip" : "application/octet-stream";
  }

  public Link managedSource(Score s) {
    if (s.sourceUri.isEmpty() || s.sourceRoot.isEmpty()) return null;
    for (Link l : links())
      if (l.root.equals(s.sourceRoot) && l.document.equals(s.sourceParent)) return l;
    return null;
  }

  private void verifyManaged(Score s) throws Exception {
    Link l = managedSource(s);
    if (l == null) throw new IOException("原文件不在已管理目录内，不会修改它");
    for (Entry e : children(Uri.parse(l.tree), l.uri()))
      if (!Document.MIME_TYPE_DIR.equals(e.mime)
          && identity(e.uri).equals(identity(Uri.parse(s.sourceUri)))) return;
    throw new IOException("原文件已移动或目录授权失效，请重新扫描");
  }

  public void move(Score score, String folder) throws Exception {
    Link target = link(folder);
    File local = ImageScoreFile.source(store, score);
    if (!local.isFile()) throw new IOException("本机谱面副本缺失");
    if (target == null) {
      if (!folder.isEmpty()) throw new IOException("目标目录已不存在");
      if (!score.sourceUri.isEmpty()) {
        verifyManaged(score);
        // Never discard a newer external file in favour of an outdated local reading cache.
        byte[] expected;
        try (InputStream in = new FileInputStream(local)) {
          expected = copyDigest(in, null);
        }
        try (InputStream in = resolver.openInputStream(Uri.parse(score.sourceUri))) {
          if (!MessageDigest.isEqual(expected, copyDigest(in, null)))
            throw new IOException("目录中的原文件已变化，请重新导入后再移回本机");
        }
        if (!DocumentsContract.deleteDocument(resolver, Uri.parse(score.sourceUri)))
          throw new IOException("原目录文件无法移除，未完成移动");
      }
      score.sourceUri = score.sourceParent = score.sourceRoot = score.sourceName = "";
      score.folder = "";
      store.save(score);
      return;
    }
    if (score.sourceUri.isEmpty()) {
      String name = safeName(score.title) + "." + ScoreImporter.extension(local.getName());
      Uri created = copyTo(local, target, name);
      bind(score, created, target.uri(), target, new ScoreImporter(context, store).name(created));
    } else {
      verifyManaged(score);
      if (identity(Uri.parse(score.sourceParent)).equals(identity(target.uri()))) {
        score.folder = folder;
        store.save(score);
        return;
      }
      Uri moved =
          relocate(
              Uri.parse(score.sourceUri), Uri.parse(score.sourceParent), target, score.sourceName);
      bind(score, moved, target.uri(), target, new ScoreImporter(context, store).name(moved));
    }
    score.folder = folder;
    store.save(score);
  }

  public Score importInto(Uri source, String folder) throws Exception {
    for (Score old : store.scores())
      if (!old.sourceUri.isEmpty() && identity(Uri.parse(old.sourceUri)).equals(identity(source))) {
        move(old, folder);
        return old;
      }
    Score s = new ScoreImporter(context, store).importFile(source, "");
    try {
      Link sourceDirectory = locateManagedSource(source);
      if (sourceDirectory != null)
        bind(
            s,
            source,
            sourceDirectory.uri(),
            sourceDirectory,
            new ScoreImporter(context, store).name(source));
      move(s, folder);
      return s;
    } catch (Exception e) {
      store.delete(s.id);
      SafeFiles.deleteTree(store.root(), store.directory(s.id));
      throw e;
    }
  }

  /**
   * Unmanaged originals are never deleted. The optional external deletion is one exact document.
   */
  private Link locateManagedSource(Uri source) throws Exception {
    if (!DocumentsContract.isDocumentUri(context, source)) return null;
    List<Link> all = links();
    Set<String> roots = new HashSet<>();
    for (Link l : all) if (l.folder.equals(l.root) && isWithin(l.uri(), source)) roots.add(l.root);
    if (roots.isEmpty()) return null;
    for (Link l : all)
      if (roots.contains(l.root))
        for (Entry e : children(Uri.parse(l.tree), l.uri()))
          if (!Document.MIME_TYPE_DIR.equals(e.mime) && identity(e.uri).equals(identity(source)))
            return l;
    return null;
  }

  /** Deletes local files and only optionally the exact authorized external document. */
  public void deleteScore(Score s, boolean deleteManagedFile) throws Exception {
    if (!s.audio.isEmpty())
      org.folio.score.audio.PcmAudio.discard(
          context, SafeFiles.child(store.directory(s.id), s.audio));
    if (deleteManagedFile && !s.sourceUri.isEmpty()) {
      verifyManaged(s);
      if (!DocumentsContract.deleteDocument(resolver, Uri.parse(s.sourceUri)))
        throw new IOException("目录文件未删除，谱库记录保留");
    }
    SafeFiles.deleteTree(store.root(), store.directory(s.id));
    store.delete(s.id);
  }

  private Uri relocate(Uri source, Uri parent, Link target, String name) throws Exception {
    for (Entry e : children(Uri.parse(target.tree), target.uri())) {
      if (identity(e.uri).equals(identity(source))) return e.uri;
      if (e.name.equalsIgnoreCase(name))
        throw new IOException("目标目录已有「" + name + "」，请先重命名；未覆盖或移动文件");
    }
    int flags = 0;
    try (Cursor c =
        resolver.query(source, new String[] {Document.COLUMN_FLAGS}, null, null, null)) {
      if (c != null && c.moveToFirst()) flags = c.getInt(0);
    }
    if (parent != null
        && (flags & Document.FLAG_SUPPORTS_MOVE) != 0
        && Objects.equals(source.getAuthority(), target.uri().getAuthority())) {
      Uri moved = DocumentsContract.moveDocument(resolver, source, parent, target.uri());
      if (moved == null) throw new IOException("文件提供方未完成移动");
      return DocumentsContract.buildDocumentUriUsingTree(
          Uri.parse(target.tree), DocumentsContract.getDocumentId(moved));
    }
    if ((flags & Document.FLAG_SUPPORTS_DELETE) == 0)
      throw new IOException("原文件不允许移动；请从系统文件管理器移动后重新扫描目录");
    Uri created = DocumentsContract.createDocument(resolver, target.uri(), mime(name), name);
    if (created == null) throw new IOException("目标目录不可写");
    boolean committed = false;
    try {
      byte[] expected;
      try (InputStream in = resolver.openInputStream(source);
          OutputStream out = resolver.openOutputStream(created, "wt")) {
        expected = copyDigest(in, out);
      }
      try (InputStream in = resolver.openInputStream(created)) {
        if (!MessageDigest.isEqual(expected, copyDigest(in, null)))
          throw new IOException("目标文件校验失败，原文件保留");
      }
      if (!DocumentsContract.deleteDocument(resolver, source))
        throw new IOException("无法移除原文件，移动取消");
      committed = true;
      return created;
    } finally {
      if (!committed)
        try {
          DocumentsContract.deleteDocument(resolver, created);
        } catch (Exception ignored) {
        }
    }
  }

  private Uri copyTo(File file, Link target, String name) throws Exception {
    for (Entry e : children(Uri.parse(target.tree), target.uri()))
      if (e.name.equalsIgnoreCase(name)) throw new IOException("目标目录已有同名文件，请先修改乐谱标题");
    Uri created = DocumentsContract.createDocument(resolver, target.uri(), mime(name), name);
    if (created == null) throw new IOException("目标目录不可写");
    boolean ok = false;
    try {
      byte[] expected;
      try (InputStream in = new FileInputStream(file);
          OutputStream out = resolver.openOutputStream(created, "wt")) {
        expected = copyDigest(in, out);
      }
      try (InputStream in = resolver.openInputStream(created)) {
        if (!MessageDigest.isEqual(expected, copyDigest(in, null))) throw new IOException("文件校验失败");
      }
      ok = true;
      return created;
    } finally {
      if (!ok)
        try {
          DocumentsContract.deleteDocument(resolver, created);
        } catch (Exception ignored) {
        }
    }
  }

  private static byte[] copyDigest(InputStream in, OutputStream out) throws Exception {
    if (in == null) throw new IOException("无法读取文件");
    MessageDigest digest = MessageDigest.getInstance("SHA-256");
    byte[] buffer = new byte[65536];
    long size = 0;
    int n;
    while ((n = in.read(buffer)) != -1) {
      if ((size += n) > SafeFiles.MAX_FILE) throw new IOException("乐谱文件超过 256 MB");
      digest.update(buffer, 0, n);
      if (out != null) out.write(buffer, 0, n);
    }
    return digest.digest();
  }

  private static String safeName(String title) {
    return title.replaceAll("[\\\\/:*?\"<>|]", "_");
  }

  private static void bind(Score s, Uri source, Uri parent, Link target, String name) {
    s.sourceUri = source.toString();
    s.sourceParent = parent.toString();
    s.sourceRoot = target.root;
    s.sourceName = name;
  }
}
