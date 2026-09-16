package org.folio.score.data;

import android.content.Context;
import android.graphics.*;
import android.graphics.pdf.PdfDocument;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;
import org.folio.score.importer.SafeFiles;
import org.folio.score.reader.*;
import org.json.*;

public final class LibraryArchive {
  private static final long MAX_BACKUP = 4L * 1024 * 1024 * 1024;

  public static void backup(LibraryStore store, OutputStream output) throws Exception {
    byte[] metadata = store.exportMetadata().toString().getBytes(StandardCharsets.UTF_8);
    if (metadata.length > 8 * 1024 * 1024) throw new IOException("批注元数据超过首版备份上限 8 MB");
    long size = metadata.length;
    int count = 1;
    for (Score s : store.scores()) {
      File[] files = store.directory(s.id).listFiles();
      if (files != null)
        for (File f : files)
          if (f.isFile()) {
            size += f.length();
            count++;
          }
    }
    if (size > MAX_BACKUP || count > 10000) throw new IOException("谱库超过首版备份上限：4 GB 或 10000 个文件");
    try (ZipOutputStream zip = new ZipOutputStream(output)) {
      zip.putNextEntry(new ZipEntry("library.json"));
      zip.write(metadata);
      zip.closeEntry();
      for (Score s : store.scores()) {
        File[] files = store.directory(s.id).listFiles();
        if (files == null) continue;
        for (File f : files)
          if (f.isFile() && !Files.isSymbolicLink(f.toPath())) {
            zip.putNextEntry(new ZipEntry("scores/" + s.id + "/" + f.getName()));
            try (InputStream in = new FileInputStream(f)) {
              SafeFiles.copy(in, zip, SafeFiles.MAX_FILE);
            }
            zip.closeEntry();
          }
      }
    }
  }

