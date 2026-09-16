package org.folio.score.importer;

import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.folio.score.data.*;
import org.folio.score.reader.PageSource;

/** Imports into a private staging directory, then commits metadata only after validation. */
public final class ScoreImporter {
  private final Context context;
  private final LibraryStore store;

  public ScoreImporter(Context context, LibraryStore store) {
    this.context = context;
    this.store = store;
  }

  public String name(Uri uri) {
    if ("file".equals(uri.getScheme()) && uri.getPath() != null)
      return new File(uri.getPath()).getName();
    try (Cursor c =
        context
            .getContentResolver()
            .query(uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
      if (c != null && c.moveToFirst()) return c.getString(0);
    } catch (Exception ignored) {
    }
    return uri.getLastPathSegment() == null ? "导入乐谱" : uri.getLastPathSegment();
  }

  public Score importFile(Uri uri, String folder) throws Exception {
    String name = name(uri), ext = extension(name), id = UUID.randomUUID().toString();
    Score score = new Score(id, stripExtension(name));
    score.folder = folder;
    File dir = store.directory(id);
    if (!dir.mkdirs()) throw new IOException("无法创建谱库目录");
    try {
      if (ext.equals("pdf")) {
        copyUri(uri, new File(dir, "source.pdf"), SafeFiles.MAX_FILE);
        try (PdfRenderer pdf =
            new PdfRenderer(
                ParcelFileDescriptor.open(
                    new File(dir, "source.pdf"), ParcelFileDescriptor.MODE_READ_ONLY))) {
          score.pages = pdf.getPageCount();
          if (score.pages < 1 || score.pages > 3000) throw new IOException("PDF 页数不在 1–3000 范围内");
        }
      } else if (ext.equals("zip") || ext.equals("cbz")) {
        score.kind = "图片包";
        File zip = new File(dir, "input.zip");
        copyUri(uri, zip, SafeFiles.MAX_FILE);
        score.pages = unpackImages(zip, dir);
        java.nio.file.Files.move(zip.toPath(), new File(dir, "source.cbz").toPath());
      } else if (isImage(name)) {
        score.kind = "图片";
        copyImage(uri, dir, 0);
      } else if (Set.of("gp", "gp3", "gp4", "gp5", "gpx", "musicxml", "xml", "mxl").contains(ext)) {
        score.kind = Set.of("xml", "musicxml", "mxl").contains(ext) ? "MusicXML" : "Guitar Pro";
        File original = new File(dir, "original." + ext);
        copyUri(uri, original, 16L * 1024 * 1024);
        GpConverter.Result result = GpConverter.convert(original, dir);
        score.pages = result.getPages();
        score.composer = result.getArtist();
        if (!result.getTitle().isBlank()) score.title = result.getTitle();
        if (result.getTempo() >= 20 && result.getTempo() <= 300) {
          score.bpm = result.getTempo();
          score.tempoDetected = true;
          score.tempoStatus = "结构化乐谱速度";
          score.tempoEvidence = "BPM " + result.getTempo();
        }
      } else throw new IOException("暂不支持此格式。请选择 PDF、JPG/PNG/WebP、ZIP/CBZ 或 Guitar Pro / MusicXML");
      if (score.kind.startsWith("图片")) ImageScoreFile.ensure(store, score);
      finish(score, dir);
      return score;
    } catch (Exception e) {
      SafeFiles.deleteTree(store.root(), dir);
      throw e;
    }
  }

  public Score importImages(List<Uri> uris, String title, String folder) throws Exception {
    if (uris.isEmpty() || uris.size() > 500) throw new IOException("一次可合并 1–500 张图片");
    Score s = new Score(UUID.randomUUID().toString(), title);
    s.folder = folder;
    s.kind = "图片包";
    File dir = store.directory(s.id);
    dir.mkdirs();
    try {
      List<Uri> sorted = new ArrayList<>(uris);
      Map<Uri, String> names = new HashMap<>();
      for (Uri u : sorted) names.put(u, name(u));
      sorted.sort((a, b) -> new NaturalOrder().compare(names.get(a), names.get(b)));
      int i = 0;
      long total = 0;
      for (Uri u : sorted) {
        total += copyImage(u, dir, i++);
        if (total > SafeFiles.MAX_ARCHIVE) throw new IOException("图片合计超过 768 MB");
      }
      s.pages = i;
      ImageScoreFile.ensure(store, s);
      finish(s, dir);
      return s;
    } catch (Exception e) {
      SafeFiles.deleteTree(store.root(), dir);
      throw e;
    }
  }

  private long copyImage(Uri uri, File dir, int page) throws IOException {
    File raw = new File(dir, "raw-image");
    copyUri(uri, raw, SafeFiles.MAX_FILE);
    long bytes = raw.length();
    normalize(raw, pageFile(dir, page));
    java.nio.file.Files.delete(raw.toPath());
    return bytes;
  }

  private void normalize(File raw, File out) throws IOException {
    Bitmap b = PageSource.image(raw, 2400);
    b.recycle();
    // The internal filename is opaque. Keep original bytes and EXIF; decode by file signature.
    java.nio.file.Files.copy(raw.toPath(), out.toPath());
  }

  public static File pageFile(File dir, int page) {
    return new File(dir, String.format(Locale.ROOT, "page-%04d.jpg", page));
  }

  private int unpackImages(File file, File dir) throws IOException {
    try (ZipFile zip = new ZipFile(file)) {
      if (zip.size() > 2000) throw new IOException("压缩包条目过多");
      List<? extends ZipEntry> entries = Collections.list(zip.entries());
      List<ZipEntry> images = new ArrayList<>();
      for (ZipEntry e : entries) {
        SafeFiles.child(dir, e.getName());
        if (!e.isDirectory() && !e.getName().startsWith("__MACOSX/") && isImage(e.getName()))
          images.add(e);
      }
      images.sort((a, b) -> new NaturalOrder().compare(a.getName(), b.getName()));
      if (images.isEmpty() || images.size() > 500)
        throw new IOException("图片包须包含 1–500 张 JPG、PNG 或 WebP");
      long total = 0;
      int page = 0;
      for (ZipEntry e : images) {
        File raw = new File(dir, "raw-image");
        try (InputStream in = zip.getInputStream(e);
            OutputStream out = new FileOutputStream(raw)) {
          total +=
              SafeFiles.copy(in, out, Math.min(SafeFiles.MAX_FILE, SafeFiles.MAX_ARCHIVE - total));
        }
        normalize(raw, pageFile(dir, page++));
        java.nio.file.Files.delete(raw.toPath());
      }
      return page;
    }
  }

  private void finish(Score s, File dir) throws Exception {
    try (PageSource pages = new PageSource(dir, s)) {
      Bitmap first = pages.render(0, 1000);
      try {
        float thumbnailScale = Math.min(300f / first.getWidth(), 480f / first.getHeight());
        Bitmap thumb =
            Bitmap.createScaledBitmap(
                first,
                Math.max(1, Math.round(first.getWidth() * thumbnailScale)),
                Math.max(1, Math.round(first.getHeight() * thumbnailScale)),
                true);
        try (OutputStream out = new FileOutputStream(new File(dir, "cover.jpg"))) {
          thumb.compress(Bitmap.CompressFormat.JPEG, 82, out);
        }
        if (thumb != first) thumb.recycle();

      } finally {
        first.recycle();
      }
    }
    if (!s.tempoDetected) {
      TempoResult result = TempoScanner.scan(context, dir, s);
      s.tempoStatus = result.status;
      s.tempoEvidence = result.evidence;
      if (result.bpm > 0) {
        s.bpm = result.bpm;
        s.tempoDetected = true;
      }
    }
    store.save(s);
  }

  public void copyUri(Uri uri, File output, long limit) throws IOException {
    try (InputStream in = context.getContentResolver().openInputStream(uri);
        OutputStream out = new FileOutputStream(output)) {
      if (in == null) throw new IOException("无法读取文件");
      SafeFiles.copy(in, out, limit);
    }
  }

  public static String extension(String name) {
    int i = name.lastIndexOf('.');
    return i < 0 ? "" : name.substring(i + 1).toLowerCase(Locale.ROOT);
  }

  public static String stripExtension(String name) {
    int i = name.lastIndexOf('.');
    return i <= 0 ? name : name.substring(0, i);
  }

  public static boolean isImage(String name) {
    return Set.of("png", "jpg", "jpeg", "webp").contains(extension(name));
  }
}
