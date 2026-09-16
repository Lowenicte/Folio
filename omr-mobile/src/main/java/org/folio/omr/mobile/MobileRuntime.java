// SPDX-License-Identifier: Apache-2.0
package org.folio.omr.mobile;

import android.content.Context;
import android.os.Build;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.ZipInputStream;
import org.json.JSONObject;

/** Own-process host for the embedded Android OpenJDK. No desktop or network service. */
public final class MobileRuntime {
  public static final class Installation {
    private final File root;
    private final String abi, id;

    private Installation(File root, String abi, String id) {
      this.root = root;
      this.abi = abi;
      this.id = id;
    }

    public File root() {
      return root;
    }

    public String abi() {
      return abi;
    }

    public String id() {
      return id;
    }
  }

  public static synchronized Installation install(Context context) throws Exception {
    // Preserve the host app's 16 KiB compatibility. This pinned JRE itself still uses 4 KiB ELF
    // pages.
    if (android.system.Os.sysconf(android.system.OsConstants._SC_PAGESIZE) != 4096)
      throw new IOException("本机识谱组件暂不支持此设备的 16 KB 内存页；仍可导入 Audiveris 分析文件");
    String abi =
        Arrays.stream(Build.SUPPORTED_ABIS)
            .filter(a -> a.equals("arm64-v8a") || a.equals("x86_64"))
            .findFirst()
            .orElseThrow(() -> new IOException("Audiveris requires a 64-bit Android runtime"));
    JSONObject manifest;
    try (InputStream in = context.getAssets().open("omr-mobile/manifest.json")) {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      byte[] buffer = new byte[8192];
      for (int n; (n = in.read(buffer)) >= 0; ) bytes.write(buffer, 0, n);
      manifest = new JSONObject(bytes.toString("UTF-8"));
    }
    String id = manifest.getString("id");
    if (!id.matches("[a-f0-9]{64}")) throw new IOException("Invalid runtime identity");
    File parent = new File(context.getNoBackupFilesDir(), "omr-runtimes");
    File destination = new File(parent, id + "-" + abi);
    if (new File(destination, "READY").isFile()) return new Installation(destination, abi, id);
    if (!parent.isDirectory() && !parent.mkdirs())
      throw new IOException("Cannot create runtime folder");
    if (parent.getUsableSpace() < 400L * 1024 * 1024) throw new IOException("识谱组件需要至少 400 MB 可用空间");
    File staging = new File(parent, ".install-" + UUID.randomUUID());
    if (!staging.mkdir()) throw new IOException("Cannot stage runtime");
    try {
      for (String archive : new String[] {"common.zip", abi + ".zip"}) {
        File packed = new File(staging, archive);
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        try (InputStream in = context.getAssets().open("omr-mobile/" + archive);
            OutputStream out = new FileOutputStream(packed)) {
          byte[] buffer = new byte[65536];
          for (int n; (n = in.read(buffer)) >= 0; ) {
            out.write(buffer, 0, n);
            hash.update(buffer, 0, n);
          }
        }
        if (!hex(hash.digest()).equals(manifest.getJSONObject("archives").getString(archive)))
          throw new IOException("识谱组件校验失败：" + archive);
        unpack(packed, staging);
        if (!packed.delete()) throw new IOException("Cannot remove staged archive");
      }
      File fonts = new File(staging, "jre/lib/fontconfig.properties");
      String fontConfig = new String(Files.readAllBytes(fonts.toPath()), StandardCharsets.UTF_8);
      Files.write(
          fonts.toPath(),
          fontConfig
              .replace(
                  "__FOLIO_FONT_DIR__", new File(destination, "jre/lib/fonts").getAbsolutePath())
              .getBytes(StandardCharsets.UTF_8));
      Files.write(new File(staging, "READY").toPath(), id.getBytes(StandardCharsets.UTF_8));
      if (!staging.renameTo(destination)) throw new IOException("Cannot activate runtime");
      return new Installation(destination, abi, id);
    } finally {
      if (staging.exists()) deleteTree(staging);
    }
  }

  public static Process start(
      Context context,
      Installation runtime,
      File work,
      int heapMb,
      String mainClass,
      List<String> arguments,
      File log)
      throws IOException {
    return launch(context, runtime, work, heapMb, mainClass, arguments, log);
  }

  /** Same JVM/native setup without opening a score or loading recognition classes. */
  public static Process probe(
      Context context, Installation runtime, File work, int heapMb, File log) throws IOException {
    return launch(context, runtime, work, heapMb, null, List.of(), log);
  }

