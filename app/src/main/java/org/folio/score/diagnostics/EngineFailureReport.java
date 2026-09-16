// SPDX-License-Identifier: Apache-2.0
package org.folio.score.diagnostics;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import org.folio.omr.mobile.MobileRuntime;
import org.json.JSONObject;

/** One bounded, app-private failure summary, independent of high-volume performance recording. */
public final class EngineFailureReport {
  private static final int LIMIT = 96 * 1024;

  private static AtomicFile file(Context context) {
    return new AtomicFile(new File(context.getNoBackupFilesDir(), "last-engine-failure.json"));
  }

  public static void capture(
      Context context,
      MobileRuntime.Installation runtime,
      File job,
      File log,
      String phase,
      int code,
      int heapMb,
      long elapsed) {
    try {
      ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
      ((ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(memory);
      JSONObject report =
          new JSONObject()
              .put("schema", 1)
              .put("utc_ms", System.currentTimeMillis())
              .put("version", Diagnostics.version(context))
              .put("phase", phase)
              .put("exit_code", code)
              .put("sdk", Build.VERSION.SDK_INT)
              .put("os_release", Build.VERSION.RELEASE)
              .put("manufacturer", Build.MANUFACTURER)
              .put("model", Build.MODEL)
              .put("abi", runtime.abi())
              .put("runtime", runtime.id())
              .put("heap_mb", heapMb)
              .put("page_size", android.system.Os.sysconf(android.system.OsConstants._SC_PAGESIZE))
              .put("available_memory_mb", memory.availMem / (1024 * 1024))
              .put("total_memory_mb", memory.totalMem / (1024 * 1024))
              .put("duration_ms", elapsed)
              .put("launcher_and_java", NativeFailureLog.read(log))
              .put("jvm_fatal", NativeFailureLog.read(new File(job, "jvm-error.log")));
      if (Build.VERSION.SDK_INT >= 31) report.put("soc", Build.SOC_MODEL);
      File progress = new File(job, "progress.json");
      if (progress.isFile() && progress.length() < 4096) {
        JSONObject p =
            new JSONObject(
                new String(
                    java.nio.file.Files.readAllBytes(progress.toPath()), StandardCharsets.UTF_8));
        report.put("last_stage", p.optString("stage")).put("last_page", p.optInt("page"));
      }
      String pid = NativeFailureLog.pid(log);
      report.put("native_pid", pid);
      if (!pid.isEmpty()) {
        try {
          report.put("platform_native", nativeLog(job, pid));
        } catch (Exception unavailable) {
          report.put("platform_native", "Unavailable: " + unavailable.getClass().getSimpleName());
        }
      }
      report.put(
          "note",
          "Only the most recent failure is retained; no score pixels, OCR text, environment or heap"
              + " dumps.");
      save(context, report.toString(2).getBytes(StandardCharsets.UTF_8));
    } catch (Exception error) {
      Diagnostics.failure("engine_failure_report", error);
    }
  }

  private static String nativeLog(File job, String pid) throws Exception {
    File output = new File(job, "platform-native.log");
    Process process =
        new ProcessBuilder(
                "/system/bin/logcat",
                "-d",
                "-t",
                "200",
                "--pid=" + pid,
                "-b",
                "crash",
                "-b",
                "main",
                "-v",
                "brief")
            .redirectErrorStream(true)
            .redirectOutput(output)
            .start();
    try {
      if (!process.waitFor(2, TimeUnit.SECONDS)) return "Platform log unavailable: timeout";
      String result = NativeFailureLog.read(output);
      return result.isEmpty()
          ? "No readable native signature; device log access may be restricted"
          : result;
    } finally {
      if (process.isAlive()) process.destroyForcibly();
    }
  }

  static synchronized void save(Context context, byte[] bytes) throws IOException {
    if (bytes.length > LIMIT) throw new IOException("Failure report exceeds limit");
    AtomicFile target = file(context);
    FileOutputStream output = null;
    try {
      output = target.startWrite();
      output.write(bytes);
      target.finishWrite(output);
    } catch (IOException failure) {
      if (output != null) target.failWrite(output);
      throw failure;
    }
  }

  public static synchronized byte[] read(Context context) throws IOException {
    AtomicFile target = file(context);
    if (!target.getBaseFile().exists()) return null;
    if (target.getBaseFile().length() > LIMIT) throw new IOException("Invalid failure report size");
    return target.readFully();
  }

  public static synchronized void clear(Context context) {
    file(context).delete();
  }
}
