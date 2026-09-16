package org.folio.score.diagnostics;

import android.app.*;
import android.content.*;
import android.os.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.*;
import org.json.*;

/** Opt-out test-build diagnostics: local, bounded and explicitly exported, never camera images. */
public final class Diagnostics {
  private static volatile Diagnostics instance;
  private final Application context;
  private final File directory;
  private final SharedPreferences prefs;
  private final ThreadPoolExecutor worker =
      new ThreadPoolExecutor(
          1,
          1,
          0,
          TimeUnit.MILLISECONDS,
          new ArrayBlockingQueue<>(512),
          r -> new Thread(r, "folio-diagnostics"));
  private final AtomicLong dropped = new AtomicLong(), sequence = new AtomicLong();
  private final String session = UUID.randomUUID().toString();
  private volatile boolean enabled;
  private volatile String error = "";
  private RotatingJournal journal;

  public static Diagnostics get() {
    return instance;
  }

  public Diagnostics(Application app) {
    context = app;
    directory = new File(app.getNoBackupFilesDir(), "diagnostics");
    prefs = app.getSharedPreferences("diagnostics", Context.MODE_PRIVATE);
    // Only this explicitly labelled test version enables recording by default.
    enabled = prefs.getBoolean("enabled", version(app).contains("test"));
    instance = this;
    event(
        "session_start",
        "version",
        version(app),
        "sdk",
        Build.VERSION.SDK_INT,
        "model",
        Build.MODEL,
        "manufacturer",
        Build.MANUFACTURER);
    Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
    Thread.setDefaultUncaughtExceptionHandler(
        (thread, failure) -> {
          if (enabled) {
            try {
              archiveCrash(failure);
            } catch (Throwable ignored) {
              /* Always delegate to Android's crash handler. */
            }
          }
          if (previous != null) previous.uncaughtException(thread, failure);
        });
    app.registerActivityLifecycleCallbacks(
        new Application.ActivityLifecycleCallbacks() {
          public void onActivityResumed(Activity a) {
            event("screen_resume", "screen", a.getClass().getSimpleName());
          }

          public void onActivityPaused(Activity a) {
            event("screen_pause", "screen", a.getClass().getSimpleName());
          }

          public void onActivityCreated(Activity a, Bundle b) {}

          public void onActivityStarted(Activity a) {}

          public void onActivityStopped(Activity a) {}

          public void onActivitySaveInstanceState(Activity a, Bundle b) {}

          public void onActivityDestroyed(Activity a) {}
        });
  }