  public static int restore(Context context, LibraryStore store, InputStream input)
      throws Exception {
    File staging = new File(context.getCacheDir(), "restore-" + UUID.randomUUID());
    staging.mkdirs();
    List<File> created = new ArrayList<>();
    boolean committed = false;
    try {
      long total = 0;
      int entries = 0;
      try (ZipInputStream zip = new ZipInputStream(input)) {
        ZipEntry e;
        while ((e = zip.getNextEntry()) != null) {
          if (++entries > 10000) throw new IOException("备份文件条目过多");
          File target = SafeFiles.child(staging, e.getName());
          if (e.isDirectory()) continue;
          target.getParentFile().mkdirs();
          if (target.exists()) throw new IOException("备份包含重复路径");
          try (OutputStream out = new FileOutputStream(target)) {
            total +=
                SafeFiles.copy(
                    zip,
                    out,
                    Math.min(
                        e.getName().equals("library.json") ? 8 * 1024 * 1024 : SafeFiles.MAX_FILE,
                        MAX_BACKUP - total));
          }
        }
      }
      JSONObject meta =
          new JSONObject(
              new String(
                  Files.readAllBytes(new File(staging, "library.json").toPath()),
                  StandardCharsets.UTF_8));
      if (meta.getInt("schema") != 1) throw new IOException("不支持此备份版本");
      JSONArray scores = meta.getJSONArray("scores"), folders = meta.getJSONArray("folders");
      boolean modern = meta.optInt("organization") >= 2;
      JSONArray categories = modern ? meta.optJSONArray("categories") : folders;
      if (categories == null) categories = new JSONArray();
      String rootId = UUID.randomUUID().toString();
      Map<String, String> categoryIds = new HashMap<>();
      for (int i = 0; i < categories.length(); i++)
        categoryIds.put(categories.getJSONObject(i).getString("id"), UUID.randomUUID().toString());
      var db = store.getWritableDatabase();
      db.beginTransaction();
      try {
        store.addCategory(rootId, "恢复的谱库");
        for (int i = 0; i < categories.length(); i++) {
          JSONObject f = categories.getJSONObject(i);
          store.addCategory(categoryIds.get(f.getString("id")), f.getString("name"));
        }
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < scores.length(); i++) {
          JSONObject item = scores.getJSONObject(i);
          Score s = Score.from(item);
          if (!s.id.matches("[a-zA-Z0-9_-]+") || !seen.add(s.id) || s.pages > 3000)
            throw new IOException("备份乐谱信息无效");
          File from = SafeFiles.child(staging, "scores/" + s.id);
          String id = UUID.randomUUID().toString();
          File to = store.directory(id);
          if (!from.isDirectory() || !from.renameTo(to)) throw new IOException("恢复谱面失败");
          created.add(to);
          s.id = id;
          Set<String> restored = new LinkedHashSet<>();
          if (modern) {
            for (String category : s.categories)
              if (categoryIds.containsKey(category)) restored.add(categoryIds.get(category));
          } else if (categoryIds.containsKey(s.folder)) restored.add(categoryIds.get(s.folder));
          restored.add(rootId);
          s.categories.clear();
          s.categories.addAll(restored);
          s.folder = "";
          // A backup is self-contained. Never revive external write authority on restore.
          s.sourceUri = s.sourceParent = s.sourceRoot = s.sourceName = "";
          if (!s.audio.isEmpty()
              && (!s.audio.matches("[a-zA-Z0-9._-]+") || !new File(to, s.audio).isFile()))
            throw new IOException("备份音频路径无效");
          try (PageSource source = new PageSource(to, s)) {
            if (source.count() != s.pages) throw new IOException("备份页数与 PDF 不一致");
            Bitmap b = source.render(0, 256);
            b.recycle();
          }
          if (!new File(to, "source.pdf").exists())
            for (int p = 0; p < s.pages; p++)
              if (!org.folio.score.importer.ScoreImporter.pageFile(to, p).isFile())
                throw new IOException("备份中缺少谱面页");
          store.save(s);
          JSONArray ink = item.optJSONArray("ink");
          if (ink != null)
            for (int j = 0; j < ink.length(); j++) {
              JSONObject p = ink.getJSONObject(j);
              int page = p.getInt("page");
              if (page < 0 || page >= s.pages) throw new IOException("批注页码无效");
              String data = p.getJSONArray("strokes").toString();
              Ink.decode(data);
              store.saveInk(id, page, data);
            }
          JSONArray marks = item.optJSONArray("bookmarks");
          if (marks != null)
            for (int j = 0; j < marks.length(); j++) {
              int p = marks.getInt(j);
              if (p >= 0 && p < s.pages) store.toggleBookmark(id, p);
            }
          JSONArray cues = item.optJSONArray("cues");
          if (cues != null)
            for (int j = 0; j < cues.length(); j++) {
              JSONObject p = cues.getJSONObject(j);
              if (p.getLong("time") >= 0
                  && p.getInt("position") >= 0
                  && p.getInt("position") < s.pages * 2)
                store.cue(
                    id,
                    p.getLong("time"),
                    item.optInt("turnModel", 1) < 2
                        ? p.getInt("position") / 2 * 2
                        : Math.min((s.pages - 1) * 2, p.getInt("position")));
            }
        }
        db.setTransactionSuccessful();
        committed = true;
      } finally {
        db.endTransaction();
      }
      return scores.length();
    } finally {
      if (!committed) for (File f : created) SafeFiles.deleteTree(store.root(), f);
      SafeFiles.deleteTree(context.getCacheDir(), staging);
    }
  }

  public static void annotatedPdf(LibraryStore store, Score score, OutputStream output)
      throws Exception {
    PdfDocument pdf = new PdfDocument();
    try (PageSource source = new PageSource(store.directory(score.id), score)) {
      for (int i = 0; i < score.pages; i++) {
        Bitmap b = source.render(i, 1600);
        try {
          int width = 800,
              height = Math.max(1, Math.round(width * (float) b.getHeight() / b.getWidth()));
          PdfDocument.Page p =
              pdf.startPage(new PdfDocument.PageInfo.Builder(width, height, i + 1).create());
          RectF rect = new RectF(0, 0, width, height);
          p.getCanvas().drawBitmap(b, null, rect, new Paint(Paint.FILTER_BITMAP_FLAG));
          Ink.draw(p.getCanvas(), Ink.decode(store.ink(score.id, i)), rect);
          pdf.finishPage(p);
        } finally {
          b.recycle();
        }
      }
      pdf.writeTo(output);
    } finally {
      pdf.close();
    }
  }
}
