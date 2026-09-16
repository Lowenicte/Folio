package org.folio.score.importer;

import java.io.*;
import java.nio.file.Files;

public final class SafeFiles {
  public static final long MAX_FILE = 256L * 1024 * 1024;
  public static final long MAX_ARCHIVE = 768L * 1024 * 1024;

  public static long copy(InputStream in, OutputStream out, long limit) throws IOException {
    byte[] buffer = new byte[64 * 1024];
    long total = 0;
    int n;
    while ((n = in.read(buffer)) != -1) {
      total += n;
      if (total > limit) throw new IOException("文件超过大小限制");
      out.write(buffer, 0, n);
    }
    return total;
  }

  public static File child(File root, String name) throws IOException {
    File f = new File(root, name).getCanonicalFile();
    String prefix = root.getCanonicalPath() + File.separator;
    if (!f.getPath().startsWith(prefix) || name.contains("\\") || name.startsWith("/"))
      throw new IOException("压缩包包含非法路径");
    return f;
  }

  /** Only deletes app-owned staging / score subdirectories beneath an explicit parent. */
  public static void deleteTree(File parent, File target) throws IOException {
    if (!target.getCanonicalPath().startsWith(parent.getCanonicalPath() + File.separator))
      throw new IOException("拒绝删除非谱库目录");
    if (!target.exists()) return;
    if (Files.isSymbolicLink(target.toPath())) {
      Files.delete(target.toPath());
      return;
    }
    File[] children = target.listFiles();
    if (children != null) for (File child : children) deleteTree(parent, child);
    Files.deleteIfExists(target.toPath());
  }
}
