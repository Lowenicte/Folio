package org.folio.score.diagnostics;

import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import java.text.SimpleDateFormat;
import java.util.*;
import org.folio.score.FolioApp;
import org.folio.score.ui.Ui;

public final class DiagnosticExport {
  private final ComponentActivity activity;
  private final ActivityResultLauncher<String> picker;
  private boolean busy;

  public DiagnosticExport(ComponentActivity activity) {
    this.activity = activity;
    picker =
        activity.registerForActivityResult(
            new ActivityResultContracts.CreateDocument("application/zip"),
            uri -> {
              if (uri == null) return;
              busy = true;
              FolioApp app = (FolioApp) activity.getApplication();
              app.io.execute(
                  () -> {
                    String message;
                    try (var out = activity.getContentResolver().openOutputStream(uri, "wt")) {
                      if (out == null) throw new java.io.IOException("no_output");
                      Diagnostics.get().export(out);
                      message = "诊断 ZIP 已保存，可以发回分析";
                    } catch (Exception e) {
                      Diagnostics.failure("diagnostic_export", e);
                      message = "保存失败，请检查保存位置";
                    }
                    String done = message;
                    app.main.post(
                        () -> {
                          busy = false;
                          if (!activity.isDestroyed()) Ui.toast(activity, done);
                        });
                  });
            });
  }

  public void save() {
    if (busy) {
      Ui.toast(activity, "正在保存，请稍候");
      return;
    }
    try {
      picker.launch(
          "folio-diagnostics-"
              + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date())
              + ".zip");
    } catch (RuntimeException e) {
      Diagnostics.failure("diagnostic_picker", e);
      Ui.toast(activity, "没有可用的文件保存应用");
    }
  }
}
