package org.folio.score.structure;

import android.app.*;
import android.util.AtomicFile;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.IntConsumer;
import org.folio.score.FolioApp;
import org.folio.score.audio.PracticeTransport;
import org.folio.score.data.Score;
import org.folio.score.diagnostics.Diagnostics;
import org.folio.score.reader.*;
import org.folio.score.ui.Ui;

/** Imports Audiveris geometry, edits logical measures and follows the shared source-time clock. */
public final class StructureControls implements AutoCloseable, ScoreCanvas.StructureListener {
  public static final int IMPORT = 7301;
  private String undo, reviewSnapshot;
  private final LinearLayout reviewActions;
  private boolean detailedAnalysis;
  private AlertDialog panel, pendingImport, measurePanel;
  public Runnable onEdit = () -> {};
  private final Activity activity;
  private final FolioApp app;
  private final Score score;
  private final ScoreCanvas canvas;
  private final PracticeTransport transport;
  private final PageTurnController turns;
  private final IntConsumer jump;
  private final Runnable persist, onEnable, onPlayback;
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private final File file;
  private final TextView badge;
  private ScoreStructure data = new ScoreStructure();
  private int[] measureStarts = {1};
  private MeasureTimeline timeline;
  private volatile boolean closed, cancel;
  private boolean loaded, busy, editing, autoTurnSuspended;
  private int lastOccurrence = -1;
  private TextView status, cancelButton;
  private int clockBpm, clockOffset;
  private String message = "尚未分析";
  private String progressText = "小节进度";

  public StructureControls(
      Activity a,
      Score s,
      ScoreCanvas c,
      PracticeTransport t,
      PageTurnController turns,
      FrameLayout root,
      IntConsumer jump,
      Runnable persist,
      Runnable onEnable,
      Runnable onPlayback) {
    activity = a;
    app = (FolioApp) a.getApplication();
    score = s;
    canvas = c;
    transport = t;
    this.turns = turns;
    this.jump = jump;
    this.persist = persist;
    this.onEnable = onEnable;
    this.onPlayback = onPlayback;
    clockBpm = s.bpm;
    clockOffset = s.offsetMs;
    file = new File(app.store.directory(s.id), "structure.json");
    badge = Ui.text(a, "小节分析", 10, Ui.GREEN);
    badge.setGravity(Gravity.CENTER);
    badge.setBackground(Ui.bg(0xEAF6F5F0, Ui.dp(a, 10)));
    Ui.pad(badge, 8, 3, 8, 3);
    FrameLayout.LayoutParams lp =
        new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
    lp.topMargin = Ui.dp(a, 90);
    root.addView(badge, lp);
    badge.setVisibility(View.GONE);
    reviewActions = Ui.row(a);
    reviewActions.addView(Ui.small(a, "取消", () -> finishEditing(false)));
    Ui.gap(reviewActions, 8);
    reviewActions.addView(Ui.button(a, "确认", true, () -> finishEditing(true)));
    FrameLayout.LayoutParams actions =
        new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
    actions.rightMargin = Ui.dp(a, 14);
    actions.topMargin = Ui.dp(a, 86);
    root.addView(reviewActions, actions);
    reviewActions.setVisibility(View.GONE);
    canvas.structureListener = this;
    app.io.execute(
        () -> {
          try {
            AtomicFile atomic = new AtomicFile(file);
            if (file.exists() || new File(file + ".bak").exists()) {
              if (Math.max(file.length(), new File(file + ".bak").length()) > 2 * 1024 * 1024)
                throw new IOException("谱面分析数据超过 2 MiB");
              ScoreStructure value =
                  ScoreStructure.parse(
                      new String(atomic.readFully(), StandardCharsets.UTF_8), score.pages);
              app.main.post(
                  () -> {
                    if (!closed) {
                      data = value;
                      ready();
                    }
                  });
            } else
              app.main.post(
                  () -> {
                    if (!closed) ready();
                  });
          } catch (Exception e) {
            app.main.post(
                () -> {
                  if (!closed) {
                    loaded = true;
                    fail(e);
                  }
                });
          }
        });
  }

  private void ready() {
    loaded = true;
    rebuild();
    message =
        data.measures.isEmpty()
            ? "尚未分析"
            : (measureStarts[measureStarts.length - 1] - 1)
                + " 个小节 · "
                + (data.reviewed ? "已确认" : "待校对");
    update();
  }

  private void rebuild() {
    timeline = new MeasureTimeline(data);
    measureStarts = data.measureStarts();
    canvas.structure(data, measureStarts);
    lastOccurrence = -1;
    syncClock();
  }

  private void syncClock() {
    transport.cursorEnabled(following());
    transport.metronome.pulseClock =
        following() ? timeline.clock(score.bpm, score.offsetMs, data.tempoUnit) : null;
  }

