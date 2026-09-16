// SPDX-License-Identifier: Apache-2.0
package org.folio.score.structure;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.SystemClock;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.*;
import org.folio.omr.mobile.MobileRuntime;
import org.folio.omr.protocol.ImageLimits;
import org.folio.score.data.Score;
import org.folio.score.diagnostics.Diagnostics;
import org.folio.score.diagnostics.EngineFailureReport;
import org.folio.score.reader.PageSource;
import org.json.JSONObject;

/** Runs the original engine in an Android child process; the reader retains ownership of edits. */
final class AudiverisAnalysis {
  private static final AtomicBoolean BUSY = new AtomicBoolean();

  static ScoreStructure run(
      Context context,
      File scoreDirectory,
      Score score,
      int first,
      int end,
      BooleanSupplier canceled,
      Consumer<String> progress)
      throws Exception {
    return run(context, scoreDirectory, score, first, end, canceled, progress, false);
  }

  static ScoreStructure run(
      Context context,
      File scoreDirectory,
      Score score,
      int first,
      int end,
      BooleanSupplier canceled,
      Consumer<String> progress,
      boolean detailed)
      throws Exception {
    if (!BUSY.compareAndSet(false, true)) throw new IOException("另一份乐谱正在分析，请稍后再试");
    try {
      if (detailed)
        return runAttempt(context, scoreDirectory, score, first, end, canceled, progress, true);
      try {
        return runAttempt(context, scoreDirectory, score, first, end, canceled, progress, false);
      } catch (NoMeasures lowResolution) {
        check(canceled);
        Diagnostics.event(
            "structure_engine_retry", "reason", "NO_MEASURES", "width", ImageLimits.HIGH_WIDTH);
        progress.accept("未检出小节，正在以高清谱面重试…");
        return runAttempt(context, scoreDirectory, score, first, end, canceled, progress, true);
      }
    } finally {
      BUSY.set(false);
    }
  }

  private static final class NoMeasures extends IOException {}

