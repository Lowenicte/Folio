package org.folio.score.importer;

import java.io.*;
import java.nio.file.Files;
import java.util.zip.*;
import org.folio.score.data.*;

/**
 * Portable image score: a standard CBZ, with ordered original image bytes and no private metadata.
 */
public final class ImageScoreFile {
  public static File ensure(LibraryStore store, Score s) throws IOException {
    File dir = store.directory(s.id), file = new File(dir, "source.cbz");
    if (file.isFile()) return file;
    File pending = new File(dir, "source.cbz.pending");
    try {
      try (ZipOutputStream zip =
          new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(pending)))) {
        zip.setLevel(0); // Image bytes are already compressed. Keep packaging latency low.
        for (int i = 0; i < s.pages; i++) {
          File page = ScoreImporter.pageFile(dir, i);
          if (!page.isFile()) throw new IOException("图片乐谱缺少第 " + (i + 1) + " 页");
          zip.putNextEntry(new ZipEntry(page.getName()));
          try (InputStream in = new FileInputStream(page)) {
            SafeFiles.copy(in, zip, SafeFiles.MAX_FILE);
          }
          zip.closeEntry();
          if (pending.length() > SafeFiles.MAX_FILE)
            throw new IOException("图片乐谱单文件超过 256 MB，请拆分曲集");
        }
      }
      if (pending.length() > SafeFiles.MAX_FILE) throw new IOException("图片乐谱单文件超过 256 MB，请拆分曲集");
      Files.move(pending.toPath(), file.toPath());
      return file;
    } finally {
      pending.delete();
    }
  }

  public static File source(LibraryStore store, Score s) throws IOException {
    File dir = store.directory(s.id);
    if (s.kind.startsWith("图片")) return ensure(store, s);
    if (s.kind.equals("PDF")) return new File(dir, "source.pdf");
    File[] originals = dir.listFiles((d, n) -> n.startsWith("original."));
    if (originals != null && originals.length == 1) return originals[0];
    throw new IOException("找不到这份乐谱的原始单文件");
  }
}