  public void togglePlayback() {
    if (transport.playing() || transport.audioQueued()) {
      transport.pause();
      return;
    }
    if (editing || busy) {
      Ui.toast(activity, "请先结束校对或分析");
      return;
    }
    if (following()) {
      autoTurnSuspended = false;
      onEnable.run();
      var end = timeline.at(transport.position(), score.bpm, score.offsetMs, data.tempoUnit);
      if (end != null && end.finished()) transport.rewind();
    }
    transport.play();
    onPlayback.run();
  }

  public boolean editing() {
    return editing;
  }

  public boolean blocksCamera() {
    return editing || transport.playing() && following() && data.autoTurn && !autoTurnSuspended;
  }

  public void chrome(boolean visible, int topHeight) {
    FrameLayout.LayoutParams b = (FrameLayout.LayoutParams) badge.getLayoutParams();
    b.gravity = Gravity.TOP | (editing ? Gravity.START : Gravity.CENTER_HORIZONTAL);
    b.leftMargin = editing ? Ui.dp(activity, 14) : 0;
    b.topMargin = topHeight + Ui.dp(activity, editing ? 8 : 4);
    b.width = -2;
    badge.setMaxWidth(
        activity.getResources().getDisplayMetrics().widthPixels
            - Ui.dp(activity, editing ? 184 : 28));
    badge.setTextSize(editing ? 11 : 10);
    badge.setMinHeight(editing ? Ui.dp(activity, 40) : 0);
    badge.setBackground(
        editing ? Ui.fieldBackground(activity) : Ui.bg(0xEAF6F5F0, Ui.dp(activity, 10)));
    Ui.pad(badge, editing ? 10 : 8, editing ? 6 : 3, editing ? 10 : 8, editing ? 6 : 3);
    badge.setLayoutParams(b);
    FrameLayout.LayoutParams a = (FrameLayout.LayoutParams) reviewActions.getLayoutParams();
    a.topMargin = topHeight + Ui.dp(activity, 4);
    reviewActions.setLayoutParams(a);
    badge.animate().cancel();
    var insets = androidx.core.view.ViewCompat.getRootWindowInsets(badge);
    int safeTop =
        insets == null
            ? 0
            : insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.displayCutout()).top;
    badge.setAlpha(1);
    update();
    // Keep progress attached to the moving toolbar, then dock below any display cutout.
    badge
        .animate()
        .translationY(visible ? 0 : -topHeight + safeTop)
        .setDuration(visible ? 240 : 220)
        .setInterpolator(new android.view.animation.DecelerateInterpolator())
        .start();
  }

  public boolean cancelEditing() {
    if (!editing) return false;
    finishEditing(false);
    return true;
  }

  private void finishEditing(boolean confirm) {
    if (!editing) return;
    if (confirm && data.measures.isEmpty()) {
      Ui.toast(activity, "请先分析或补画小节");
      return;
    }
    try {
      if (confirm) {
        data.order();
        data.reviewed = true;
      } else if (reviewSnapshot != null) data = ScoreStructure.parse(reviewSnapshot, score.pages);
      editing = false;
      reviewSnapshot = null;
      undo = null;
      canvas.structureEditing(false);
      message = confirm ? "小节布局已确认" : "已取消本次校对";
      save();
      onEdit.run();
      if (confirm) show();
    } catch (Exception e) {
      fail(e);
    }
  }

  public void importFile(android.net.Uri uri) {
    if (busy) return;
    busy = true;
    message = "正在读取 Audiveris 分析…";
    update();
    worker.execute(
        () -> {
          try (InputStream in = activity.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException("无法打开分析文件");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) != -1) {
              if (bytes.size() + n > 2 * 1024 * 1024) throw new IOException("分析文件超过 2 MiB");
              bytes.write(buffer, 0, n);
            }
            String text = bytes.toString(StandardCharsets.UTF_8.name());
            ScoreStructure imported = ScoreStructure.parse(text, score.pages);
            if (imported.measures.isEmpty()) throw new IOException("分析文件没有小节");
            String hash = new org.json.JSONObject(text).optString("sourceSha256", "");
            if (!hash.isEmpty()) {
              File source = new File(app.store.directory(score.id), "source.pdf");
              if (source.exists()) {
                java.security.MessageDigest digest =
                    java.security.MessageDigest.getInstance("SHA-256");
                try (InputStream pdf = new FileInputStream(source)) {
                  while ((n = pdf.read(buffer)) != -1) digest.update(buffer, 0, n);
                }
                StringBuilder actual = new StringBuilder();
                for (byte value : digest.digest())
                  actual.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
                if (!actual.toString().equalsIgnoreCase(hash))
                  throw new IOException("分析文件不属于当前 PDF，请使用同一个原文件");
              }
            }
            imported.reviewed = false;
            app.main.post(
                () -> {
                  if (closed) return;
                  busy = false;
                  pendingImport =
                      new AlertDialog.Builder(activity)
                          .setTitle("导入 " + imported.measures.size() + " 个小节框")
                          .setMessage("将替换当前小节配置。导入后请校对跨页、拍长与反复顺序。")
                          .setNegativeButton(
                              "取消",
                              (d, w) -> {
                                message = "已取消导入";
                                update();
                              })
                          .setPositiveButton(
                              "导入并校对",
                              (d, w) -> {
                                checkpoint();
                                transport.rewind();
                                data = imported;
                                save();
                                if (panel != null) panel.dismiss();
                                beginEditing();
                              })
                          .create();
                  pendingImport.show();
                  message = "分析文件已就绪";
                  update();
                });
          } catch (Exception e) {
            app.main.post(
                () -> {
                  if (!closed) {
                    busy = false;
                    fail(e);
                  }
                });
          }
        });
  }

  private void checkpoint() {
    try {
      undo = data.json();
    } catch (Exception e) {
      fail(e);
    }
  }

  private void beginEditing() {
    transport.pause();
    try {
      reviewSnapshot = data.json();
    } catch (Exception e) {
      fail(e);
      return;
    }
    undo = null;
    editing = true;
    canvas.resetZoom();
    canvas.pen(false);
    jump.accept(turns.page() * 2);
    canvas.structureEditing(true);
    rebuild();
    update();
    onEdit.run();
  }

  private void undo() {
    if (undo == null) {
      Ui.toast(activity, "没有可撤销的修改");
      return;
    }
    try {
      transport.pause();
      data = ScoreStructure.parse(undo, score.pages);
      undo = null;
      save();
    } catch (Exception e) {
      fail(e);
    }
  }

  private void update() {
    if (status != null) status.setText(message);
    if (cancelButton != null) cancelButton.setVisibility(busy ? View.VISIBLE : View.GONE);
    badge.setVisibility(editing || busy || following() ? View.VISIBLE : View.GONE);
    reviewActions.setVisibility(editing ? View.VISIBLE : View.GONE);
    badge.setText(editing ? "校对中 · 点小节调整，点行首尾空白补齐" : busy ? message : progressText);
  }

  private void fail(Throwable e) {
    Diagnostics.failure("score_structure", e);
    message = e.getMessage() == null ? "分析失败" : e.getMessage();
    update();
    Ui.toast(activity, message);
  }

  private void save() {
    if (closed) return;
    rebuild();
    update();
    if (editing) return; // Draft edits are committed only by the review confirmation.
    try {
      byte[] bytes = data.json().getBytes(StandardCharsets.UTF_8);
      app.io.execute(
          () -> {
            AtomicFile atomic = new AtomicFile(file);
            FileOutputStream out = null;
            try {
              out = atomic.startWrite();
              out.write(bytes);
              atomic.finishWrite(out);
            } catch (Exception e) {
              if (out != null) atomic.failWrite(out);
              app.main.post(
                  () -> {
                    if (!closed) fail(e);
                  });
            }
          });
    } catch (Exception e) {
      fail(e);
    }
  }

  public boolean following() {
    return (data.enabled || data.autoTurn) && data.reviewed && !data.measures.isEmpty() && !editing;
  }

  public void disable() {
    data.enabled = false;
    data.autoTurn = false;
    canvas.cursor(-1, 0);
    save();
  }

  public void navigation(int before, NavigableMap<Long, Integer> cues) {
    if (!following() || !transport.playing() || before == turns.position()) return;
    boolean forward = turns.position() > before;
    long now = transport.position();
    long target = -1;
    if (!turns.spread() && turns.half() && Math.abs(turns.position() - before) == 1) {
      int page = turns.mixed() && forward ? turns.upperPage() : turns.page();
      boolean upper = turns.mixed() == forward;
      target =
          timeline.timeForView(
              data,
              r -> r.page == page && (upper ? r.top < score.split : r.bottom > score.split),
              now,
              forward,
              score.bpm,
              score.offsetMs,
              data.tempoUnit);
    }
    if (target < 0) {
      target =
          timeline.timeForView(
              data, this::visible, now, forward, score.bpm, score.offsetMs, data.tempoUnit);
    }
    autoTurnSuspended = target < 0;
    if (autoTurnSuspended) {
      transport.jumpScore(now, false);
      Ui.toast(activity, "此处没有可播放的小节，节拍继续");
      return;
    }
    // A score time alone does not establish where the recorded accompaniment is.
    // Allow a recorded cue within a small tolerance so rounding and tap latency do not break sync.
    boolean aligned =
        cues.subMap(target - 100, true, target + 100, true).containsValue(turns.position());
    boolean hadAudio = transport.audioPlaying();
    transport.jumpScore(target, aligned);
    if (hadAudio && !transport.audioPlaying()) Ui.toast(activity, "伴奏已暂停，谱面播放继续");
    tick(false);
  }

  private boolean visible(ScoreStructure.Region region) {
    if (turns.spread()) return region.page == turns.page() || region.page == turns.upperPage();
    if (!turns.mixed()) return region.page == turns.page();
    return region.page == turns.upperPage() && region.top < score.split
        || region.page == turns.page() && region.bottom > score.split;
  }

  public void tick() {
    tick(true);
  }

  private void tick(boolean allowTurn) {
    if (!transport.playing()) autoTurnSuspended = false;
    if (!loaded || !following() || timeline == null) {
      canvas.cursor(-1, 0);
      return;
    }
    if (clockBpm != score.bpm || clockOffset != score.offsetMs) {
      clockBpm = score.bpm;
      clockOffset = score.offsetMs;
      transport.rewind();
      Ui.toast(activity, "速度或首拍位置已改变，小节光标已归零");
    }
    if (transport.counting()) {
      canvas.cursor(-1, 0);
      return;
    }
    var position = timeline.at(transport.position(), score.bpm, score.offsetMs, data.tempoUnit);
    if (position == null) {
      canvas.cursor(-1, 0);
      return;
    }
    syncClock();
    var m =
        timeline.displayRegion(
            data,
            transport.position(),
            score.bpm,
            score.offsetMs,
            data.tempoUnit,
            data.turnLeadBeats);
    if (allowTurn && data.autoTurn && !autoTurnSuspended && transport.playing()) {
      if (!visible(m)) {
        jump.accept(
            (turns.spread() && turns.slide() && m.page > turns.upperPage() ? m.page - 1 : m.page)
                * 2);
        Diagnostics.event("structure_page_turn", "measure", position.measure() + 1, "page", m.page);
      }
    }
    canvas.cursor(position.measure(), (float) position.fraction());
    var current = data.measures.get(position.measure());
    int startNumber = measureStarts[position.measure()];
    int restProgress = data.restProgress(current, position.fraction());
    String nextProgress =
        "小节 "
            + (startNumber + restProgress - 1)
            + (current.restMeasures > 1
                ? " · 休止 " + restProgress + "/" + current.restMeasures
                : " · 播放进度");
    if (!nextProgress.equals(progressText)) {
      progressText = nextProgress;
      badge.setText(progressText);
    }
    if (position.occurrence() != lastOccurrence) {
      lastOccurrence = position.occurrence();
      Diagnostics.event(
          "structure_cursor",
          "measure",
          startNumber,
          "occurrence",
          position.occurrence(),
          "source_ms",
          transport.position());
    }
    if (position.finished() && transport.playing()) {
      transport.pause();
      message = "已到标记小节结尾";
      update();
    }
  }

  public void addPlaybackOptions(LinearLayout body) {
    CheckBox cursor = new CheckBox(activity);
    cursor.setText("显示播放光标");
    cursor.setChecked(data.enabled);
    body.addView(cursor);
    cursor.setOnCheckedChangeListener(
        (v, on) -> {
          data.enabled = on;
          if (on) onEnable.run();
          save();
          onEdit.run();
        });
    CheckBox follow = new CheckBox(activity);
    follow.setText("播放时自动翻页");
    follow.setChecked(data.autoTurn);
    body.addView(follow);
    follow.setOnCheckedChangeListener(
        (v, on) -> {
          data.autoTurn = on;
          if (on) onEnable.run();
          save();
          onEdit.run();
        });
  }

  private LinearLayout section(LinearLayout body, String title) {
    LinearLayout card = Ui.column(activity);
    Ui.pad(card, 14, 12, 14, 12);
    card.setBackground(Ui.fieldBackground(activity));
    card.addView(Ui.title(activity, title, 14));
    Ui.gap(card, 8);
    body.addView(card, new LinearLayout.LayoutParams(-1, -2));
    Ui.gap(body, 12);
    return card;
  }

  public void show() {
    if (!loaded) {
      Ui.toast(activity, "正在读取分析数据");
      return;
    }
    LinearLayout body = Ui.column(activity);
    Ui.pad(body, 18, 8, 18, 12);
    status = Ui.text(activity, message, 13, Ui.GREEN);
    body.addView(status);
    Ui.gap(body, 12);
    LinearLayout analysis = section(body, "1 · 分析谱面结构");
    LinearLayout actions = Ui.row(activity);
    actions.addView(Ui.button(activity, "分析当前页", false, () -> analyze(false)), Ui.weight());
    Ui.gap(actions, 8);
    actions.addView(Ui.button(activity, "分析整谱", true, () -> analyze(true)), Ui.weight());
    LinearLayout quality = Ui.row(activity);
    quality.addView(Ui.text(activity, "识别精度", 13, Ui.MUTED), Ui.weight());
    Spinner mode = Ui.spinner(activity);
    mode.setAdapter(
        new ArrayAdapter<>(
            activity,
            android.R.layout.simple_spinner_dropdown_item,
            new String[] {"自动", "精细 · 小字与细线"}));
    mode.setSelection(detailedAnalysis ? 1 : 0);
    mode.setOnItemSelectedListener(
        new AdapterView.OnItemSelectedListener() {
          public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
            detailedAnalysis = pos == 1;
          }

          public void onNothingSelected(AdapterView<?> p) {}
        });
    quality.addView(mode);
    analysis.addView(quality);
    Ui.gap(analysis, 8);
    analysis.addView(actions);
    Ui.gap(analysis, 8);
    analysis.addView(
        Ui.small(
            activity,
            "导入分析文件  ›",
            () ->
                activity.startActivityForResult(
                    new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
                        .setType("*/*")
                        .addCategory(android.content.Intent.CATEGORY_OPENABLE),
                    IMPORT)));
    cancelButton = Ui.small(activity, "取消分析", () -> cancel = true);
    analysis.addView(cancelButton);
    cancelButton.setVisibility(busy ? View.VISIBLE : View.GONE);
    LinearLayout review = section(body, "2 · 校对");
    AlertDialog dialog =
        new AlertDialog.Builder(activity)
            .setTitle("谱面分析")
            .setView(Ui.scroll(activity, body))
            .setPositiveButton("完成", null)
            .create();
    panel = dialog;
    review.addView(
        Ui.small(
            activity,
            "校对谱面",
            () -> {
              if (busy) {
                Ui.toast(activity, "请等待分析完成");
                return;
              }
              beginEditing();
              dialog.dismiss();
              update();
            }));
    Ui.gap(review, 8);
    review.addView(Ui.small(activity, "校对拍号、速度和反复", this::timing));
    LinearLayout playback = section(body, "3 · 播放");
    addPlaybackOptions(playback);
    TextView lead = Ui.small(activity, "提前翻页 · " + data.turnLeadBeats + " 拍  ›", () -> {});
    lead.setOnClickListener(
        v ->
            decimal(
                "提前翻页拍数（0–8）",
                data.turnLeadBeats,
                0,
                8,
                value -> {
                  data.turnLeadBeats = value;
                  save();
                  lead.setText("提前翻页 · " + value + " 拍  ›");
                }));
    playback.addView(lead);
    dialog.setOnDismissListener(
        d -> {
          status = null;
          cancelButton = null;
          if (panel == dialog) panel = null;
        });
    dialog.show();
    dialog.getWindow().setBackgroundDrawable(Ui.bg(Ui.BG, Ui.dp(activity, 20)));
    dialog
        .getWindow()
        .setLayout(
            Math.min(
                Ui.dp(activity, 520),
                activity.getResources().getDisplayMetrics().widthPixels - Ui.dp(activity, 24)),
            -2);
  }

  public void analyze(boolean all) {
    if (busy) return;
    if (all && score.pages > 100) {
      Ui.toast(activity, "整谱分析上限 100 页；可逐页分析更长谱面");
      return;
    }
    if (!data.measures.isEmpty())
      new AlertDialog.Builder(activity)
          .setTitle("重新分析")
          .setMessage("替换所选页的已有小节框与人工修正，并清空反复顺序。其他页保留。")
          .setNegativeButton("取消", null)
          .setPositiveButton("分析", (d, n) -> runAnalysis(all))
          .show();
    else runAnalysis(all);
  }

  private void runAnalysis(boolean all) {
    busy = true;
    cancel = false;
    transport.pause();
    editing = false;
    canvas.structureEditing(false);
    update();
    int first = all ? 0 : turns.page(), end = all ? score.pages : first + 1;
    boolean detailed = detailedAnalysis;
    worker.execute(
        () -> {
          long began = android.os.SystemClock.uptimeMillis();
          try {
            ScoreStructure result =
                AudiverisAnalysis.run(
                    activity.getApplicationContext(),
                    app.store.directory(score.id),
                    score,
                    first,
                    end,
                    () -> cancel || closed,
                    progress ->
                        app.main.post(
                            () -> {
                              if (!closed && !cancel) {
                                message = progress;
                                update();
                              }
                            }),
                    detailed);
            List<ScoreStructure.Measure> found = result.measures;
            if (cancel || closed) throw new CancellationException();
            app.main.post(
                () -> {
                  if (closed) return;
                  if (cancel) {
                    busy = false;
                    message = "已取消，原分析保留";
                    update();
                    return;
                  }
                  busy = false;
                  checkpoint();
                  data.measures.removeIf(
                      m -> m.regions().stream().anyMatch(r -> r.page >= first && r.page < end));
                  data.method = result.method;
                  if (all || data.measures.isEmpty()) {
                    data.numerator = result.numerator;
                    data.denominator = result.denominator;
                  }
                  data.measures.addAll(found);
                  data.changed();
                  data.boxes = true;
                  message = "检测到 " + found.size() + " 个小节候选 · 请校对确认";
                  save();
                  Diagnostics.event(
                      "structure_analysis",
                      "pages",
                      end - first,
                      "measures",
                      found.size(),
                      "duration_ms",
                      android.os.SystemClock.uptimeMillis() - began,
                      "method",
                      result.method);
                });
          } catch (CancellationException e) {
            app.main.post(
                () -> {
                  if (!closed) {
                    busy = false;
                    message = "已取消，原分析保留";
                    update();
                  }
                });
          } catch (Exception | OutOfMemoryError e) {
            app.main.post(
                () -> {
                  if (!closed) {
                    busy = false;
                    fail(e);
                  }
                });
          }
        });
  }

  private void timing() {
    if (busy) {
      Ui.toast(activity, "请等待分析完成");
      return;
    }
    LinearLayout form = Ui.column(activity);
    Ui.pad(form, 18, 8, 18, 12);
    EditText meter = Ui.input(activity, "拍号，例如 4/4", data.numerator + "/" + data.denominator);
    EditText bpm = Ui.input(activity, "速度 BPM", "" + score.bpm);
    Spinner unit = Ui.spinner(activity);
    unit.setAdapter(
        new ArrayAdapter<>(
            activity,
            android.R.layout.simple_spinner_dropdown_item,
            new String[] {"每拍四分音符", "每拍附点四分音符", "每拍八分音符", "每拍二分音符"}));
    double[] units = {1, 1.5, .5, 2};
    for (int i = 0; i < 4; i++) if (units[i] == data.tempoUnit) unit.setSelection(i);
    EditText route =
        Ui.input(
            activity,
            "留空顺序播放；反复如 1-8,1-6,9-16",
            PlaybackOrder.toMeasureNumbers(data.path, measureStarts));
    form.addView(Ui.text(activity, "拍号与 BPM 需人工确认。6/8、附点四分音符 = 60 时，每小节为 2 秒。", 13, Ui.MUTED));
    Ui.gap(form, 10);
    form.addView(Ui.text(activity, "拍号", 12, Ui.MUTED));
    form.addView(meter);
    Ui.gap(form, 8);
    form.addView(Ui.text(activity, "速度 BPM", 12, Ui.MUTED));
    form.addView(bpm);
    Ui.gap(form, 8);
    form.addView(Ui.text(activity, "速度记号的一拍", 12, Ui.MUTED));
    form.addView(unit);
    Ui.gap(form, 8);
    form.addView(Ui.text(activity, "播放顺序（使用框上的起始小节编号）", 12, Ui.MUTED));
    form.addView(route);
    CheckBox resetLengths = new CheckBox(activity);
    resetLengths.setText("按此拍号重置全部小节拍长（含弱起）");
    form.addView(resetLengths);
    AlertDialog d =
        new AlertDialog.Builder(activity)
            .setTitle("小节时间与播放路径")
            .setView(Ui.scroll(activity, form))
            .setNegativeButton("取消", null)
            .setPositiveButton("保存并归零", null)
            .create();
    d.setOnShowListener(
        v ->
            d.getButton(-1)
                .setOnClickListener(
                    x -> {
                      try {
                        String[] parts = meter.getText().toString().trim().split("/");
                        if (parts.length != 2) throw new IllegalArgumentException("拍号格式应为 4/4");
                        int n = Integer.parseInt(parts[0]),
                            den = Integer.parseInt(parts[1]),
                            b = Integer.parseInt(bpm.getText().toString());
                        if (n < 1
                            || n > 32
                            || !Set.of(1, 2, 4, 8, 16).contains(den)
                            || b < 20
                            || b > 300) throw new IllegalArgumentException("请检查拍号或速度（20–300）");
                        String path =
                            PlaybackOrder.fromMeasureNumbers(
                                route.getText().toString().trim(), measureStarts);
                        checkpoint();
                        transport.rewind();
                        if (resetLengths.isChecked()) for (var m : data.measures) m.quarters = -1;
                        data.numerator = n;
                        data.denominator = den;
                        data.tempoUnit = units[unit.getSelectedItemPosition()];
                        data.path = path;
                        score.bpm = b;
                        clockBpm = b;
                        clockOffset = score.offsetMs;
                        transport.metronome.bpm = b;
                        double pulses = n * 4.0 / den / data.tempoUnit;
                        if (Math.abs(pulses - Math.rint(pulses)) < .001
                            && pulses >= 1
                            && pulses <= 12) {
                          score.beats = (int) Math.round(pulses);
                          transport.metronome.beats = score.beats;
                        }
                        persist.run();
                        save();
                        d.dismiss();
                      } catch (Exception e) {
                        Ui.toast(activity, e.getMessage() == null ? "输入无效" : e.getMessage());
                      }
                    }));
    d.show();
  }

  @Override
  public void row(int page, float left, float top, float right, float bottom) {
    number(
        "补画谱行 · 小节数",
        "4",
        1,
        32,
        value -> {
          if (data.measures.size() + value > 10000) {
            Ui.toast(activity, "小节数量超过上限");
            return;
          }
          checkpoint();
          int id =
              data.measures.stream()
                      .filter(m -> m.page == page)
                      .mapToInt(m -> m.system)
                      .max()
                      .orElse(-1)
                  + 1;
          for (int i = 0; i < value; i++)
            data.measures.add(
                new ScoreStructure.Measure(
                    page,
                    id,
                    left + (right - left) * i / value,
                    top,
                    left + (right - left) * (i + 1) / value,
                    bottom));
          data.changed();
          save();
        });
  }

  @Override
  public void uncovered(int page, float x, float y) {
    if (!editing) return;
    var gap = StructureEdits.gapAt(data, page, x, y);
    if (gap == null) {
      Ui.toast(activity, "请在已有谱行的首尾空白处点选，或斜向拖出矩形补画新谱行");
      return;
    }
    String[] actions =
        gap.atRowEdge()
            ? new String[] {"补入 1 个小节", "补入多个小节…", "只扩展相邻小节到这里"}
            : new String[] {"补入 1 个小节", "补入多个小节…"};
    measurePanel =
        new AlertDialog.Builder(activity)
            .setTitle(gap.before == null ? "补齐行首" : gap.after == null ? "补齐行尾" : "补齐行内空缺")
            .setItems(
                actions,
                (d, which) -> {
                  IntConsumer insert =
                      count -> {
                        StructureEdits.validateInsert(data, gap, count);
                        checkpoint();
                        StructureEdits.insert(data, gap, count);
                        save();
                      };
                  if (which == 0) {
                    try {
                      insert.accept(1);
                    } catch (IllegalArgumentException e) {
                      Ui.toast(activity, e.getMessage());
                    }
                  } else if (which == 1) number("补入小节数", "1", 1, 32, insert);
                  else {
                    checkpoint();
                    StructureEdits.extend(data, gap);
                    save();
                  }
                })
            .setNegativeButton("取消", null)
            .show();
  }

  @Override
  public void selected(int index, int segment, float x) {
    if (index < 0 || index >= data.measures.size()) return;
    var m = data.measures.get(index);
    boolean reviewing = editing;
    String[] editActions = {
      "修改小节拍长",
      "从此小节变速",
      "在点击处拆分",
      "合并后一小节",
      "合并前一小节",
      "删除此小节（下一小节前移）",
      "均分此谱行",
      "删除此谱行",
      "撤销上次修改",
      "多小节休止 · 设置数量",
      "补齐行首 / 行尾的方法"
    };
    measurePanel =
        new AlertDialog.Builder(activity)
            .setTitle(
                "小节 " + measureStarts[index] + (m.continuations.isEmpty() ? "" : " · 跨行 / 跨页"))
            .setItems(
                reviewing
                    ? editActions
                    : new String[] {"从这里播放", "修改小节拍长", "从此小节变速", "多小节休止 · 设置数量"},
                (dialog, selected) -> {
                  int n = reviewing ? selected + 1 : selected == 3 ? 10 : selected;
                  if (n == 0) {
                    if (!data.reviewed) {
                      Ui.toast(activity, "请先确认布局");
                      return;
                    }
                    long ms = timeline.timeFor(index, score.bpm, score.offsetMs, data.tempoUnit);
                    if (ms < 0) {
                      Ui.toast(activity, "此小节不在播放顺序中");
                      return;
                    }
                    editing = false;
                    canvas.structureEditing(false);
                    onEnable.run();
                    save();
                    transport.seek(ms);
                    transport.play();
                    onPlayback.run();
                    return;
                  }
                  if (n == 1) {
                    decimal(
                        m.restMeasures > 1 ? "休止中每小节拍长 · 四分音符 = 1" : "小节拍长 · 四分音符 = 1",
                        data.barDuration(m),
                        .125,
                        128,
                        q -> {
                          checkpoint();
                          transport.pause();
                          m.quarters = q;
                          save();
                        });
                    return;
                  }
                  if (n == 2) {
                    number(
                        "从此小节使用 BPM · 0 清除变速",
                        "" + m.bpm,
                        0,
                        300,
                        v -> {
                          if (v != 0 && v < 20) {
                            Ui.toast(activity, "BPM 为 20–300，0 清除");
                            return;
                          }
                          checkpoint();
                          transport.rewind();
                          m.bpm = v;
                          save();
                        });
                    return;
                  }
                  if (n == 10) {
                    number(
                        "休止小节数 · 1 恢复普通小节",
                        "" + m.restMeasures,
                        1,
                        999,
                        count -> {
                          checkpoint();
                          transport.rewind();
                          m.restMeasures = count;
                          save();
                        });
                    return;
                  }
                  if (n == 11) {
                    new AlertDialog.Builder(activity)
                        .setTitle("补齐谱行")
                        .setMessage(
                            "在本行已有框的左侧或右侧，点一下遗漏小节的外边界，可补入一个或多个小节，也可只扩展相邻小节。已有分界和速度会保留。\n\n"
                                + "整行都未识别时，在谱面上斜向拖出矩形，再输入小节数。")
                        .setPositiveButton("知道了", null)
                        .show();
                    return;
                  }
                  if (n == 9) {
                    undo();
                    return;
                  }
                  if (n == 3) {
                    if (m.restMeasures > 1) {
                      Ui.toast(activity, "多小节休止请直接修改数量；恢复为 1 后可拆分几何框");
                      return;
                    }
                    if (data.measures.size() >= 10000) {
                      Ui.toast(activity, "小节数量超过上限");
                      return;
                    }
                    var pieces = m.regions();
                    var r = pieces.get(segment);
                    if (x - r.left < .008 || r.right - x < .008) {
                      Ui.toast(activity, "请在小节内部点选分界");
                      return;
                    }
                    checkpoint();
                    var second =
                        new ScoreStructure.Measure(r.page, r.system, x, r.top, r.right, r.bottom);
                    for (int k = segment + 1; k < pieces.size(); k++)
                      second.continuations.add(pieces.get(k));
                    r.right = x;
                    while (m.continuations.size() > segment)
                      m.continuations.remove(m.continuations.size() - 1);
                    m.quarters = -1;
                    data.measures.add(index + 1, second);
                  }
                  if (n == 4 || n == 5) {
                    int first = n == 4 ? index : index - 1;
                    if (first < 0 || first + 1 >= data.measures.size()) {
                      Ui.toast(activity, "没有相邻小节");
                      return;
                    }
                    checkpoint();
                    data.merge(first, false);
                  }
                  if (n == 6) {
                    checkpoint();
                    data.delete(index);
                  }
                  if (n == 7 || n == 8) {
                    var r = m.regions().get(segment);
                    if (data.measures.stream()
                        .anyMatch(
                            bar ->
                                !bar.continuations.isEmpty()
                                    && bar.regions().stream()
                                        .anyMatch(p -> p.page == r.page && p.system == r.system))) {
                      Ui.toast(activity, "请先拆开此谱行的跨行小节，再整行修改");
                      return;
                    }
                    float l = 1, end = 0;
                    for (var bar : data.measures)
                      if (bar.page == r.page && bar.system == r.system) {
                        l = Math.min(l, bar.left);
                        end = Math.max(end, bar.right);
                      }
                    final float left = l, right = end;
                    IntConsumer replace =
                        count -> {
                          long replaced =
                              data.measures.stream()
                                  .filter(bar -> bar.page == r.page && bar.system == r.system)
                                  .count();
                          if (data.measures.size() - replaced + count > 10000)
                            throw new IllegalArgumentException("小节数量超过上限");
                          checkpoint();
                          data.measures.removeIf(
                              bar -> bar.page == r.page && bar.system == r.system);
                          for (int k = 0; k < count; k++)
                            data.measures.add(
                                new ScoreStructure.Measure(
                                    r.page,
                                    r.system,
                                    left + (right - left) * k / count,
                                    r.top,
                                    left + (right - left) * (k + 1) / count,
                                    r.bottom));
                          data.changed();
                          save();
                        };
                    if (n == 7) number("均分此谱行的小节数", "4", 1, 32, replace);
                    else
                      new AlertDialog.Builder(activity)
                          .setTitle("删除此谱行标记？")
                          .setNegativeButton("取消", null)
                          .setPositiveButton("删除", (d, w) -> replace.accept(0))
                          .show();
                    return;
                  }
                  data.changed();
                  save();
                })
            .show();
  }

  private void decimal(
      String title,
      double value,
      double min,
      double max,
      java.util.function.DoubleConsumer change) {
    EditText input = Ui.input(activity, title, "" + value);
    input.setInputType(
        android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
    AlertDialog d =
        new AlertDialog.Builder(activity)
            .setTitle(title)
            .setView(input)
            .setNegativeButton("取消", null)
            .setPositiveButton("保存", null)
            .create();
    d.setOnShowListener(
        v ->
            d.getButton(-1)
                .setOnClickListener(
                    w -> {
                      try {
                        double n = Double.parseDouble(input.getText().toString());
                        if (!Double.isFinite(n) || n < min || n > max)
                          throw new NumberFormatException();
                        change.accept(n);
                        d.dismiss();
                      } catch (Exception e) {
                        Ui.toast(activity, "请输入 " + min + "–" + max);
                      }
                    }));
    measurePanel = d;
    d.show();
  }

  private void number(String title, String value, int min, int max, IntConsumer changed) {
    EditText input = Ui.input(activity, title, value);
    input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
    AlertDialog d =
        new AlertDialog.Builder(activity)
            .setTitle(title)
            .setView(input)
            .setNegativeButton("取消", null)
            .setPositiveButton("保存", null)
            .create();
    d.setOnShowListener(
        v ->
            d.getButton(-1)
                .setOnClickListener(
                    w -> {
                      try {
                        int n = Integer.parseInt(input.getText().toString());
                        if (n < min || n > max) throw new NumberFormatException();
                        changed.accept(n);
                        d.dismiss();
                      } catch (NumberFormatException e) {
                        Ui.toast(activity, "请输入 " + min + "–" + max);
                      } catch (IllegalArgumentException e) {
                        Ui.toast(activity, e.getMessage());
                      }
                    }));
    measurePanel = d;
    d.show();
  }

  @Override
  public void close() {
    closed = true;
    cancel = true;
    worker.shutdown();
    if (panel != null) panel.dismiss();
    if (pendingImport != null) pendingImport.dismiss();
    if (measurePanel != null) measurePanel.dismiss();
    canvas.structureListener = null;
  }
}
