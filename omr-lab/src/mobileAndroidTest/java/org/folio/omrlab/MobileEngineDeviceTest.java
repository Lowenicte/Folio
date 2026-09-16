// SPDX-License-Identifier: Apache-2.0
package org.folio.omrlab;

import static org.junit.Assert.*;
import android.os.ParcelFileDescriptor;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.folio.omr.mobile.MobileRuntime;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class MobileEngineDeviceTest {
  @Test public void originalPipelineRunsInsideApplicationSandbox() throws Exception {
    var instrumentation = InstrumentationRegistry.getInstrumentation();
    var context = instrumentation.getTargetContext();
    var runtime = MobileRuntime.install(context);
    File job = new File(context.getFilesDir(), "mobile-probe-" + System.currentTimeMillis());
    assertTrue(job.mkdirs());
    File input = new File(job, "page-01.png");
    try (var stream = new ParcelFileDescriptor.AutoCloseInputStream(instrumentation.getUiAutomation()
        .executeShellCommand("cat /data/local/tmp/folio-omr/page-01.png"))) {
      Files.copy(stream, input.toPath());
    }
    File log = new File(job, "engine.log"), output = new File(job, "output"), trace = new File(job, "trace");
    Process process = MobileRuntime.start(context, runtime, job, 1000, "org.folio.omr.engine.HeadlessEngine",
        List.of(input.getAbsolutePath(), output.getAbsolutePath(), trace.getAbsolutePath()), log);
    try {
      assertTrue("Recognition timeout; inspect " + log, process.waitFor(4, TimeUnit.MINUTES));
      assertEquals(new String(Files.readAllBytes(log.toPath()), java.nio.charset.StandardCharsets.UTF_8), 0, process.exitValue());
      assertTrue("All original stages must complete", new File(trace, "COMPLETE").isFile());
      assertTrue("Persistent OMR output is required", new File(output, "page-01.omr").isFile());
      Files.write(new File(context.getFilesDir(), "mobile-probe-last.txt").toPath(), job.getAbsolutePath().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    } finally { if (process.isAlive()) process.destroyForcibly(); }
  }
}