  /** Separate synchronous path: must also work when the diagnostic worker itself crashes. */
  void archiveCrash(Throwable failure) throws IOException {
    if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("crash_directory");
    File temporary = new File(directory, "last-crash.tmp");
    try (var out = new FileOutputStream(temporary)) {
      out.write(
          envelope("uncaught_exception", "stack", stack(failure))
              .toString()
              .getBytes(StandardCharsets.UTF_8));
      out.getFD().sync();
    }
    Files.move(
        temporary.toPath(),
        new File(directory, "last-crash.json").toPath(),
        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
  }

  public static String version(Context c) {
    try {
      return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
    } catch (Exception e) {
      return "unknown";
    }
  }

  public boolean enabled() {
    return enabled;
  }

  public String health() {
    return error.isEmpty() ? "" : "日志写入失败 · " + error;
  }

  public void enabled(boolean on) {
    if (!on) event("recording_stop");
    enabled = on;
    prefs.edit().putBoolean("enabled", on).apply();
    if (on) event("recording_start");
  }

  public static void event(String kind, Object... pairs) {
    Diagnostics d = instance;
    if (d == null || !d.enabled) return;
    JSONObject line = d.envelope(kind, pairs);
    try {
      d.worker.execute(
          () -> {
            try {
              long lost = d.dropped.getAndSet(0);
              if (lost > 0)
                d.journal().append(d.envelope("queue_overflow", "dropped", lost).toString());
              d.journal().append(line.toString());
              d.error = "";
            } catch (Exception e) {
              d.error = e.getClass().getSimpleName();
            }
          });
    } catch (RejectedExecutionException e) {
      d.dropped.incrementAndGet();
    }
  }

  public static void failure(String component, Throwable e) {
    event("exception", "component", component, "stack", stack(e));
  }

  // Never serialize Throwable messages: Android/provider messages may contain file paths or URIs.
  public static JSONArray stack(Throwable failure) {
    JSONArray result = new JSONArray();
    for (int cause = 0; failure != null && cause < 4; cause++, failure = failure.getCause()) {
      result.put(failure.getClass().getName());
      StackTraceElement[] frames = failure.getStackTrace();
      for (int i = 0; i < Math.min(32, frames.length); i++)
        result.put(
            frames[i].getClassName()
                + "."
                + frames[i].getMethodName()
                + ":"
                + frames[i].getLineNumber());
    }
    return result;
  }

  private JSONObject envelope(String kind, Object... pairs) {
    JSONObject object = new JSONObject();
    try {
      object
          .put("schema", 1)
          .put("session", session)
          .put("seq", sequence.incrementAndGet())
          .put("utc_ms", System.currentTimeMillis())
          .put("uptime_ms", SystemClock.uptimeMillis())
          .put("event", kind);
      for (int i = 0; i + 1 < pairs.length; i += 2)
        object.put(String.valueOf(pairs[i]), pairs[i + 1]);
    } catch (JSONException ignored) {
    }
    return object;
  }

  private RotatingJournal journal() throws IOException {
    if (journal == null) journal = new RotatingJournal(directory, 4, 2 * 1024 * 1024);
    return journal;
  }

  /** Blocking barrier, for background callers only. Export and rotation cannot race. */
  private void ordered(Callable<Void> action) throws Exception {
    if (Looper.myLooper() == Looper.getMainLooper())
      throw new IllegalStateException("background_only");
    FutureTask<Void> task = new FutureTask<>(action);
    worker.prestartCoreThread();
    worker.getQueue().put(task);
    task.get();
  }

  public void clear() throws Exception {
    ordered(
        () -> {
          journal().clear();
          Files.deleteIfExists(new File(directory, "last-crash.json").toPath());
          Files.deleteIfExists(new File(directory, "last-crash.tmp").toPath());
          EngineFailureReport.clear(context);
          error = "";
          return null;
        });
  }

  public void export(OutputStream output) throws Exception {
    ordered(
        () -> {
          JSONObject meta =
              envelope(
                  "export",
                  "version",
                  version(context),
                  "sdk",
                  Build.VERSION.SDK_INT,
                  "manufacturer",
                  Build.MANUFACTURER,
                  "model",
                  Build.MODEL,
                  "recording",
                  enabled,
                  "write_error",
                  error,
                  "pending_dropped",
                  dropped.get(),
                  "width_px",
                  context.getResources().getDisplayMetrics().widthPixels,
                  "height_px",
                  context.getResources().getDisplayMetrics().heightPixels);
          JSONObject config = new JSONObject();
          var input = context.getSharedPreferences("reader-inputs", Context.MODE_PRIVATE);
          // Explicit allowlist excludes Bluetooth addresses, names, documents and accompaniment
          // paths.
          for (String key :
              new String[] {
                "midi",
                "wink",
                "wave",
                "double",
                "swapEyes",
                "previous",
                "next",
                "doubleMs",
                "winkMs",
                "winkThreshold",
                "eyeMode",
                "blinkMs",
                "blinkMs11",
                "eyeThreshold11",
                "eyeProfile11",
                "midiControls11",
                "handBottom",
                "swipeBothDirections",
                "eyeAction11",
                "handAction11",
                "eyeContrast12",
                "handFast12",
                "mouth",
                "mouthProfile12",
                "mouthHold12",
                "mouthThreshold12",
                "mouthAction12"
              }) {
            Object value = input.getAll().get(key);
            if (value != null) config.put(key, value);
          }
          meta.put("saved_input_settings", config);
          try (ZipOutputStream zip = new ZipOutputStream(output)) {
            entry(zip, "metadata.json", meta.toString(2).getBytes(StandardCharsets.UTF_8));
            for (int i = 3; i >= 0; i--) {
              File f = journal().file(i);
              if (f.isFile()) entry(zip, f.getName(), Files.readAllBytes(f.toPath()));
            }
            File crash = new File(directory, "last-crash.json");
            if (crash.isFile()) entry(zip, crash.getName(), Files.readAllBytes(crash.toPath()));
            byte[] engineFailure = EngineFailureReport.read(context);
            if (engineFailure != null) entry(zip, "last-engine-failure.json", engineFailure);
            entry(
                zip,
                "README.txt",
                ("Folio local diagnostic report. events-3 is oldest, events-0 newest.\n"
                     + "Each line is JSON. uptime_ms is monotonic within a boot; session identifies"
                     + " app process.\n"
                     + "Camera scores are model coefficients, not probabilities. No"
                     + " images/audio/documents are stored.\n"
                     + "position uses zero-based HALF-PAGE units; source identifies the requested"
                     + " input.\n"
                     + "Logs rotate at 4 x 2 MiB. queue_overflow and pending_dropped indicate"
                     + " missing events.\n"
                     + "last-engine-failure.json retains the latest bounded, redacted OMR failure"
                     + " independently of verbose recording; check its timestamp. No score pixels,"
                     + " OCR text or heap dumps.\n"
                     + "Other native crashes/ANRs may require adb logcat.\n")
                    .getBytes(StandardCharsets.UTF_8));
          }
          return null;
        });
  }

  private static void entry(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
    zip.putNextEntry(new ZipEntry(name));
    zip.write(bytes);
    zip.closeEntry();
  }
}