  private static Process launch(
      Context context,
      Installation runtime,
      File work,
      int heapMb,
      String mainClass,
      List<String> arguments,
      File log)
      throws IOException {
    if (!work.isDirectory() && !work.mkdirs())
      throw new IOException("Cannot create recognition folder");
    File jre = new File(runtime.root(), "jre"), libraries = new File(runtime.root(), "ocr-libs");
    File launcher = new File(context.getApplicationInfo().nativeLibraryDir, "libfoliojava.so");
    if (!launcher.isFile() || !launcher.canExecute())
      throw new IOException("Android Java launcher is unavailable");
    List<String> command =
        new ArrayList<>(
            List.of(
                launcher.getAbsolutePath(),
                "-Xmx" + heapMb + "m",
                "-XX:ErrorFile=" + new File(work, "jvm-error.log").getAbsolutePath(),
                "-Djava.awt.headless=true",
                "-Dsun.awt.fontconfig="
                    + new File(jre, "lib/fontconfig.properties").getAbsolutePath(),
                "-Dsun.java2d.uiScale=1",
                "-Djava.io.tmpdir=" + work.getAbsolutePath(),
                "-Duser.home=" + work.getAbsolutePath(),
                "-Djava.library.path=" + libraries.getAbsolutePath(),
                "-Dorg.bytedeco.javacpp.platform=android-"
                    + (runtime.abi().equals("arm64-v8a") ? "arm64" : "x86_64"),
                "-cp",
                new File(runtime.root(), "app").getAbsolutePath() + "/*"));
    command.add(mainClass == null ? "-version" : mainClass);
    command.addAll(arguments);
    ProcessBuilder builder =
        new ProcessBuilder(command).directory(work).redirectErrorStream(true).redirectOutput(log);
    Map<String, String> env = builder.environment();
    env.put("JAVA_HOME", jre.getAbsolutePath());
    // JLI checks that libjvm's directory is FIRST; otherwise it re-execs a JRE/bin/java path.
    env.put(
        "LD_LIBRARY_PATH",
        new File(jre, "lib/server")
            + ":"
            + new File(jre, "lib")
            + ":"
            + libraries.getAbsolutePath());
    env.put("TESSDATA_PREFIX", new File(runtime.root(), "tessdata").getAbsolutePath());
    env.put("XDG_CONFIG_HOME", new File(work, "config").getAbsolutePath());
    env.put("XDG_DATA_HOME", new File(work, "data").getAbsolutePath());
    env.put("XDG_CACHE_HOME", new File(work, "cache").getAbsolutePath());
    return builder.start();
  }

  private static void unpack(File archive, File destination) throws IOException {
    String prefix = destination.getCanonicalPath() + File.separator;
    long total = 0;
    try (ZipInputStream zip =
        new ZipInputStream(new BufferedInputStream(new FileInputStream(archive)))) {
      for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
        File target = new File(destination, entry.getName());
        if (!target.getCanonicalPath().startsWith(prefix))
          throw new IOException("Invalid archive path");
        if (entry.isDirectory()) {
          if (!target.isDirectory() && !target.mkdirs())
            throw new IOException("Cannot create folder");
          continue;
        }
        if (!target.getParentFile().isDirectory() && !target.getParentFile().mkdirs())
          throw new IOException("Cannot create folder");
        try (OutputStream out = new FileOutputStream(target)) {
          byte[] buffer = new byte[65536];
          for (int n; (n = zip.read(buffer)) >= 0; ) {
            total += n;
            if (total > 512L * 1024 * 1024)
              throw new IOException("Runtime archive exceeds size limit");
            out.write(buffer, 0, n);
          }
        }
      }
    }
  }

  private static String hex(byte[] bytes) {
    StringBuilder out = new StringBuilder();
    for (byte b : bytes) out.append(String.format(Locale.ROOT, "%02x", b & 255));
    return out.toString();
  }

  private static void deleteTree(File directory) throws IOException {
    // Only called on a freshly generated installation staging directory, never a library folder.
    File[] children = directory.listFiles();
    if (children != null)
      for (File child : children) {
        if (child.isDirectory()) deleteTree(child);
        else if (!child.delete()) throw new IOException("Cannot clean staging file");
      }
    if (!directory.delete()) throw new IOException("Cannot clean staging folder");
  }
}
