package org.folio.score.diagnostics;

import static org.junit.Assert.*;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipInputStream;
import org.folio.omr.mobile.MobileRuntime;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class EngineFailureDeviceTest {
  private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

  @Test
  public void startupProbeRunsWithoutAnyScore() throws Exception {
    var runtime = MobileRuntime.install(context);
    File job = new File(context.getCacheDir(), "probe-test-" + UUID.randomUUID());
    assertTrue(job.mkdir());
    File log = new File(job, "probe.log");
    Process process = MobileRuntime.probe(context, runtime, job, 512, log);
    try {
      assertTrue(process.waitFor(40, TimeUnit.SECONDS));
      assertEquals(NativeFailureLog.read(log), 0, process.exitValue());
      assertFalse(NativeFailureLog.pid(log).isEmpty());
      assertTrue(NativeFailureLog.read(log).contains("stage=jvm_start"));
      String boot = NativeFailureLog.read(log);
      assertTrue(boot.indexOf("stage=heap_compat") < boot.indexOf("stage=jli_loaded"));
      assertTrue(boot.contains("stage=heap_compat"));
      if (runtime.abi().equals("arm64-v8a") && android.os.Build.VERSION.SDK_INT >= 31)
        assertTrue(boot.contains("applied=1 tagged=0"));
      assertFalse(new File(job, "input.tiff").exists());
    } finally {
      if (process.isAlive()) process.destroyForcibly();
      clean(job);
    }
  }

  @Test
  public void actualAbortIsExportedWithRecordingOffAndCanBeCleared() throws Exception {
    var runtime = MobileRuntime.install(context);
    File job = new File(context.getCacheDir(), "abort-test-" + UUID.randomUUID());
    assertTrue(job.mkdir());
    File log = new File(job, "engine.log");
    Diagnostics diagnostics = Diagnostics.get();
    boolean prior = diagnostics.enabled();
    diagnostics.enabled(false);
    Process process =
        new ProcessBuilder(
                "/system/bin/sh",
                "-c",
                "printf 'FOLIO_BOOT pid=%s page_size=4096 stage=launcher\\n' $$; kill -6 $$")
            .redirectErrorStream(true)
            .redirectOutput(log)
            .start();
    try {
      assertTrue(process.waitFor(10, TimeUnit.SECONDS));
      assertEquals(134, process.exitValue());
      EngineFailureReport.capture(context, runtime, job, log, "test_abort", 134, 512, 100);
      JSONObject saved =
          new JSONObject(new String(EngineFailureReport.read(context), StandardCharsets.UTF_8));
      assertEquals(134, saved.getInt("exit_code"));
      assertEquals("test_abort", saved.getString("phase"));
      assertTrue(saved.getString("launcher_and_java").contains("FOLIO_BOOT"));
      ByteArrayOutputStream output = new ByteArrayOutputStream();
      diagnostics.export(output);
      boolean found = false;
      try (ZipInputStream zip =
          new ZipInputStream(new ByteArrayInputStream(output.toByteArray()))) {
        for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry())
          if (entry.getName().equals("last-engine-failure.json")) found = true;
      }
      assertTrue("Failure must export even with verbose recording disabled", found);
      diagnostics.clear();
      assertNull(EngineFailureReport.read(context));
    } finally {
      diagnostics.enabled(prior);
      if (process.isAlive()) process.destroyForcibly();
      clean(job);
    }
  }

  private static void clean(File file) {
    File[] children = file.listFiles();
    if (children != null) for (File child : children) clean(child);
    file.delete();
  }
}
