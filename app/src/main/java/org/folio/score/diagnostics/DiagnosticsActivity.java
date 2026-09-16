package org.folio.score.diagnostics;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;
import org.folio.score.FolioApp;
import org.folio.score.ui.Ui;

/** Available after a crash from the library, as well as from reader/input settings. */
public final class DiagnosticsActivity extends Activity {
  private static final int EXPORT = 71;
  private TextView status;
  private boolean busy;
  private Diagnostics log;

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    log = Diagnostics.get();
    LinearLayout root = Ui.column(this);
    root.setBackgroundColor(Ui.BG);
    Ui.insets(this, root);
    LinearLayout content = Ui.column(this);
    Ui.pad(content, 24, 16, 24, 24);
    content.addView(Ui.small(this, "‹ 返回", this::finish));
    Ui.gap(content, 20);
    content.addView(Ui.title(this, "诊断记录", 24));
    Ui.gap(content, 8);
    content.addView(
        Ui.text(this, "复现问题后导出 ZIP。识谱失败会独立保留最近一次脱敏故障摘要，关闭详细记录仍可导出；清空记录会一并删除。", 14, Ui.MUTED));
    Switch toggle = new Switch(this);
    toggle.setText("记录调试信息");
    toggle.setMinHeight(Ui.dp(this, 56));
    toggle.setChecked(log.enabled());
    toggle.setOnCheckedChangeListener(
        (v, on) -> {
          log.enabled(on);
          update();
        });
    content.addView(toggle);
    status = Ui.text(this, "", 13, Ui.GREEN);
    content.addView(status);
    Ui.gap(content, 12);
    content.addView(
        Ui.text(
            this,
            "可按需开启。只在本机保留最近约 8 MiB，旧记录自动覆盖。记录眼部评分、手部运动数值、判定原因、MIDI 输入、翻页结果及 Java"
                + " 异常；不保存相机画面、音频、谱面、文件名或蓝牙地址，不自动上传。",
            13,
            Ui.MUTED));
    Ui.gap(content, 20);
    content.addView(Ui.title(this, "标记刚才的问题", 16));
    for (String label : new String[] {"眨眼未触发", "挥手未触发", "误翻页", "MIDI / 其他问题"}) {
      Ui.gap(content, 8);
      content.addView(
          Ui.small(
              this,
              label,
              () -> {
                if (!log.enabled()) {
                  Ui.toast(this, "请先开启记录，再复现问题");
                  return;
                }
                Diagnostics.event("user_marker", "category", label);
                status.setText(
                    "已标记："
                        + label
                        + " · "
                        + new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date()));
              }));
    }
    Ui.gap(content, 20);
    content.addView(Ui.button(this, "导出诊断 ZIP", true, this::pickExport));
    Ui.gap(content, 8);
    content.addView(Ui.small(this, "清空诊断记录", () -> work(() -> log.clear(), "诊断记录已清空")));
    Ui.gap(content, 12);
    content.addView(
        Ui.text(this, "建议每种动作尝试 3–5 次。先只开眨眼，再只开挥手，最后同时开启，便于区分识别问题和设备速度问题。", 13, Ui.MUTED));
    FrameLayout centered = new FrameLayout(this);
    centered.addView(
        content,
        new FrameLayout.LayoutParams(
            Math.min(getResources().getDisplayMetrics().widthPixels, Ui.dp(this, 760)),
            -2,
            android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL));
    root.addView(Ui.scroll(this, centered), new LinearLayout.LayoutParams(-1, -1));
    setContentView(root);
    update();
  }

  private void update() {
    status.setText(
        !log.health().isEmpty() ? log.health() : log.enabled() ? "● 正在本机记录" : "记录已暂停 · 仍可导出已有记录");
  }

  private void pickExport() {
    if (busy) return;
    try {
      startActivityForResult(
          new Intent(Intent.ACTION_CREATE_DOCUMENT)
              .addCategory(Intent.CATEGORY_OPENABLE)
              .setType("application/zip")
              .putExtra(
                  Intent.EXTRA_TITLE,
                  "folio-diagnostics-"
                      + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date())
                      + ".zip"),
          EXPORT);
    } catch (RuntimeException e) {
      Diagnostics.failure("diagnostic_picker", e);
      Ui.toast(this, "没有可用的文件保存应用");
    }
  }

  @Override
  protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    if (request == EXPORT && result == RESULT_OK && data != null && data.getData() != null) {
      var uri = data.getData();
      work(
          () -> {
            try (var out = getContentResolver().openOutputStream(uri, "wt")) {
              if (out == null) throw new java.io.IOException("no_output");
              log.export(out);
            }
          },
          "诊断 ZIP 已保存，可以发回分析");
    }
  }

  private interface Job {
    void run() throws Exception;
  }

  private void work(Job job, String success) {
    if (busy) return;
    busy = true;
    status.setText("正在处理…");
    FolioApp app = (FolioApp) getApplication();
    app.io.execute(
        () -> {
          String message;
          try {
            job.run();
            message = success;
          } catch (Exception e) {
            Diagnostics.failure("diagnostic_export_or_clear", e);
            message = "操作失败，请检查保存位置是否可写";
          }
          String done = message;
          app.main.post(
              () -> {
                busy = false;
                if (!isDestroyed()) {
                  status.setText(done);
                  Ui.toast(this, done);
                }
              });
        });
  }
}