  private static ScoreStructure runAttempt(
      Context context,
      File scoreDirectory,
      Score score,
      int first,
      int end,
      BooleanSupplier canceled,
      Consumer<String> progress,
      boolean highResolution)
      throws Exception {
    File job = new File(context.getCacheDir(), "audiveris-" + UUID.randomUUID());
    Process process = null;
    long began = SystemClock.elapsedRealtime();
    try {
      check(canceled);
      progress.accept("正在准备本机识谱组件…");
      MobileRuntime.Installation runtime = MobileRuntime.install(context);
      check(canceled);
      if (!job.mkdirs()) throw new IOException("无法创建分析缓存");
      ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
      ((ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(memory);
      if (memory.availMem < 600L * 1024 * 1024) throw new IOException("当前可用内存不足，请关闭其他大型应用后重试");
      int heapMb = (int) Math.max(512, Math.min(1200, memory.availMem / (1024 * 1024) * .6));
      File probeLog = new File(job, "probe.log");
      progress.accept("检查本机识谱运行组件…");
      process = MobileRuntime.probe(context, runtime, job, heapMb, probeLog);
      long probeStarted = SystemClock.elapsedRealtime();
      while (!process.waitFor(100, TimeUnit.MILLISECONDS)) {
        check(canceled);
        if (SystemClock.elapsedRealtime() - probeStarted > 30000) {
          process.destroyForcibly();
          process.waitFor(2, TimeUnit.SECONDS);
          EngineFailureReport.capture(
              context,
              runtime,
              job,
              probeLog,
              "jvm_probe_timeout",
              -1,
              heapMb,
              SystemClock.elapsedRealtime() - probeStarted);
          throw new IOException("识谱运行组件启动超时，故障报告可从翻页配置导出");
        }
      }
      check(canceled);
      if (process.exitValue() != 0) {
        EngineFailureReport.capture(
            context,
            runtime,
            job,
            probeLog,
            "jvm_probe",
            process.exitValue(),
            heapMb,
            SystemClock.elapsedRealtime() - probeStarted);
        throw new IOException("识谱运行组件启动失败（" + process.exitValue() + "），故障报告可从翻页配置导出");
      }
      Diagnostics.event("structure_engine_probe", "result", "passed", "abi", runtime.abi());
      try (PageSource source = new PageSource(scoreDirectory, score)) {
        for (int page = first; page < end; page++) {
          check(canceled);
          progress.accept((highResolution ? "准备高清谱面 " : "准备谱面 ") + (page + 1) + " / " + end);
          Bitmap bitmap =
              highResolution
                  ? source.renderForAnalysis(page, ImageLimits.HIGH_WIDTH, ImageLimits.MAX_PIXELS)
                  : source.render(page, ImageLimits.NORMAL_WIDTH, ImageLimits.NORMAL_PIXELS);
          Diagnostics.event(
              "structure_engine_input",
              "page",
              page + 1,
              "width",
              bitmap.getWidth(),
              "height",
              bitmap.getHeight(),
              "high_resolution",
              highResolution);
          try (OutputStream out =
              new FileOutputStream(
                  new File(job, String.format(Locale.ROOT, "page-%04d.png", page - first)))) {
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
              throw new IOException("无法准备谱面图片");
          } finally {
            bitmap.recycle();
          }
        }
      }
      Files.write(
          new File(job, "job.json").toPath(),
          new JSONObject()
              .put("schema", 1)
              .put("pages", end - first)
              .put("audit", false)
              .toString()
              .getBytes(StandardCharsets.UTF_8));
      check(canceled);
      File log = new File(job, "engine.log");
      Diagnostics.event(
          "structure_engine_start",
          "runtime",
          runtime.id(),
          "abi",
          runtime.abi(),
          "pages",
          end - first,
          "heap_mb",
          heapMb);
      progress.accept("Audiveris 正在分析谱面…");
      process =
          MobileRuntime.start(
              context,
              runtime,
              job,
              heapMb,
              "org.folio.omr.engine.AndroidJob",
              List.of(job.getAbsolutePath()),
              log);
      String lastProgress = "";
      while (!process.waitFor(200, TimeUnit.MILLISECONDS)) {
        check(canceled);
        if (SystemClock.elapsedRealtime() - began > 90L * 60 * 1000)
          throw new IOException("分析超时，原小节配置保留");
        File state = new File(job, "progress.json");
        if (state.isFile() && state.length() < 4096) {
          String raw = new String(Files.readAllBytes(state.toPath()), StandardCharsets.UTF_8);
          if (!raw.equals(lastProgress)) {
            lastProgress = raw;
            JSONObject p = new JSONObject(raw);
            progress.accept(
                "分析 "
                    + (first + p.getInt("page"))
                    + " / "
                    + end
                    + " 页 · "
                    + stage(p.getString("stage")));
            Diagnostics.event(
                "structure_engine_stage",
                "page",
                first + p.getInt("page"),
                "stage",
                p.getString("stage"),
                "duration_ms",
                p.optLong("millis"));
          }
        }
      }
      check(canceled);
      Diagnostics.event(
          "structure_engine_exit",
          "code",
          process.exitValue(),
          "duration_ms",
          SystemClock.elapsedRealtime() - began);
      if (process.exitValue() != 0 || !new File(job, "SUCCESS").isFile()) {
        File codeFile = new File(job, "failure-code");
        boolean noMeasures =
            process.exitValue() == 1
                && codeFile.isFile()
                && codeFile.length() < 64
                && new String(Files.readAllBytes(codeFile.toPath()), StandardCharsets.UTF_8)
                    .equals("NO_MEASURES");
        EngineFailureReport.capture(
            context,
            runtime,
            job,
            log,
            "analysis",
            process.exitValue(),
            heapMb,
            SystemClock.elapsedRealtime() - began);
        // Only stack/class lines enter exported diagnostics, never OCR text or score images.
        Diagnostics.event(
            "structure_engine_failure", "stack", failureStack(log, job, runtime.root()));
        if (noMeasures) {
          if (!highResolution) throw new NoMeasures();
          throw new IOException("高清重试后仍未识别到可用小节，原小节配置保留；可导出诊断查看逐页原因");
        }
        throw new IOException("Audiveris 分析未完成（" + process.exitValue() + "），原小节配置保留；故障报告可从翻页配置导出");
      }
      File result = new File(job, "result.json");
      if (!result.isFile() || result.length() > 2 * 1024 * 1024) throw new IOException("识谱结果无效");
      ScoreStructure found =
          ScoreStructure.parse(
              new String(Files.readAllBytes(result.toPath()), StandardCharsets.UTF_8), end - first);
      for (ScoreStructure.Measure measure : found.measures)
        for (ScoreStructure.Region region : measure.regions()) region.page += first;
      return found;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new CancellationException();
    } finally {
      if (process != null && process.isAlive()) {
        process.destroyForcibly();
        try {
          process.waitFor(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
      }
      try {
        if (job.exists()) deleteJob(job);
      } catch (IOException cleanup) {
        Diagnostics.failure("structure_cache_cleanup", cleanup);
      }
    }
  }

  private static void check(BooleanSupplier canceled) {
    if (canceled.getAsBoolean() || Thread.currentThread().isInterrupted())
      throw new CancellationException();
  }

  private static String failureStack(File log, File job, File runtime) throws IOException {
    if (!log.isFile()) return "No engine log";
    StringBuilder result = new StringBuilder();
    try (BufferedReader lines =
        new BufferedReader(
            new InputStreamReader(new FileInputStream(log), StandardCharsets.UTF_8))) {
      for (String line; (line = lines.readLine()) != null && result.length() < 12000; ) {
        if (line.startsWith("\tat ")) result.append(line).append('\n');
        else if (line.startsWith("Exception in thread") || line.startsWith("Caused by:")) {
          // Keep only exception class, dropping its potentially document-derived message.
          int colon = line.indexOf(":", line.startsWith("Caused by:") ? 10 : 0);
          result.append(colon < 0 ? line : line.substring(0, colon)).append('\n');
        }
      }
    }
    return result
        .toString()
        .replace(job.getAbsolutePath(), "<job>")
        .replace(runtime.getAbsolutePath(), "<runtime>");
  }

  private static String stage(String stage) {
    return switch (stage) {
      case "LOAD", "BINARY", "SCALE" -> "图像预处理";
      case "GRID" -> "谱行与小节线";
      case "HEADERS" -> "谱号与拍号";
      case "TEXTS" -> "文字识别";
      case "MEASURES" -> "小节划分";
      case "RHYTHMS", "PAGE" -> "整理小节";
      default -> "音乐符号分析";
    };
  }

  private static void deleteJob(File file) throws IOException {
    File[] children = Files.isSymbolicLink(file.toPath()) ? null : file.listFiles();
    if (children != null) for (File child : children) deleteJob(child);
    if (!file.delete()) throw new IOException("无法清理分析缓存");
  }
}
