package org.folio.score.ui;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.folio.score.FolioApp;
import org.folio.score.audio.PcmAudio;
import org.folio.score.audio.PracticeTransport;
import org.folio.score.data.*;
import org.folio.score.diagnostics.*;
import org.folio.score.importer.*;
import org.folio.score.reader.*;

public final class ReaderActivity extends androidx.activity.ComponentActivity
    implements ScoreCanvas.Listener, PageTurnController.Input {
  private static final int AUDIO = 21, EXPORT = 22;
  private FolioApp app;
  private Score score;
  private ScoreCanvas canvas;
  private PageTurnController turns;
  private PracticeTransport transport;
  private org.folio.score.structure.StructureControls structure;
  private AlertDialog tempoPanel;
  private org.folio.score.input.HandsFreeControls inputs;
  private TextView inputBadge;
  private boolean landscape;
  private FrameLayout root;
  private View beatGlow;
  private LinearLayout top, bottom, penTools;
  private TextView settingsButton, penButton, audioButton, penBadge, tempoToggle;
  private SplitControl tempoControl, audioControl, penControl;
  private PaperStyle paper;
  private final Runnable autoHide = () -> setChrome(false);
  private TextView pageText, bpmText, saveText, beatText, modeText, audioInfo, audioToggle;
  private SeekBar pageSeek, audioSeek;
  private boolean chrome = true, recordCues, followCues, scrubbing, receiverRegistered;
  private TreeMap<Long, Integer> cues = new TreeMap<>();
  private int lastCue = -1;
  private long lastTap;
  private final Deque<Long> tapIntervals = new ArrayDeque<>();
  private final Handler handler = new Handler(Looper.getMainLooper());
  private final BroadcastReceiver noisy =
      new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) {
          if (transport != null) transport.pause();
        }
      };
  private final Runnable tick =
      new Runnable() {
        public void run() {
          if (transport == null) return;
          long position = transport.audioPosition();
          if (followCues && transport.audioPlaying()) {
            var entry = cues.floorEntry(position);
            if (entry != null && entry.getValue() != lastCue) {
              lastCue = entry.getValue();
              canvas.flush();
              Diagnostics.event(
                  "audio_cue",
                  "before",
                  turns.position(),
                  "requested",
                  lastCue,
                  "audio_ms",
                  position);
              turns.jump(lastCue);
              showPosition();
            }
          }
          if (audioInfo != null)
            audioInfo.setText(
                (transport.counting()
                        ? "预备拍中"
                        : transport.loading()
                            ? "正在准备同步音频…"
                            : score.audio.isEmpty()
                                ? "未绑定伴奏"
                                : (score.audioTitle.isEmpty() ? "已绑定伴奏" : score.audioTitle))
                    + "\n"
                    + time(position)
                    + " / "
                    + time(transport.duration())
                    + "  ·  "
                    + cues.size()
                    + " 个翻页点");
          if (audioSeek != null && !scrubbing) {
            audioSeek.setMax((int) Math.max(1, transport.duration()));
            audioSeek.setProgress((int) position);
          }
          if (structure != null) structure.tick();
          if (inputs != null)
            inputs.suspendCamera(
                (structure != null && structure.blocksCamera())
                    || followCues && transport.audioPlaying());
          handler.postDelayed(this, structure != null && structure.following() ? 40 : 100);
        }
      };

  @Override
  public void onCreate(Bundle saved) {
    super.onCreate(saved);
    app = (FolioApp) getApplication();
    score = app.store.get(getIntent().getStringExtra("score"));
    if (score == null) {
      Ui.toast(this, "这份乐谱不存在");
      finish();
      return;
    }
    if (saved != null) {
      score.position = saved.getInt("position", score.position);
      score.half = saved.getBoolean("half", score.half);
      chrome = saved.getBoolean("chrome", true);
      score.spread = saved.getBoolean("spread", score.spread);
      score.spreadSlide = saved.getBoolean("spreadSlide", score.spreadSlide);
    }
    landscape =
        getResources().getConfiguration().orientation
            == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
    turns = new PageTurnController(score.pages, score.position, score.half);
    turns.spread(landscape && score.spread, score.spreadSlide);
    cues = app.store.cues(score.id);
    transport = new PracticeTransport(this);
    transport.metronome.sound = getPreferences(0).getInt("clickSound", 0);
    transport.metronome.volume = getPreferences(0).getFloat("clickVolume", .8f);
    transport.metronome.bpm = score.bpm;
    transport.metronome.beats = score.beats;
    transport.metronome.offsetMs = score.offsetMs;
    transport.loop(score.loop);
    transport.loopRange(score.loopA, score.loopB);
    transport.speed(score.practiceSpeed);
    transport.musicVolume(score.audioVolume);
    transport.countInBars = score.countInBars;
    transport.metronome.subdivision = score.subdivision;
    transport.metronome.visual = score.visualBeat;
    transport.metronome.audible = score.clickAudible;
    transport.metronome.accent = score.accentBeat;
    transport.clicks(getPreferences(0).getBoolean("cursorClicks", true));
    transport.listener =
        new PracticeTransport.Listener() {
          public void changed() {
            Diagnostics.event(
                "transport_state",
                "audio_playing",
                transport.audioPlaying(),
                "metronome",
                transport.metronome.running(),
                "loading",
                transport.loading(),
                "audio_ms",
                transport.audioPosition());
            updateTransport();
          }

          public void error(String message) {
            Diagnostics.event("transport_error");
            Ui.toast(ReaderActivity.this, message);
            updateTransport();
          }
        };
    transport.metronome.listener =
        beat ->
            handler.post(
                () -> {
                  if (beatGlow != null && transport.metronome.visual) {
                    beatGlow.animate().cancel();
                    beatGlow.setAlpha(beat == 0 ? .75f : .35f);
                    beatGlow.animate().alpha(0).setDuration(160).start();
                  }
                  if (beatText != null && transport.metronome.running())
                    beatText.setText(
                        "●"
                            + "  ○".repeat(Math.max(0, score.beats - 1))
                            + "   "
                            + (beat + 1)
                            + " / "
                            + score.beats);
                });
    paper = PaperStyle.from(getPreferences(0).getString("paper", "IVORY"));
    build();
    canvas.depth(getPreferences(0).getBoolean("paperDepth", true));
    canvas.animations(getPreferences(0).getBoolean("pageAnimation", true));
    structure =
        new org.folio.score.structure.StructureControls(
            this,
            score,
            canvas,
            transport,
            turns,
            root,
            position -> {
              canvas.flush();
              turns.jump(position);
              showPosition();
            },
            this::persist,
            () -> {
              followCues = false;
              lastCue = -1;
            },
            this::focusIfPlaying);
    structure.onEdit =
        () -> {
          setChrome(true);
          root.post(
              () -> {
                canvas.editingInsets(top.getHeight() + Ui.dp(this, 56), bottom.getHeight());
                structure.chrome(chrome, top.getHeight());
                if (inputs != null) inputs.suspendCamera(structure.blocksCamera());
              });
        };
    inputs =
        new org.folio.score.input.HandsFreeControls(
            this,
            this,
            () -> {
              if ((!hasWindowFocus() && (inputs == null || !inputs.hasFocusedSettings()))
                  || canvas.drawing()) {
                Diagnostics.event(
                    "reader_input_blocked",
                    "focused",
                    hasWindowFocus(),
                    "drawing",
                    canvas.drawing());
                return false;
              }
              return true;
            },
            text -> {
              inputBadge.setText(text);
              inputBadge.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
            });
    getOnBackPressedDispatcher()
        .addCallback(
            this,
            new androidx.activity.OnBackPressedCallback(true) {
              @Override
              public void handleOnBackPressed() {
                if (structure != null && structure.cancelEditing()) return;
                finish();
              }
            });
    root.post(() -> structure.chrome(chrome, top.getHeight()));
    applyBrightness();
    if (saved != null) {
      canvas.stylusOnly(!saved.getBoolean("finger", false));
      canvas.pen(saved.getBoolean("pen", false));
    }
    if (saved == null) handler.postDelayed(autoHide, 2400);
    score.opened = System.currentTimeMillis();
    persist();
    inputs.actionSink(this::performAction);
    if (!score.audio.isEmpty())
      transport.load(new File(app.store.directory(score.id), score.audio));
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    handler.post(tick);
    if (Build.VERSION.SDK_INT >= 33)
      registerReceiver(
          noisy,
          new IntentFilter(android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY),
          Context.RECEIVER_NOT_EXPORTED);
    else
      registerReceiver(
          noisy, new IntentFilter(android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY));
    receiverRegistered = true;
  }

  private TextView control(String text, Runnable action) {
    TextView view = Ui.small(this, text, action);
    if (landscape) {
      view.setMinHeight(Ui.dp(this, 36));
      Ui.pad(view, 10, 3, 10, 3);
      view.setTextSize(12);
    }
    return view;
  }

  private void toggleTurnMode() {
    if (turns.spread()) {
      score.spreadSlide = !score.spreadSlide;
      turns.spread(true, score.spreadSlide);
    } else turns.half(!turns.half());
  }

  private void build() {
    root = new FrameLayout(this);
    root.setBackgroundColor(Ui.BG);
    setContentView(root);
    androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
    top = Ui.row(this);
    Ui.pad(top, 12, 8, 14, 8);
    top.setBaselineAligned(false);
    TextView backButton = Ui.text(this, "‹", 30, Ui.GREEN);
    backButton.setGravity(Gravity.CENTER);
    backButton.setIncludeFontPadding(false);
    backButton.setContentDescription("返回谱库");
    backButton.setFocusable(true);
    backButton.setBackground(
        new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x2237634F),
            null,
            Ui.bg(android.graphics.Color.WHITE, Ui.dp(this, 10))));
    backButton.setOnClickListener(
        v -> {
          if (structure == null || !structure.cancelEditing()) finish();
        });
    Ui.tapOnly(backButton);
    top.addView(
        backButton,
        new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, landscape ? 36 : 48)));
    View separator = new View(this);
    separator.setBackgroundColor(Ui.LINE);
    top.addView(separator, new LinearLayout.LayoutParams(Ui.dp(this, 1), Ui.dp(this, 22)));
    Ui.gap(top, 12);
    LinearLayout titles = Ui.column(this);
    TextView title = Ui.title(this, score.title, 17);
    title.setSingleLine(true);
    title.setEllipsize(android.text.TextUtils.TruncateAt.END);
    titles.addView(title);
    if (!landscape)
      titles.addView(
          Ui.text(this, score.composer.isBlank() ? score.kind : score.composer, 11, Ui.MUTED));
    top.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
    Ui.gap(top, 8);
    settingsButton = control("•••", this::readerMenu);
    settingsButton.setContentDescription("读谱设置");
    Ui.tapOnly(settingsButton);
    top.addView(settingsButton);
    top.setBackgroundColor(0xFFF6F5F0);
    top.setElevation(Ui.dp(this, 5));
    canvas = new ScoreCanvas(this, score);
    canvas.listener = this;
    canvas.paper(paper);
    root.addView(canvas, new FrameLayout.LayoutParams(-1, -1));
    beatGlow = new View(this);
    android.graphics.drawable.GradientDrawable edge =
        new android.graphics.drawable.GradientDrawable();
    edge.setColor(android.graphics.Color.TRANSPARENT);
    edge.setStroke(Ui.dp(this, 5), Ui.GREEN);
    beatGlow.setBackground(edge);
    beatGlow.setAlpha(0);
    beatGlow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    root.addView(beatGlow, new FrameLayout.LayoutParams(-1, -1));
    root.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
    bottom = Ui.column(this);
    Ui.pad(bottom, 14, 8, 14, 10);
    bottom.setBackgroundColor(0xFFF6F5F0);
    bottom.setElevation(Ui.dp(this, landscape ? 3 : 8));
    root.addView(bottom, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
    androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(
        root,
        (v, insets) -> {
          var safe =
              insets.getInsetsIgnoringVisibility(
                  androidx.core.view.WindowInsetsCompat.Type.systemBars()
                      | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
          top.setPadding(
              Ui.dp(this, 12) + safe.left,
              Ui.dp(this, landscape ? 3 : 8) + safe.top,
              Ui.dp(this, 14) + safe.right,
              Ui.dp(this, landscape ? 3 : 8));
          bottom.setPadding(
              Ui.dp(this, 14) + safe.left,
              Ui.dp(this, landscape ? 3 : 8),
              Ui.dp(this, 14) + safe.right,
              Ui.dp(this, landscape ? 3 : 10) + safe.bottom);
          return insets;
        });
    LinearLayout progress = Ui.row(this);
    TextView previous = control("‹", () -> turn(PageTurnController.Command.PREVIOUS));
    previous.setContentDescription("上一页");
    progress.addView(previous);
    Ui.gap(progress, 8);
    pageText = Ui.title(this, "", 13);
    pageText.setMinWidth(Ui.dp(this, 92));
    pageText.setGravity(Gravity.CENTER);
    pageText.setOnClickListener(v -> jumpDialog());
    progress.addView(pageText);
    pageSeek = new SeekBar(this);
    pageSeek.setMax(Math.max(0, score.pages - 1));
    progress.addView(pageSeek, new LinearLayout.LayoutParams(0, Ui.dp(this, 36), 1));
    pageSeek.setContentDescription("乐谱页码");
    pageSeek.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onProgressChanged(SeekBar s, int p, boolean user) {}

          public void onStartTrackingTouch(SeekBar s) {
            canvas.flush();
          }

          public void onStopTrackingTouch(SeekBar s) {
            manualJump(s.getProgress() * 2);
          }
        });
    TextView next = control("›", () -> turn(PageTurnController.Command.NEXT));
    next.setContentDescription("下一页");
    progress.addView(next);
    bottom.addView(progress);
    Ui.gap(bottom, landscape ? 3 : 8);
    FlowControls controls = new FlowControls(this);
    TextView rewind =
        control("↤ 开头", () -> performAction(org.folio.score.input.ReaderAction.REWIND));
    rewind.setContentDescription("回到开头：暂停并重置伴奏、节拍和页码");
    controls.addView(rewind);
    bpmText =
        control(
            score.bpm + " BPM",
            () -> {
              handler.removeCallbacks(autoHide);
              structure.togglePlayback();
            });
    bpmText.setContentDescription("小节光标播放或暂停");
    tempoControl = new SplitControl(this, bpmText, "光标速度与节拍器设置", this::tempoDialog, landscape);
    controls.addView(tempoControl);
    audioButton =
        control(
            "♫ 伴奏",
            () -> {
              handler.removeCallbacks(autoHide);
              if (!transport.hasAudio()) audioDialog();
              else toggleAccompaniment();
            });
    audioButton.setContentDescription("伴奏播放或暂停");
    audioControl = new SplitControl(this, audioButton, "伴奏详细设置", this::audioDialog, landscape);
    controls.addView(audioControl);
    penButton =
        control(
            "✎ 批注",
            () -> {
              handler.removeCallbacks(autoHide);
              canvas.flush();
              canvas.pen(!canvas.pen());
            });
    penButton.setContentDescription("开启或关闭批注");
    penControl = new SplitControl(this, penButton, "批注详细设置", this::penDialog, landscape);
    controls.addView(penControl);
    modeText =
        control(
            "",
            () -> {
              canvas.flush();
              toggleTurnMode();
              showPosition();
            });
    controls.addView(modeText);
    controls.addView(control("☆ 书签", this::bookmarkMenu));
    bottom.addView(controls, new LinearLayout.LayoutParams(-1, -2));
    Ui.gap(bottom, landscape ? 2 : 6);
    penTools = Ui.row(this);
    penTools.addView(control("蓝笔", () -> canvas.color(0xFF2C5896)));
    Ui.gap(penTools, 6);
    penTools.addView(control("红笔", () -> canvas.color(0xFFBC4D43)));
    Ui.gap(penTools, 6);
    penTools.addView(control("橡皮", () -> canvas.eraser(true)));
    Ui.gap(penTools, 6);
    penTools.addView(control("撤销", canvas::undo));
    Ui.gap(penTools, 6);
    penTools.addView(control("笔设置", this::penDialog));
    HorizontalScrollView penScroll = Ui.horizontal(this, penTools);
    bottom.addView(penScroll);
    penScroll.setVisibility(View.GONE);
    penBadge = Ui.button(this, "✎ 批注中 · 完成", true, () -> canvas.pen(false));
    FrameLayout.LayoutParams badgePosition =
        new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
    badgePosition.setMargins(Ui.dp(this, 16), Ui.dp(this, 36), Ui.dp(this, 16), 0);
    root.addView(penBadge, badgePosition);
    penBadge.setVisibility(View.GONE);
    saveText = Ui.text(this, "工具栏即将收起 · 轻点中央唤回", 10, Ui.MUTED);
    saveText.setGravity(Gravity.CENTER);
    bottom.addView(saveText);
    if (landscape) saveText.setVisibility(View.GONE);
    inputBadge = Ui.text(this, "", 10, Ui.GREEN);
    Ui.pad(inputBadge, 8, 3, 8, 3);
    inputBadge.setBackground(Ui.bg(0xEAF6F5F0, Ui.dp(this, 10)));
    inputBadge.setContentDescription("免手翻页状态，点按打开翻页配置");
    inputBadge.setOnClickListener(
        v -> {
          if (inputs != null) inputs.show();
        });
    FrameLayout.LayoutParams inputPosition =
        new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
    inputPosition.setMargins(Ui.dp(this, 12), Ui.dp(this, landscape ? 60 : 96), 0, 0);
    root.addView(inputBadge, inputPosition);
    inputBadge.setVisibility(View.GONE);
    showPosition();
    setChrome(chrome);
    updateTransport();
  }

  private void showPosition() {
    Diagnostics.event(
        "reader_position",
        "position",
        turns.position(),
        "pages",
        score.pages,
        "half",
        turns.half(),
        "spread",
        turns.spread(),
        "slide",
        turns.slide(),
        "landscape",
        landscape);
    canvas.display(turns);
    score.position = turns.position();
    score.half = turns.half();
    pageText.setText(
        (turns.spread()
                ? (turns.page() + 1)
                    + (turns.upperPage() == turns.page() ? "" : "–" + (turns.upperPage() + 1))
                : String.valueOf(turns.page() + 1))
            + " / "
            + score.pages
            + (turns.mixed() ? " · 上 " + (turns.upperPage() + 1) : ""));
    pageSeek.setProgress(turns.page());
    modeText.setText(
        turns.spread() ? (turns.slide() ? "▥ 滑动一页" : "▤ 双页翻") : (turns.half() ? "◐ 半页翻" : "▤ 整页翻"));
    Ui.active(modeText, turns.spread() ? turns.slide() : turns.half());
    persist();
  }

  @Override
  public void turn(PageTurnController.Command command) {
    dispatch(command, "touch_or_key");
  }

  @Override
  public void dispatch(PageTurnController.Command command, String source) {
    int before = turns.position();
    canvas.flush();
    boolean changed = turns.turn(command);
    Diagnostics.event(
        "page_turn",
        "source",
        source,
        "command",
        command.name(),
        "before",
        before,
        "after",
        turns.position(),
        "changed",
        changed);
    if (changed) {
      finishManualTurn(before);
    } else Ui.toast(this, command == PageTurnController.Command.NEXT ? "已到最后一页" : "已到第一页");
  }

  @Override
  public void dispatch(PageTurnController.Command command) {
    turn(command);
  }

  private void performAction(org.folio.score.input.ReaderAction action) {
    switch (action) {
      case NEXT, PREVIOUS, FIRST, LAST ->
          dispatch(PageTurnController.Command.valueOf(action.name()), "control");
      case REWIND -> rewindPractice();
      case AUDIO -> toggleAccompaniment();
      case METRONOME -> {
        transport.toggleMetronome();
        if (transport.metronome.running()) focusIfPlaying();
      }
      case SEEK_BACK -> transport.seek(transport.audioPosition() - 5000);
      case SEEK_FORWARD -> transport.seek(transport.audioPosition() + 5000);
      case NEXT_CUE -> {
        var cue = cues.higherEntry(transport.audioPosition() + 100);
        if (cue != null) {
          transport.seek(cue.getKey());
          canvas.flush();
          turns.jump(cue.getValue());
          lastCue = turns.position();
          showPosition();
        } else Ui.toast(this, "没有后续伴奏定位点");
      }
      case TEMPO_DOWN, TEMPO_UP -> {
        score.bpm =
            Math.max(
                20,
                Math.min(
                    300,
                    score.bpm + (action == org.folio.score.input.ReaderAction.TEMPO_UP ? 5 : -5)));
        transport.metronome.bpm = score.bpm;
        bpmText.setText(score.bpm + " BPM");
        persist();
      }
    }
  }

  private void rewindPractice() {
    handler.removeCallbacks(autoHide);
    canvas.flush();
    Diagnostics.event("practice_rewind", "before", turns.position());
    transport.rewind();
    turns.jump(0);
    canvas.resetZoom();
    lastCue = -1;
    showPosition();
    if (beatText != null) beatText.setText("已归零 · 从第一拍开始");
    saveText.setText("已回到开头 · 伴奏与节拍已暂停");
  }

  private void focusIfPlaying() {
    if (chrome && (transport.playing() || transport.audioQueued())) setChrome(false);
  }

  private void toggleAccompaniment() {
    transport.toggleAudio();
    lastCue = -1;
    if (transport.audioPlaying() || transport.audioQueued()) focusIfPlaying();
  }

  private void manualJump(int position) {
    int before = turns.position();
    canvas.flush();
    Diagnostics.event("page_jump", "before", before, "requested", position);
    turns.jump(position);
    finishManualTurn(before);
  }

  private void finishManualTurn(int before) {
    showPosition();
    if (turns.position() != before) {
      // Recording is a live annotation to the accompaniment clock.
      if (recordCues && transport.audioPlaying()) recordPosition();
      else if (structure != null) structure.navigation(before, cues);
    }
    lastCue = turns.position();
  }

  private void recordPosition() {
    if (recordCues && transport.audioPlaying()) {
      long ms = transport.position();
      int p = turns.position();
      cues.put(ms, p);
      app.io.execute(() -> app.store.cue(score.id, ms, p));
    }
  }

  @Override
  public void center() {
    setChrome(!chrome);
  }

  private void setChrome(boolean visible) {
    if (structure != null && structure.editing()) visible = true;
    chrome = visible;
    if (structure != null) structure.chrome(visible, top.getHeight());
    if (saveText != null && !canvas.pen()) saveText.setText("轻点中央切换专注阅读");
    handler.removeCallbacks(autoHide);
    slide(top, visible, -1);
    slide(bottom, visible, 1);
    var controller = androidx.core.view.WindowCompat.getInsetsController(getWindow(), root);
    controller.setSystemBarsBehavior(
        androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
    controller.setAppearanceLightStatusBars(true);
    if (visible) controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars());
    else controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars());
    if (penBadge != null)
      penBadge.setVisibility(!visible && canvas.pen() ? View.VISIBLE : View.GONE);
  }

  private void slide(View view, boolean visible, int direction) {
    view.animate().cancel();
    if (visible) {
      boolean hidden = view.getVisibility() != View.VISIBLE;
      view.setVisibility(View.VISIBLE);
      if (hidden) {
        view.setTranslationY(direction * view.getHeight());
        view.setAlpha(0);
      }
      view.animate()
          .translationY(0)
          .alpha(1)
          .setDuration(240)
          .setInterpolator(new android.view.animation.DecelerateInterpolator())
          .start();
    } else
      view.animate()
          .translationY(direction * view.getHeight())
          .alpha(0)
          .setDuration(220)
          .withEndAction(
              () -> {
                if (!chrome) view.setVisibility(View.INVISIBLE);
              })
          .start();
  }

  @Override
  public void penChanged(boolean enabled) {
    if (penButton == null) return;
    if (penControl != null) penControl.active(enabled);
    penButton.setText(enabled ? "✎ 批注中" : "✎ 批注");
    ((View) penTools.getParent()).setVisibility(enabled ? View.VISIBLE : View.GONE);
    penBadge.setVisibility(enabled && !chrome ? View.VISIBLE : View.GONE);
    saveText.setText(enabled ? "批注已开启 · 手指仍可翻页，笔可直接书写" : "轻点中央唤回工具栏");
  }

  @Override
  public void saved() {
    saveText.setText("笔迹已保存 · 轻点中央专注读谱");
  }

  @Override
  public void error(String message) {
    Ui.toast(this, message);
  }

  private void persist() {
    if (score == null) return;
    Score snapshot = score.copy();
    app.io.execute(
        () -> {
          try {
            app.store.saveReading(snapshot);
          } catch (Exception e) {
            handler.post(() -> Ui.toast(this, "阅读设置未能保存"));
          }
        });
  }

  private void updateTransport() {
    if (bpmText == null) return;
    tempoControl.active(transport.playing());
    bpmText.setText((transport.playing() ? "Ⅱ " : "▶ ") + score.bpm + " BPM");
    audioControl.active(transport.audioPlaying());
    audioButton.setText(
        transport.audioQueued() ? "… 待播放" : transport.audioPlaying() ? "Ⅱ 伴奏" : "♫ 伴奏");
    if (tempoToggle != null) {
      tempoToggle.setText(transport.clicks() ? "✓ 节拍器已开启" : "节拍器 · 关闭");
      Ui.active(tempoToggle, transport.clicks());
    }
    if (audioToggle != null) {
      audioToggle.setText(transport.audioPlaying() ? "Ⅱ 暂停伴奏" : "▶ 播放伴奏");
      Ui.active(audioToggle, transport.audioPlaying());
    }
  }

  private void jumpDialog() {
    EditText field = Ui.input(this, "1–" + score.pages, "" + (turns.page() + 1));
    field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
    LinearLayout form = Ui.column(this);
    Ui.pad(form, 18, 8, 18, 8);
    form.addView(field);
    new AlertDialog.Builder(this)
        .setTitle("跳转到页码")
        .setView(Ui.scroll(this, form))
        .setNegativeButton("取消", null)
        .setPositiveButton(
            "跳转",
            (d, n) -> {
              try {
                int p = Integer.parseInt(field.getText().toString());
                if (p < 1 || p > score.pages) throw new NumberFormatException();
                manualJump((p - 1) * 2);
              } catch (Exception e) {
                Ui.toast(this, "请输入有效页码");
              }
            })
        .show();
  }

  private void tempoDialog() {
    handler.removeCallbacks(autoHide);
    LinearLayout form = Ui.column(this);
    Ui.pad(form, 24, 10, 24, 14);
    TextView number = Ui.title(this, "" + score.bpm, 52);
    number.setGravity(Gravity.CENTER);
    form.addView(number);
    Ui.gap(form, 12);
    SeekBar speed = new SeekBar(this);
    speed.setMax(280);
    speed.setProgress(score.bpm - 20);
    speed.setContentDescription("节拍器速度");
    form.addView(speed);
    java.util.function.IntConsumer set =
        value -> {
          score.bpm = Math.max(20, Math.min(300, value));
          score.tempoDetected = false;
          score.tempoStatus = "手动设定";
          score.tempoEvidence = "";
          transport.metronome.bpm = score.bpm;
          number.setText("" + score.bpm);
          bpmText.setText(score.bpm + " BPM");
          speed.setProgress(score.bpm - 20);
          persist();
        };
    speed.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onProgressChanged(SeekBar s, int p, boolean user) {
            if (user) set.accept(p + 20);
          }

          public void onStartTrackingTouch(SeekBar s) {}

          public void onStopTrackingTouch(SeekBar s) {}
        });
    LinearLayout buttons = Ui.row(this);
    buttons.addView(Ui.small(this, "−", () -> set.accept(score.bpm - 1)), Ui.weight());
    Ui.gap(buttons, 8);
    buttons.addView(
        Ui.small(
            this,
            "轻拍测速",
            () -> {
              long now = SystemClock.elapsedRealtime();
              if (now - lastTap > 2000) tapIntervals.clear();
              else if (lastTap > 0) {
                tapIntervals.add(now - lastTap);
                while (tapIntervals.size() > 5) tapIntervals.removeFirst();
                long sum = 0;
                for (long interval : tapIntervals) sum += interval;
                set.accept((int) (60000.0 / (sum / (double) tapIntervals.size())));
              }
              lastTap = now;
            }),
        Ui.weight());
    Ui.gap(buttons, 8);
    buttons.addView(Ui.small(this, "＋", () -> set.accept(score.bpm + 1)), Ui.weight());
    form.addView(buttons);
    Ui.gap(form, 16);
    LinearLayout meter = Ui.row(this);
    meter.addView(Ui.text(this, "每小节拍数", 14, Ui.INK), Ui.weight());
    Spinner beats = Ui.spinner(this);
    String[] meters = new String[12];
    for (int i = 0; i < 12; i++) meters[i] = "" + (i + 1);
    beats.setAdapter(
        new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, meters));
    beats.setSelection(score.beats - 1);
    beats.setOnItemSelectedListener(
        new android.widget.AdapterView.OnItemSelectedListener() {
          public void onItemSelected(android.widget.AdapterView<?> p, View v, int pos, long id) {
            score.beats = pos + 1;
            transport.metronome.beats = score.beats;
            persist();
          }

          public void onNothingSelected(android.widget.AdapterView<?> p) {}
        });
    meter.addView(beats);
    form.addView(meter);
    practiceChoice(
        form,
        "输出",
        new String[] {"声音与边缘节拍提示", "仅声音", "仅边缘节拍提示", "关闭"},
        !transport.clicks() ? 3 : score.clickAudible ? (score.visualBeat ? 0 : 1) : 2,
        n -> {
          score.clickAudible = n == 0 || n == 1;
          score.visualBeat = n == 0 || n == 2;
          transport.clicks(n != 3);
          getPreferences(0).edit().putBoolean("cursorClicks", n != 3).apply();
          transport.metronome.audible = score.clickAudible;
          transport.metronome.visual = score.visualBeat;
          persist();
        });
    practiceChoice(
        form,
        "伴奏从开头播放前的预备拍",
        new String[] {"无", "1 小节", "2 小节", "3 小节", "4 小节"},
        score.countInBars,
        n -> {
          score.countInBars = n;
          transport.countInBars = n;
          persist();
        });
    practiceChoice(
        form,
        "细分",
        new String[] {"每拍一下", "二等分", "三连音", "四等分"},
        score.subdivision - 1,
        n -> {
          score.subdivision = n + 1;
          transport.metronome.subdivision = n + 1;
          persist();
        });
    Switch accent = new Switch(this);
    accent.setText("第一拍重音");
    accent.setChecked(score.accentBeat);
    accent.setOnCheckedChangeListener(
        (v, on) -> {
          score.accentBeat = on;
          transport.metronome.accent = on;
          persist();
        });
    form.addView(accent);
    Ui.gap(form, 12);
    form.addView(Ui.text(this, "音色 · Ludwig Peter Müller / CC0", 12, Ui.MUTED));
    Spinner timbre = Ui.spinner(this);
    timbre.setAdapter(
        new ArrayAdapter<>(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            org.folio.score.audio.ClickSamples.NAMES));
    timbre.setSelection(transport.metronome.sound);
    timbre.setOnItemSelectedListener(
        new AdapterView.OnItemSelectedListener() {
          public void onItemSelected(AdapterView<?> p, View v, int n, long id) {
            transport.metronome.sound = n;
            getPreferences(0).edit().putInt("clickSound", n).apply();
          }

          public void onNothingSelected(AdapterView<?> p) {}
        });
    form.addView(timbre);
    form.addView(Ui.text(this, "节拍音量", 12, Ui.MUTED));
    SeekBar volume = new SeekBar(this);
    volume.setProgress((int) (transport.metronome.volume * 100));
    volume.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onProgressChanged(SeekBar s, int p, boolean user) {
            transport.metronome.volume = p / 100f;
            getPreferences(0).edit().putFloat("clickVolume", p / 100f).apply();
          }

          public void onStartTrackingTouch(SeekBar s) {}

          public void onStopTrackingTouch(SeekBar s) {}
        });
    form.addView(volume);
    Ui.divider(form);
    structure.addPlaybackOptions(form);
    LinearLayout heading = Ui.row(this);
    Ui.pad(heading, 24, 18, 18, 4);
    heading.setGravity(Gravity.BOTTOM);
    heading.addView(Ui.title(this, "节奏", 22), Ui.weight());
    TextView rescan = Ui.small(this, "重新识别速度", this::rescanTempo);
    rescan.setTextSize(12);
    rescan.setMinHeight(Ui.dp(this, 36));
    Ui.pad(rescan, 10, 4, 10, 4);
    heading.addView(rescan);
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setCustomTitle(heading)
            .setView(Ui.scroll(this, form))
            .setPositiveButton("完成", null)
            .create();
    tempoPanel = dialog;
    dialog.setOnDismissListener(
        d -> {
          tempoPanel = null;
          beatText = null;
          tempoToggle = null;
        });
    dialog.show();
    dialog.getWindow().setBackgroundDrawable(Ui.bg(Ui.BG, Ui.dp(this, 20)));
  }

  private void penDialog() {
    handler.removeCallbacks(autoHide);
    LinearLayout form = Ui.column(this);
    Ui.pad(form, 20, 10, 20, 14);
    form.addView(Ui.text(this, "触控笔可直接书写，手指默认用于翻页和缩放。", 13, Ui.MUTED));
    Ui.gap(form, 12);
    Switch finger = new Switch(this);
    finger.setText("用手指书写");
    finger.setChecked(canvas.fingerDrawing());
    finger.setOnCheckedChangeListener(
        (b, on) -> {
          canvas.stylusOnly(!on);
          if (on) canvas.pen(true);
        });
    form.addView(finger);
    Ui.gap(form, 14);
    LinearLayout colors = Ui.row(this);
    int[] palette = {0xFF2C5896, 0xFFBC4D43, 0xFF346B51, 0xFF252B27, 0x55EBC447};
    String[] names = {"蓝", "红", "绿", "黑", "荧光"};
    for (int i = 0; i < palette.length; i++) {
      final int color = palette[i];
      TextView button = Ui.small(this, names[i], () -> canvas.color(color));
      button.setTextColor(color | 0xFF000000);
      colors.addView(button, Ui.weight());
      if (i < 4) Ui.gap(colors, 5);
    }
    form.addView(colors);
    Ui.gap(form, 12);
    LinearLayout tools = Ui.row(this);
    tools.addView(Ui.small(this, "整笔擦除", () -> canvas.eraser(true)), Ui.weight());
    Ui.gap(tools, 8);
    tools.addView(Ui.small(this, "撤销", canvas::undo), Ui.weight());
    Ui.gap(tools, 8);
    tools.addView(Ui.small(this, "重做", canvas::redo), Ui.weight());
    form.addView(tools);
    Ui.gap(form, 12);
    form.addView(Ui.text(this, "笔画粗细", 12, Ui.MUTED));
    SeekBar width = new SeekBar(this);
    width.setMax(18);
    width.setProgress(4);
    width.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onProgressChanged(SeekBar s, int p, boolean user) {
            canvas.width(.0005f + (p + 1) * .0004f);
          }

          public void onStartTrackingTouch(SeekBar s) {}

          public void onStopTrackingTouch(SeekBar s) {}
        });
    form.addView(width);
    new AlertDialog.Builder(this)
        .setTitle("把灵感留在谱上")
        .setView(Ui.scroll(this, form))
        .setPositiveButton("回到乐谱", null)
        .show();
  }

  private void practiceChoice(
      LinearLayout parent,
      String title,
      String[] labels,
      int selected,
      java.util.function.IntConsumer change) {
    parent.addView(Ui.text(this, title, 12, Ui.MUTED));
    Spinner choice = Ui.spinner(this);
    choice.setAdapter(
        new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, labels));
    choice.setSelection(Math.max(0, Math.min(labels.length - 1, selected)));
    choice.setOnItemSelectedListener(
        new AdapterView.OnItemSelectedListener() {
          public void onNothingSelected(AdapterView<?> p) {}

          public void onItemSelected(AdapterView<?> p, View v, int n, long id) {
            change.accept(n);
          }
        });
    parent.addView(choice);
  }

  private void audioDialog() {
    handler.removeCallbacks(autoHide);
    ScrollView scroll = new ScrollView(this);
    LinearLayout form = Ui.column(this);
    Ui.pad(form, 22, 10, 22, 16);
    scroll.addView(form);
    audioInfo = Ui.text(this, score.audio.isEmpty() ? "还没有绑定伴奏" : "正在载入伴奏信息", 13, Ui.MUTED);
    form.addView(audioInfo);
    Ui.gap(form, 12);
    form.addView(
        Ui.small(
            this,
            score.audio.isEmpty() ? "＋ 选择音频文件" : "更换伴奏文件",
            () ->
                startActivityForResult(
                    new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .setType("audio/*")
                        .addCategory(Intent.CATEGORY_OPENABLE),
                    AUDIO)));
    Ui.gap(form, 12);
    audioSeek = new SeekBar(this);
    audioSeek.setContentDescription("伴奏播放进度");
    audioSeek.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onProgressChanged(SeekBar s, int p, boolean user) {}

          public void onStartTrackingTouch(SeekBar s) {
            scrubbing = true;
          }

          public void onStopTrackingTouch(SeekBar s) {
            transport.seek(s.getProgress());
            lastCue = -1;
            scrubbing = false;
          }
        });
    form.addView(audioSeek);
    audioToggle =
        Ui.button(
            this, transport.audioPlaying() ? "Ⅱ 暂停伴奏" : "▶ 播放伴奏", true, this::toggleAccompaniment);
    form.addView(audioToggle);
    Ui.gap(form, 14);
    LinearLayout seekButtons = Ui.row(this);
    seekButtons.addView(
        Ui.small(this, "−5 秒", () -> transport.seek(transport.audioPosition() - 5000)),
        Ui.weight());
    Ui.gap(seekButtons, 8);
    seekButtons.addView(
        Ui.small(this, "＋5 秒", () -> transport.seek(transport.audioPosition() + 5000)),
        Ui.weight());
    form.addView(seekButtons);
    practiceChoice(
        form,
        "保调练习速度",
        new String[] {
          "50%", "60%", "70%", "80%", "90%", "100%", "110%", "120%", "130%", "140%", "150%"
        },
        Math.round((score.practiceSpeed - .5f) * 10),
        n -> {
          float value = .5f + n * .1f;
          if (Math.abs(value - score.practiceSpeed) > .001f) {
            score.practiceSpeed = value;
            transport.speed(value);
            persist();
          }
        });
    form.addView(Ui.text(this, "速度作用于伴奏与节拍的共同时间轴；不改变音高。设备不支持时会报告播放失败。", 11, Ui.MUTED));
    SeekBar musicVolume = new SeekBar(this);
    musicVolume.setProgress(Math.round(score.audioVolume * 100));
    musicVolume.setContentDescription("伴奏音量");
    form.addView(Ui.text(this, "伴奏音量", 12, Ui.MUTED));
    form.addView(musicVolume);
    musicVolume.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onStartTrackingTouch(SeekBar v) {}

          public void onStopTrackingTouch(SeekBar v) {
            persist();
          }

          public void onProgressChanged(SeekBar v, int p, boolean user) {
            if (user) {
              score.audioVolume = p / 100f;
              transport.musicVolume(score.audioVolume);
            }
          }
        });
    TextView ab =
        Ui.text(
            this,
            "A–B："
                + time(score.loopA)
                + " → "
                + (score.loopB > score.loopA ? time(score.loopB) : "曲尾"),
            13,
            Ui.MUTED);
    form.addView(ab);
    LinearLayout range = Ui.row(this);
    range.addView(
        Ui.small(
            this,
            "设 A",
            () -> {
              score.loopA = transport.audioPosition();
              if (score.loopB <= score.loopA) score.loopB = 0;
              transport.loopRange(score.loopA, score.loopB);
              ab.setText("A：" + time(score.loopA) + " · 请设置 B");
              persist();
            }),
        Ui.weight());
    Ui.gap(range, 6);
    range.addView(
        Ui.small(
            this,
            "设 B",
            () -> {
              long at = transport.audioPosition();
              if (at - score.loopA < 500) {
                Ui.toast(this, "B 至少位于 A 之后半秒");
                return;
              }
              score.loopB = at;
              score.loop = true;
              transport.loopRange(score.loopA, score.loopB);
              transport.loop(true);
              ab.setText("A–B 循环：" + time(score.loopA) + " → " + time(score.loopB));
              persist();
            }),
        Ui.weight());
    Ui.gap(range, 6);
    range.addView(
        Ui.small(
            this,
            "清除区间",
            () -> {
              score.loopA = score.loopB = 0;
              transport.loopRange(0, 0);
              ab.setText("已清除区间 · 循环开关控制整曲");
              persist();
            }),
        Ui.weight());
    form.addView(range);
    Switch loop = new Switch(this);
    loop.setText("循环伴奏");
    loop.setChecked(score.loop);
    loop.setOnCheckedChangeListener(
        (b, on) -> {
          score.loop = on;
          transport.loop(on);
          persist();
        });
    form.addView(loop);
    Ui.gap(form, 10);
    Switch click = new Switch(this);
    click.setText("同时播放节拍器");
    click.setChecked(transport.clicks());
    click.setOnCheckedChangeListener((b, on) -> transport.clicks(on));
    form.addView(click);
    Ui.gap(form, 10);
    form.addView(Ui.text(this, "录音首拍位置（毫秒）", 12, Ui.MUTED));
    form.addView(Ui.text(this, "伴奏与节拍已共用音频时钟。此处只对齐录音的前奏或留白；正数表示首拍晚于音频开头。", 12, Ui.MUTED));
    EditText offset = Ui.input(this, "例如 1500", score.offsetMs + "");
    offset.setInputType(
        android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
    form.addView(offset);
    form.addView(
        Ui.small(
            this,
            "保存首拍位置",
            () -> {
              try {
                score.offsetMs =
                    Math.max(
                        -60000, Math.min(600000, Integer.parseInt(offset.getText().toString())));
                transport.metronome.offsetMs = score.offsetMs;
                persist();
                Ui.toast(this, "首拍偏移已保存");
              } catch (NumberFormatException e) {
                offset.setError("请输入毫秒整数");
              }
            }));
    Ui.gap(form, 18);
    form.addView(Ui.title(this, "让伴奏带你翻页", 16));
    Ui.gap(form, 8);
    form.addView(Ui.text(this, "开启录制，回到乐谱播放并手动翻页。下一遍可按记录的时间点自动翻页。", 12, Ui.MUTED));
    Ui.gap(form, 10);
    Switch record = new Switch(this), follow = new Switch(this);
    record.setText("录制翻页时间点");
    record.setChecked(recordCues);
    follow.setText("按时间点自动翻页");
    follow.setChecked(followCues);
    record.setOnCheckedChangeListener(
        (b, on) -> {
          if (on && !transport.hasAudio()) {
            record.setChecked(false);
            Ui.toast(this, "请先绑定伴奏");
            return;
          }
          recordCues = on;
          if (on) {
            follow.setChecked(false);
            long ms = transport.audioPosition();
            int pos = turns.position();
            cues.put(ms, pos);
            app.io.execute(() -> app.store.cue(score.id, ms, pos));
          }
        });
    follow.setOnCheckedChangeListener(
        (b, on) -> {
          if (on && (cues.isEmpty() || !transport.hasAudio())) {
            follow.setChecked(false);
            Ui.toast(this, "请先绑定伴奏并录制翻页点");
            return;
          }
          followCues = on;
          if (on && structure != null) structure.disable();
          lastCue = -1;
          if (on) record.setChecked(false);
        });
    form.addView(record);
    Ui.gap(form, 10);
    form.addView(follow);
    Ui.gap(form, 12);
    form.addView(
        Ui.small(
            this,
            "清除这份谱的翻页时间点",
            () ->
                new AlertDialog.Builder(this)
                    .setTitle("清除翻页时间点？")
                    .setNegativeButton("取消", null)
                    .setPositiveButton(
                        "清除",
                        (d, n) -> {
                          cues.clear();
                          record.setChecked(false);
                          follow.setChecked(false);
                          app.io.execute(() -> app.store.clearCues(score.id));
                        })
                    .show()));
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle("伴奏与同步")
            .setView(scroll)
            .setPositiveButton("回到乐谱", null)
            .create();
    dialog.setOnDismissListener(
        d -> {
          audioInfo = null;
          audioSeek = null;
          audioToggle = null;
          scrubbing = false;
        });
    dialog.show();
  }

  private void bookmarkMenu() {
    List<Integer> marks = new ArrayList<>(app.store.bookmarks(score.id));
    List<String> labels = new ArrayList<>();
    labels.add(marks.contains(turns.page()) ? "取消本页书签" : "为本页添加书签");
    for (int p : marks) labels.add("跳转到第 " + (p + 1) + " 页");
    new AlertDialog.Builder(this)
        .setTitle("练习书签")
        .setItems(
            labels.toArray(new String[0]),
            (d, n) -> {
              if (n == 0) {
                int p = turns.page();
                app.io.execute(() -> app.store.toggleBookmark(score.id, p));
                Ui.toast(this, "书签已更新");
              } else manualJump(marks.get(n - 1) * 2);
            })
        .show();
  }

  private void readerMenu() {
    handler.removeCallbacks(autoHide);
    new PanelMenu(settingsButton, "读谱设置", landscape ? "横屏阅读" : "竖屏阅读")
        .item("▤", "谱面分析", "分析小节 · 校对 · 播放", false, structure::show)
        .item("⌘", "翻页配置", "MIDI · 张嘴 · 挥手 · 眨眼", false, inputs::show)
        .item("◒", "纸面显示设置", paper.label + " · 亮度与翻页效果", false, this::paperMenu)
        .item("↔", "还原缩放", "回到适合屏幕的大小", false, canvas::resetZoom)
        .divider()
        .item(
            "☆",
            score.favorite ? "取消收藏" : "收藏乐谱",
            "保存在我的收藏",
            score.favorite,
            () -> {
              score.favorite = !score.favorite;
              persist();
            })
        .item(
            "⇧",
            "导出批注 PDF",
            "保留原始纸色与笔迹",
            false,
            () -> {
              canvas.flush();
              startActivityForResult(
                  new Intent(Intent.ACTION_CREATE_DOCUMENT)
                      .setType("application/pdf")
                      .addCategory(Intent.CATEGORY_OPENABLE)
                      .putExtra(Intent.EXTRA_TITLE, score.title + "-批注.pdf"),
                  EXPORT);
            })
        .show(settingsButton);
  }

  private LinearLayout pageEffects() {
    LinearLayout form = Ui.column(this);
    Ui.pad(form, 18, 8, 18, 12);
    CheckBox depth = new CheckBox(this);
    depth.setText("纸页阴影与双页书脊");
    depth.setChecked(getPreferences(0).getBoolean("paperDepth", true));
    form.addView(depth);
    depth.setOnCheckedChangeListener(
        (v, on) -> {
          canvas.depth(on);
          getPreferences(0).edit().putBoolean("paperDepth", on).apply();
        });
    CheckBox slide = new CheckBox(this);
    slide.setText("快速滑动翻页（约 0.17 秒）");
    slide.setChecked(getPreferences(0).getBoolean("pageAnimation", true));
    form.addView(slide);
    slide.setOnCheckedChangeListener(
        (v, on) -> {
          canvas.animations(on);
          getPreferences(0).edit().putBoolean("pageAnimation", on).apply();
        });
    return form;
  }

  private void splitMenu() {
    canvas.splitGuide(true);
    LinearLayout form = Ui.column(this);
    Ui.pad(form, 14, 12, 14, 12);
    TextView label =
        Ui.text(this, "上半区域 " + Math.round(score.split * 100) + "% · 分界应放在两行谱之间", 13, Ui.MUTED);
    form.addView(label);
    SeekBar slider = new SeekBar(this);
    slider.setMax(40);
    slider.setProgress(Math.round(score.split * 100) - 30);
    slider.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onProgressChanged(SeekBar s, int p, boolean user) {
            if (user) {
              canvas.flush();
              score.split = (p + 30) / 100f;
              canvas.split(score.split);
              label.setText("上半区域 " + (p + 30) + "% · 当前乐谱单独保存");
            }
          }

          public void onStartTrackingTouch(SeekBar s) {}

          public void onStopTrackingTouch(SeekBar s) {
            persist();
          }
        });
    form.addView(slider);
    form.addView(
        Ui.small(
            this,
            "恢复 50%",
            () -> {
              canvas.flush();
              score.split = .5f;
              canvas.split(.5f);
              slider.setProgress(20);
              label.setText("上半区域 50%");
              persist();
            }));
    new PanelMenu(settingsButton, "半页分界", "在谱行之间翻页")
        .content(form)
        .onDismiss(() -> canvas.splitGuide(false))
        .show(settingsButton);
  }

  private void paperMenu() {
    PanelMenu menu = new PanelMenu(settingsButton, "纸面显示设置", "纸色 · 亮度 · 页面效果");
    for (PaperStyle style : PaperStyle.values()) {
      LinearLayout row = Ui.row(this);
      Ui.pad(row, 12, 8, 12, 8);
      TextView preview = Ui.title(this, "𝄞 ━\n ━━", 17);
      preview.setGravity(Gravity.CENTER);
      preview.setTextColor(style == PaperStyle.NIGHT ? 0xFFECEDE6 : 0xFF26322B);
      android.graphics.drawable.GradientDrawable shape = Ui.bg(style.paper, Ui.dp(this, 8));
      shape.setStroke(Ui.dp(this, 1), Ui.LINE);
      preview.setBackground(shape);
      row.addView(preview, new LinearLayout.LayoutParams(Ui.dp(this, 52), Ui.dp(this, 56)));
      Ui.gap(row, 12);
      LinearLayout label = Ui.column(this);
      label.addView(Ui.title(this, style.label, 15));
      label.addView(Ui.text(this, style.description, 11, Ui.MUTED));
      row.addView(label, Ui.weight());
      row.setBackground(
          Ui.bg(paper == style ? Ui.PALE : android.graphics.Color.TRANSPARENT, Ui.dp(this, 12)));
      row.setOnClickListener(
          v -> {
            paper = style;
            canvas.paper(style);
            getPreferences(0).edit().putString("paper", style.name()).apply();
            for (int n = 0; n < ((android.view.ViewGroup) row.getParent()).getChildCount(); n++) {
              View sibling = ((android.view.ViewGroup) row.getParent()).getChildAt(n);
              if ("paper-choice".equals(sibling.getTag()))
                sibling.setBackgroundColor(android.graphics.Color.TRANSPARENT);
            }
            row.setBackground(Ui.bg(Ui.PALE, Ui.dp(this, 12)));
            Ui.toast(this, "纸面：" + style.label);
          });
      row.setTag("paper-choice");
      row.setFocusable(true);
      menu.content(row);
    }
    menu.divider().content(pageEffects());
    menu.item(
            "▥",
            "横屏双页",
            landscape ? (turns.spread() ? "已开启 · 两页并排" : "并排阅读，模拟书本") : "旋转为横屏后可启用",
            turns.spread(),
            () -> {
              if (!landscape) {
                Ui.toast(this, "请先将屏幕旋转为横屏");
                return;
              }
              canvas.flush();
              score.spread = !score.spread;
              turns.spread(score.spread, score.spreadSlide);
              showPosition();
            })
        .item("↕", "半页分界位置", "当前 " + Math.round(score.split * 100) + "%", false, this::splitMenu);
    menu.divider();
    LinearLayout brightness = Ui.column(this);
    Ui.pad(brightness, 12, 12, 12, 4);
    brightness.addView(Ui.text(this, "阅读亮度 · 随时可恢复系统设置", 12, Ui.MUTED));
    SeekBar slider = new SeekBar(this);
    slider.setMax(80);
    slider.setProgress(Math.round(getPreferences(0).getFloat("brightness", .8f) * 100) - 20);
    slider.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onProgressChanged(SeekBar s, int p, boolean user) {
            if (user) {
              getPreferences(0).edit().putFloat("brightness", (p + 20) / 100f).apply();
              applyBrightness();
            }
          }

          public void onStartTrackingTouch(SeekBar s) {}

          public void onStopTrackingTouch(SeekBar s) {}
        });
    brightness.addView(slider);
    brightness.addView(
        Ui.small(
            this,
            "跟随系统亮度",
            () -> {
              getPreferences(0).edit().remove("brightness").apply();
              applyBrightness();
              Ui.toast(this, "已恢复系统亮度");
            }));
    Ui.gap(brightness, 8);
    brightness.addView(Ui.text(this, "纸色调整保留黑色谱线，不会改动原文件。", 11, Ui.MUTED));
    menu.content(brightness).show(settingsButton);
  }

  private void applyBrightness() {
    WindowManager.LayoutParams attrs = getWindow().getAttributes();
    attrs.screenBrightness = getPreferences(0).getFloat("brightness", -1f);
    getWindow().setAttributes(attrs);
  }

  private void rescanTempo() {
    handler.removeCallbacks(autoHide);
    Ui.toast(this, "正在检查前 3 页谱头，可继续读谱…");
    Score snapshot = score.copy();
    app.io.execute(
        () -> {
          TempoResult result = TempoScanner.scan(app, app.store.directory(snapshot.id), snapshot);
          handler.post(
              () -> {
                if (isFinishing() || isDestroyed()) return;
                if (result.bpm > 0)
                  new AlertDialog.Builder(this)
                      .setTitle("识别到 " + result.bpm + " BPM")
                      .setMessage(
                          result.status + "\n" + result.evidence + "\n\n请核对谱面的音符单位。是否用作节拍器速度？")
                      .setNegativeButton("保留当前速度", null)
                      .setPositiveButton(
                          "使用此速度",
                          (d, n) -> {
                            score.bpm = result.bpm;
                            score.tempoDetected = true;
                            score.tempoStatus = result.status;
                            score.tempoEvidence = result.evidence;
                            transport.metronome.bpm = score.bpm;
                            bpmText.setText(score.bpm + " BPM");
                            persist();
                          })
                      .show();
                else
                  new AlertDialog.Builder(this)
                      .setTitle("暂未识别到明确速度")
                      .setMessage(
                          result.status
                              + "\n\n"
                              + "可识别 ♩ = 96、Tempo 96、96 BPM 等明确标记。仅写 Andante / Allegro 的谱面没有唯一"
                              + " BPM；模糊扫描和音符字体也可能漏识别。当前速度保持 "
                              + score.bpm
                              + " BPM，可手动输入或轻拍测速。")
                      .setPositiveButton("知道了", null)
                      .show();
              });
        });
  }

  @Override
  @android.annotation.SuppressLint(
      "RestrictedApi") // Framework key dispatch is intentionally overridden; core's annotation
  // leaks through ComponentActivity.
  public boolean dispatchKeyEvent(KeyEvent event) {
    int key = event.getKeyCode();
    boolean shortcut =
        switch (key) {
          case KeyEvent.KEYCODE_DPAD_RIGHT,
                  KeyEvent.KEYCODE_DPAD_DOWN,
                  KeyEvent.KEYCODE_PAGE_DOWN,
                  KeyEvent.KEYCODE_DPAD_LEFT,
                  KeyEvent.KEYCODE_DPAD_UP,
                  KeyEvent.KEYCODE_PAGE_UP,
                  KeyEvent.KEYCODE_MOVE_HOME,
                  KeyEvent.KEYCODE_MOVE_END,
                  KeyEvent.KEYCODE_SPACE ->
              true;
          default -> false;
        };
    // Intercept at the window boundary: focused SeekBars must not consume pedal arrows.
    if (shortcut && turns != null) {
      if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0)
        onKeyDown(key, event);
      return true;
    }
    return super.dispatchKeyEvent(event);
  }

  @Override
  public boolean onKeyDown(int key, KeyEvent e) {
    if (turns == null) return super.onKeyDown(key, e);
    if (e.getRepeatCount() > 0) return super.onKeyDown(key, e);
    PageTurnController.Command command =
        switch (key) {
          case KeyEvent.KEYCODE_DPAD_RIGHT,
                  KeyEvent.KEYCODE_DPAD_DOWN,
                  KeyEvent.KEYCODE_PAGE_DOWN ->
              PageTurnController.Command.NEXT;
          case KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_PAGE_UP ->
              PageTurnController.Command.PREVIOUS;
          case KeyEvent.KEYCODE_MOVE_HOME -> PageTurnController.Command.FIRST;
          case KeyEvent.KEYCODE_MOVE_END -> PageTurnController.Command.LAST;
          default -> null;
        };
    if (command != null) {
      turn(command);
      return true;
    }
    if (key == KeyEvent.KEYCODE_SPACE) {
      transport.toggle();
      return true;
    }
    return super.onKeyDown(key, e);
  }

  @Override
  protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    if (result != RESULT_OK || data == null || data.getData() == null) return;
    Uri uri = data.getData();
    if (request == org.folio.score.structure.StructureControls.IMPORT) {
      structure.importFile(uri);
      return;
    }
    if (request == AUDIO) {
      transport.pause();
      saveText.setText("正在复制并准备伴奏…");
      String id = score.id;
      app.io.execute(
          () -> {
            File temp = null;
            PcmAudio prepared = null;
            try {
              ScoreImporter importer = new ScoreImporter(this, app.store);
              String ext = ScoreImporter.extension(importer.name(uri));
              if (!ext.matches("[a-z0-9]{1,8}")) ext = "audio";
              String filename = "audio-" + UUID.randomUUID() + "." + ext;
              temp = new File(app.store.directory(id), filename);
              importer.copyUri(uri, temp, SafeFiles.MAX_FILE);
              // Validate with the actual playback decoder before replacing the existing binding.
              prepared = PcmAudio.prepare(this, temp, () -> Thread.currentThread().isInterrupted());
              Score current = app.store.get(id);
              String old = current.audio;
              current.audio = filename;
              current.audioTitle = importer.name(uri);
              current.loopA = current.loopB = 0;
              app.store.save(current);
              if (!old.isEmpty()) {
                try {
                  java.nio.file.Files.deleteIfExists(
                      new File(app.store.directory(id), old).toPath());
                } catch (IOException ignored) {
                }
              }
              File ready = temp;
              PcmAudio decoded = prepared;
              String audioTitle = current.audioTitle;
              handler.post(
                  () -> {
                    score.audio = filename;
                    score.audioTitle = audioTitle;
                    score.loopA = score.loopB = 0;
                    transport.loopRange(0, 0);
                    if (!isDestroyed()) {
                      transport.loadPrepared(ready, decoded);
                      saveText.setText("伴奏已绑定 · 可在伴奏面板校准首拍");
                    } else decoded.close();
                  });
              prepared = null; // Ownership passes to the main-thread callback.
            } catch (Exception e) {
              if (temp != null) temp.delete();
              handler.post(() -> Ui.toast(this, "伴奏绑定失败：" + e.getMessage()));
            } finally {
              if (prepared != null) prepared.close();
            }
          });
    } else if (request == EXPORT) {
      canvas.flush();
      saveText.setText("正在导出带批注 PDF…");
      Score copy = score.copy();
      app.io.execute(
          () -> {
            try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
              if (out == null) throw new IOException("无法写入文件");
              LibraryArchive.annotatedPdf(app.store, copy, out);
              handler.post(
                  () -> {
                    saveText.setText("带批注 PDF 已导出");
                    Ui.toast(this, "已导出，可在文件管理器中查看");
                  });
            } catch (Exception e) {
              handler.post(() -> Ui.toast(this, "导出失败：" + e.getMessage()));
            }
          });
    }
  }

  @Override
  protected void onSaveInstanceState(Bundle b) {
    super.onSaveInstanceState(b);
    if (turns != null) {
      b.putInt("position", turns.position());
      b.putBoolean("chrome", chrome);
      b.putBoolean("half", turns.half());
      b.putBoolean("spread", score.spread);
      b.putBoolean("spreadSlide", score.spreadSlide);
      b.putBoolean("pen", canvas.pen());
      b.putBoolean("finger", canvas.fingerDrawing());
    }
  }

  @Override
  public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
    super.onRequestPermissionsResult(request, permissions, grants);
    if (inputs != null) inputs.permissionResult(request);
  }

  @Override
  protected void onResume() {
    super.onResume();
    if (inputs != null) inputs.resume();
  }

  @Override
  protected void onPause() {
    super.onPause();
    handler.removeCallbacks(autoHide);
    if (inputs != null) inputs.pause();
    if (canvas != null) canvas.flush();
    if (transport != null) transport.pause();
    persist();
  }

  @Override
  protected void onDestroy() {
    handler.removeCallbacksAndMessages(null);
    if (inputs != null) inputs.close();
    if (transport != null) transport.close();
    if (structure != null) structure.close();
    if (canvas != null) canvas.close();
    if (receiverRegistered) unregisterReceiver(noisy);
    super.onDestroy();
  }

  private static String time(long ms) {
    return String.format(Locale.ROOT, "%02d:%02d", ms / 60000, (ms / 1000) % 60);
  }
}
