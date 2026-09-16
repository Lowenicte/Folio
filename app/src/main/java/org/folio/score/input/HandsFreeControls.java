package org.folio.score.input;

import android.Manifest;
import android.app.AlertDialog;
import android.bluetooth.BluetoothDevice;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.activity.ComponentActivity;
import androidx.camera.view.PreviewView;
import java.util.*;
import java.util.function.*;
import org.folio.score.diagnostics.*;
import org.folio.score.reader.PageTurnController;
import org.folio.score.ui.Ui;

/** Reader-scoped inputs and their settings. Preferences are device-local, never part of a score. */
public final class HandsFreeControls implements AutoCloseable {
  private static final int MIDI_PERMISSION = 81, CAMERA_PERMISSION = 82;
  private final ComponentActivity activity;
  private final SharedPreferences prefs;
  private final PageTurnController.Input input;
  private final BooleanSupplier mayTurn;
  private final Consumer<String> badge;
  private final BluetoothMidi midi;
  private final CameraInput camera;
  private final DiagnosticExport diagnosticExport;
  private MidiBinding previous, next;
  private boolean cameraSuspended;

  public void suspendCamera(boolean suspended) {
    if (cameraSuspended == suspended) return;
    cameraSuspended = suspended;
    refreshCamera();
  }

  private boolean resumed, closed, dialogOpen, permissionPending;
  private AlertDialog privacyDialog;
  private final Map<String, Switch> cameraToggles = new HashMap<>();
  private int activeTab;
  private long lastUnmappedLog, lastMidiLabel;
  private int unmappedCount;
  private int learning;
  private final List<MidiControl> controls = new ArrayList<>();
  private MidiControl learningControl;
  private LinearLayout controlList;
  private final ArrayDeque<String> history = new ArrayDeque<>();
  private Consumer<ReaderAction> actionSink;

  public void actionSink(Consumer<ReaderAction> sink) {
    actionSink = sink;
  }

  private void perform(ReaderAction action, String source) {
    if (!canTurn()) return;
    Diagnostics.event("reader_action", "action", action.name(), "source", source);
    if (actionSink != null) actionSink.accept(action);
    else if (action == ReaderAction.NEXT
        || action == ReaderAction.PREVIOUS
        || action == ReaderAction.FIRST
        || action == ReaderAction.LAST)
      input.dispatch(PageTurnController.Command.valueOf(action.name()), source);
  }

  private long lastCameraTurn;
  private TextView midiLabel, eventLabel, cameraLabel;
  private LinearLayout deviceList;
  private PreviewView preview;
  private AlertDialog dialog;
  private String midiStatus = "未连接", cameraStatus = "相机翻页已关闭", latest = "等待输入";
  private final Set<String> found = new HashSet<>();
  private final Handler main = new Handler(Looper.getMainLooper());
  private final Runnable cancelLearning =
      () -> {
        learning = 0;
        learningControl = null;
        latest = "学习已超时 · 可重新点击绑定";
        labels();
      };

  public HandsFreeControls(
      ComponentActivity activity,
      PageTurnController.Input input,
      BooleanSupplier mayTurn,
      Consumer<String> badge) {
    this.activity = activity;
    diagnosticExport = new DiagnosticExport(activity);
    this.input = input;
    this.mayTurn = mayTurn;
    this.badge = badge;
    prefs = activity.getSharedPreferences("reader-inputs", Context.MODE_PRIVATE);
    // Migrate only the former standard pedal pair, including learned channel-specific bindings.
    if (!prefs.getBoolean("leftPedalNextV1", false)) {
      MidiBinding oldPrevious = MidiBinding.decode(prefs.getString("previous", "C:67:-1"), 67);
      MidiBinding oldNext = MidiBinding.decode(prefs.getString("next", "C:66:-1"), 66);
      var edit = prefs.edit().putBoolean("leftPedalNextV1", true);
      if (!oldPrevious.note && !oldNext.note && oldPrevious.key == 67 && oldNext.key == 66) {
        edit.putString("previous", oldNext.encode()).putString("next", oldPrevious.encode());
        Diagnostics.event(
            "pedal_layout_migrated", "previous", oldNext.encode(), "next", oldPrevious.encode());
      }
      edit.apply();
    }
    previous = MidiBinding.decode(prefs.getString("previous", "C:66:-1"), 66);
    next = MidiBinding.decode(prefs.getString("next", "C:67:-1"), 67);
    try {
      var json = new org.json.JSONArray(prefs.getString("midiControls11", "[]"));
      for (int i = 0; i < Math.min(24, json.length()); i++)
        controls.add(MidiControl.from(json.getJSONObject(i)));
    } catch (Exception ignored) {
    }
    if (!prefs.contains("midiControls11")) {
      for (int i = 0; i < 2; i++) {
        var old = i == 0 ? previous : next;
        MidiControl c = new MidiControl();
        c.kind = old.note ? "N" : "C";
        c.key = old.key;
        c.channel = old.channel;
        c.action = i == 0 ? ReaderAction.PREVIOUS : ReaderAction.NEXT;
        c.twice = enabled("double");
        c.window = prefs.getInt("doubleMs", 350);
        controls.add(c);
      }
      saveControls();
    }
    midi =
        new BluetoothMidi(
            activity,
            new BluetoothMidi.Listener() {
              public void status(String value) {
                Diagnostics.event("midi_status", "state", value);
                midiStatus = value;

                for (var c : controls) c.reset();
                labels();
              }

              public void found(BluetoothDevice device, String name) {
                if (!dialogOpen || deviceList == null || !found.add(device.getAddress())) return;
                Diagnostics.event("midi_device_found", "count", found.size());
                TextView item =
                    Ui.small(
                        activity,
                        name + "  ›",
                        () -> {
                          midi.connect(device);
                          prefs.edit().putString("device", device.getAddress()).apply();
                        });
                deviceList.addView(item, new LinearLayout.LayoutParams(-1, -2));
                Ui.gap(deviceList, 5);
              }

              public void foundUsb(android.media.midi.MidiDeviceInfo info, String name) {
                if (!dialogOpen || deviceList == null || !found.add("usb:" + info.getId())) return;
                deviceList.addView(
                    Ui.small(
                        activity,
                        name + " · USB ›",
                        () -> {
                          prefs.edit().remove("device").apply();
                          midi.connectUsb(info);
                        }));
              }

              public void message(int status, int key, int value) {
                receive(status, key, value);
              }
            });
    camera =
        new CameraInput(
            activity,
            activity,
            new CameraInput.Listener() {
              public void status(String value) {
                cameraStatus = value;
                labels();
              }

              public void turn(int direction) {
                turn(direction, "camera");
              }

              public void turn(int direction, String source) {
                long now = SystemClock.uptimeMillis();
                String reason =
                    cameraSuspended
                        ? "score_review_or_auto_turn"
                        : dialogOpen
                            ? "calibration_settings"
                            : now - lastCameraTurn < 800 ? "cooldown" : blockReason();
                Diagnostics.event(
                    "input_decision", "source", source, "direction", direction, "reason", reason);
                if (!reason.equals("dispatch")) return;
                latest = "已请求" + (direction < 0 ? "上一页" : "下一页");
                labels();
                lastCameraTurn = now;
                ReaderAction action = direction < 0 ? ReaderAction.PREVIOUS : ReaderAction.NEXT;
                try {
                  action =
                      ReaderAction.valueOf(
                          prefs.getString(
                              source.equals("wink")
                                  ? "eyeAction11"
                                  : source.equals("mouth") ? "mouthAction12" : "handAction11",
                              action.name()));
                } catch (Exception ignored) {
                }
                perform(action, source);
              }
            });
  }

  private boolean enabled(String key) {
    return prefs.getBoolean(key, false);
  }

  private String blockReason() {
    if (!resumed) return "paused";
    if (closed) return "closed";
    if (learning != 0) return "learning_binding";
    if (!mayTurn.getAsBoolean()) return "reader_busy_or_unfocused";
    return "dispatch";
  }

  public boolean hasFocusedSettings() {
    return dialogOpen
        && dialog != null
        && dialog.getWindow() != null
        && dialog.getWindow().getDecorView().hasWindowFocus();
  }

  private boolean canTurn() {
    return blockReason().equals("dispatch");
  }

  private void receive(int status, int key, int value) {
    if (!resumed || !enabled("midi")) return;
    int type = status & 240;
    if (type != 128 && type != 144 && type != 176 && type != 192) return;
    latest =
        String.format(
            java.util.Locale.ROOT,
            "Ch%d %s %d · 值 %d",
            (status & 15) + 1,
            type == 176 ? "CC" : type == 192 ? "PC" : "Note",
            key,
            value);
    history.addLast((SystemClock.uptimeMillis() / 1000) + "s  " + latest);
    while (history.size() > 12) history.removeFirst();
    boolean mapped = controls.stream().anyMatch(c -> c.matches(status, key));
    long received = SystemClock.uptimeMillis();
    if (mapped || learning != 0)
      Diagnostics.event(
          "midi_message", "status", status, "key", key, "value", value, "learning", learning);
    else {
      unmappedCount++;
      if (received - lastUnmappedLog >= 2000) {
        Diagnostics.event("midi_unmapped_summary", "count", unmappedCount);
        unmappedCount = 0;
        lastUnmappedLog = received;
      }
    }
    if (learningControl != null
        && (type == 192 || type == 176 && value >= 1 || type == 144 && value > 0)) {
      learningControl.kind = type == 176 ? "C" : type == 192 ? "P" : "N";
      learningControl.key = key;
      learningControl.channel = status & 15;
      if (type == 176) learningControl.threshold = Math.max(1, value / 2);
      if (!controls.contains(learningControl)) controls.add(learningControl);
      latest = "已学习 · " + learningControl.label();
      learningControl = null;
      learning = 0;
      main.removeCallbacks(cancelLearning);
      saveControls();
      renderControls();
      labels();
      return;
    }
    if (learning == 0) {
      ReaderAction action = null;
      long now = SystemClock.uptimeMillis();
      // Every rule must observe the release, even when an earlier rule dispatched a press.
      for (MidiControl c : controls)
        if (c.accept(status, key, value, now) && action == null) action = c.action;
      if (action != null) perform(action, "midi");
    }
    if (mapped || received - lastMidiLabel >= 200) {
      lastMidiLabel = received;
      labels();
    }
  }

  private void saveControls() {
    org.json.JSONArray a = new org.json.JSONArray();
    for (var c : controls) a.put(c.json());
    prefs.edit().putString("midiControls11", a.toString()).apply();
  }

  private void renderControls() {
    if (controlList == null) return;
    controlList.removeAllViews();
    for (var c : controls) {
      controlList.addView(Ui.small(activity, c.label(), () -> editControl(c)));
      Ui.gap(controlList, 6);
    }
  }

  private Spinner options(LinearLayout form, String title, String[] choices, int index) {
    form.addView(Ui.text(activity, title, 12, Ui.MUTED));
    Spinner s = Ui.spinner(activity);
    s.setAdapter(
        new ArrayAdapter<>(activity, android.R.layout.simple_spinner_dropdown_item, choices));
    s.setSelection(Math.max(0, index));
    form.addView(s);
    return s;
  }

  private void editControl(MidiControl c) {
    LinearLayout form = Ui.column(activity);
    Ui.pad(form, 20, 8, 20, 12);
    Spinner kind =
        options(
            form,
            "消息类型",
            new String[] {"Control Change", "Note", "Program Change"},
            c.kind.equals("C") ? 0 : c.kind.equals("N") ? 1 : 2);
    EditText key = Ui.input(activity, "编号 0–127", "" + c.key);
    key.setInputType(2);
    form.addView(key);
    EditText channel = Ui.input(activity, "通道：0 为全部，1–16 为指定通道", "" + (c.channel + 1));
    channel.setInputType(2);
    form.addView(channel);
    Spinner mode =
        options(
            form,
            "触发方式",
            new String[] {"踩下 / 按下（上升沿）", "松开（下降沿）", "进入指定 CC 值"},
            c.mode.equals("release") ? 1 : c.mode.equals("exact") ? 2 : 0);
    EditText value = Ui.input(activity, "CC 阈值 1–127 / 指定值 0–127", "" + c.threshold);
    value.setInputType(2);
    form.addView(value);
    String[] names = Arrays.stream(ReaderAction.values()).map(a -> a.label).toArray(String[]::new);
    Spinner action = options(form, "执行动作", names, c.action.ordinal());
    Switch twice = new Switch(activity);
    twice.setText("仅连续两次触发");
    twice.setChecked(c.twice);
    form.addView(twice);
    EditText window = Ui.input(activity, "双次间隔 200–800 ms", "" + c.window);
    window.setInputType(2);
    form.addView(window);
    EditText cooldown = Ui.input(activity, "去抖间隔 0–2000 ms", "" + c.cooldown);
    cooldown.setInputType(2);
    form.addView(cooldown);
    AlertDialog d =
        new AlertDialog.Builder(activity)
            .setTitle("编辑 MIDI 控制")
            .setView(Ui.scroll(activity, form))
            .setNegativeButton("取消", null)
            .setNeutralButton(
                "移除",
                (v, n) -> {
                  controls.remove(c);
                  saveControls();
                  renderControls();
                })
            .setPositiveButton("保存", null)
            .create();
    d.setOnShowListener(
        v ->
            d.getButton(-1)
                .setOnClickListener(
                    w -> {
                      try {
                        int k = Integer.parseInt(key.getText().toString()),
                            ch = Integer.parseInt(channel.getText().toString()),
                            val = Integer.parseInt(value.getText().toString()),
                            win = Integer.parseInt(window.getText().toString()),
                            cool = Integer.parseInt(cooldown.getText().toString());
                        if (k < 0
                            || k > 127
                            || ch < 0
                            || ch > 16
                            || val < (mode.getSelectedItemPosition() == 2 ? 0 : 1)
                            || val > 127
                            || win < 200
                            || win > 800
                            || cool < 0
                            || cool > 2000) throw new IllegalArgumentException();
                        c.kind = new String[] {"C", "N", "P"}[kind.getSelectedItemPosition()];
                        c.key = k;
                        c.channel = ch - 1;
                        c.threshold = val;
                        c.window = win;
                        c.cooldown = cool;
                        c.mode =
                            new String[] {"press", "release", "exact"}
                                [mode.getSelectedItemPosition()];
                        c.action = ReaderAction.values()[action.getSelectedItemPosition()];
                        c.twice = twice.isChecked();
                        c.reset();
                        if (!controls.contains(c)) controls.add(c);
                        saveControls();
                        renderControls();
                        d.dismiss();
                      } catch (Exception e) {
                        Ui.toast(activity, "请按提示范围填写整数");
                      }
                    }));
    d.show();
  }

  private void addControl() {
    if (controls.size() >= 24) {
      Ui.toast(activity, "最多 24 个控制");
      return;
    }
    new AlertDialog.Builder(activity)
        .setTitle("添加控制")
        .setItems(
            new String[] {"学习琴键 / 踏板输入", "手动设置 MIDI 消息"},
            (d, n) -> {
              MidiControl c = new MidiControl();
              if (n == 1) {
                editControl(c);
                return;
              }
              if (!enabled("midi")) {
                Ui.toast(activity, "请先启用并连接 MIDI");
                return;
              }
              learningControl = c;
              learning = 2;
              latest = "请按下琴键或踏板，学习后点该条目选择动作";
              labels();
              main.postDelayed(cancelLearning, 30000);
            })
        .show();
  }

  private void labels() {
    if (closed) return;
    if (midiLabel != null) midiLabel.setText(midiStatus);
    if (eventLabel != null) eventLabel.setText(latest);
    if (cameraLabel != null) cameraLabel.setText(cameraStatus);
    String state =
        (enabled("midi") ? "MIDI " + (midiStatus.startsWith("已连接") ? "●" : "○") : "")
            + (enabled("wink") || enabled("wave") || enabled("mouth")
                ? (enabled("midi") ? " · " : "") + "相机翻页"
                : "");
    badge.accept(state);
  }

  public void show() {
    if (closed || dialogOpen) return;
    dialogOpen = true;
    activeTab = 0;
    Diagnostics.event("input_settings_open");
    LinearLayout root = Ui.column(activity);
    root.setBackgroundColor(Ui.BG);
    Ui.pad(root, 12, 8, 12, 8);
    LinearLayout tabs = Ui.row(activity);
    root.addView(tabs);
    LinearLayout content = Ui.column(activity);
    Ui.pad(content, 6, 4, 6, 12);
    LinearLayout[] panes = new LinearLayout[4];
    for (int i = 0; i < 4; i++) {
      panes[i] = Ui.column(activity);
      content.addView(panes[i]);
    }
    buildMidi(panes[0]);
    buildEyes(panes[1]);
    buildHand(panes[2]);
    buildMouth(panes[3]);
    preview = new PreviewView(activity);
    preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
    preview.setBackgroundColor(0xFF202A24);
    preview.setContentDescription("前置相机校准预览");
    content.addView(preview, new LinearLayout.LayoutParams(-1, Ui.dp(activity, 180)));
    cameraLabel = Ui.text(activity, cameraStatus, 12, Ui.MUTED);
    content.addView(cameraLabel);
    eventLabel = Ui.text(activity, latest, 12, Ui.GREEN);
    content.addView(eventLabel);
    ScrollView scroll = Ui.scroll(activity, content);
    root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    TextView[] buttons = new TextView[4];
    String[] names = {"MIDI", "眨眼", "挥手", "张嘴"};
    int[] order = {0, 3, 2, 1}; // Visual order; stable IDs keep calibration routing unchanged.
    for (int position = 0; position < order.length; position++) {
      final int i = order[position];
      final int tab = i;
      buttons[i] =
          Ui.small(
              activity,
              names[i],
              () -> {
                activeTab = tab;
                for (int j = 0; j < 4; j++) {
                  panes[j].setVisibility(j == tab ? View.VISIBLE : View.GONE);
                  Ui.active(buttons[j], j == tab);
                }
                scroll.scrollTo(0, 0);
                camera.calibrationTab(tab);
                refreshCamera();
              });
      tabs.addView(buttons[i], Ui.weight());
      if (position < 3) Ui.gap(tabs, 4);
      panes[i].setVisibility(i == 0 ? View.VISIBLE : View.GONE);
      Ui.active(buttons[i], i == 0);
    }
    Ui.divider(root);
    root.addView(Ui.small(activity, "相机隐私与授权", () -> showCameraPrivacy(false)));
    root.addView(
        Ui.small(
            activity,
            "问题反馈 · 记录与保存诊断",
            () -> {
              LinearLayout panel = Ui.column(activity);
              Ui.pad(panel, 18, 8, 18, 16);
              diagnosticSettings(panel);
              new AlertDialog.Builder(activity)
                  .setTitle("调试记录")
                  .setView(Ui.scroll(activity, panel))
                  .setPositiveButton("返回", null)
                  .show();
            }));
    dialog =
        new AlertDialog.Builder(activity)
            .setTitle("翻页配置")
            .setView(root)
            .setPositiveButton("完成", null)
            .create();
    dialog.setOnDismissListener(
        d -> {
          Diagnostics.event("input_settings_close");
          dialogOpen = false;
          learning = 0;
          learningControl = null;
          main.removeCallbacks(cancelLearning);
          midi.stopScan();
          preview = null;
          midiLabel = eventLabel = cameraLabel = null;
          deviceList = controlList = null;
          dialog = null;
          camera.calibrationTab(0);
          refreshCamera();
        });
    dialog.show();
    if (dialog.getWindow() != null)
      dialog
          .getWindow()
          .setLayout(
              Math.min(
                  Ui.dp(activity, 560),
                  activity.getResources().getDisplayMetrics().widthPixels - Ui.dp(activity, 24)),
              Math.round(activity.getResources().getDisplayMetrics().heightPixels * .90f));
    labels();
    midi.listUsb();
    camera.calibrationTab(0);
    refreshCamera();
  }

  private void buildMidi(LinearLayout content) {
    section(content, "电钢琴 MIDI", "左踏板下一页 · 中踏板上一页。可改绑琴键或其他踏板。");
    toggle(
        content,
        "启用 MIDI 控制（蓝牙 / USB）",
        "midi",
        value -> {
          if (value) {
            midi.listUsb();
            midiStatus = "已启用 · 请选择蓝牙扫描或 USB 设备";
            labels();
          } else {
            midi.stopScan();
            midi.disconnect();
            midiStatus = "已关闭";
            labels();
          }
        });
    LinearLayout connection = Ui.row(activity);
    connection.addView(Ui.small(activity, "扫描 / 重新连接", this::scan), Ui.weight());
    Ui.gap(connection, 8);
    connection.addView(
        Ui.small(
            activity,
            "断开",
            () -> {
              midi.disconnect();
              prefs.edit().remove("device").apply();
              midiStatus = "已断开";
              labels();
            }));
    content.addView(connection);
    Ui.gap(content, 6);
    midiLabel = Ui.text(activity, midiStatus, 12, Ui.MUTED);
    content.addView(midiLabel);
    deviceList = Ui.column(activity);
    content.addView(deviceList);
    found.clear();
    Ui.gap(content, 8);
    content.addView(
        Ui.small(
            activity,
            "查找 USB MIDI",
            () -> {
              found.clear();
              if (deviceList != null) deviceList.removeAllViews();
              midi.listUsb();
            }));
    controlList = Ui.column(activity);
    content.addView(controlList);
    renderControls();
    content.addView(Ui.small(activity, "＋ 添加 MIDI 控制", this::addControl));
    content.addView(
        Ui.small(
            activity,
            "查看最近 MIDI 输入",
            () ->
                new AlertDialog.Builder(activity)
                    .setTitle("最近 MIDI 输入")
                    .setMessage(history.isEmpty() ? "尚未收到消息" : String.join("\n", history))
                    .setPositiveButton("完成", null)
                    .show()));
    content.addView(
        Ui.text(activity, "点控制条目可调整动作、通道、踩下/松开、阈值和双次判定。重复映射按列表顺序执行首个匹配动作。", 11, Ui.MUTED));
  }

  private void buildEyes(LinearLayout content) {
    section(content, "眨眼翻页", "幅度是相对个人标定的数值，不是闭眼概率。单眼分向只需一眼越过阈值；两眼都越过时不判方向。");
    toggle(content, "启用眨眼翻页", "wink", v -> requestCamera());
    eyeMode(content);
    toggle(content, "交换左右眼方向", "swapEyes", v -> refreshCamera());
    thresholdSlider(content);
    Spinner contrast =
        options(
            content,
            "单眼额外差值",
            new String[] {"不要求额外差值（默认）", "差值 5", "差值 10", "差值 15", "差值 20"},
            Math.min(4, prefs.getInt("eyeContrast12", 0) / 5));
    selectPreference(contrast, n -> prefs.edit().putInt("eyeContrast12", n * 5).apply());
    slider(content, "单眼模式保持", "winkMs", 100, 600, 150, this::refreshCamera);
    slider(content, "双眼模式保持", "blinkMs11", 250, 800, 350, this::refreshCamera);
    content.addView(
        Ui.small(
            activity,
            "重新标定睁眼 / 闭眼",
            () -> {
              camera.recalibrate();
              refreshCamera();
            }));
    Ui.gap(content, 10);
    actionChoice(content, "眨眼动作", "eyeAction11");
  }

  private void buildHand(LinearLayout content) {
    section(content, "空中挥手", "从画面一侧横划约五分之一宽度，保持手位于所选区域。仍需相机捕获至少两个有效位置。");
    toggle(content, "启用空中滑动", "wave", v -> requestCamera());
    toggle(content, "滑动分向：向左下一页 / 向右上一页", "swipeBothDirections", v -> refreshCamera());
    Spinner quality =
        options(
            content,
            "相机处理档位",
            new String[] {"快速 · 低分辨率（默认）", "清晰 · 标准分辨率"},
            prefs.getBoolean("handFast12", true) ? 0 : 1);
    selectPreference(
        quality,
        n -> {
          boolean fast = n == 0;
          if (fast != prefs.getBoolean("handFast12", true)) {
            prefs.edit().putBoolean("handFast12", fast).apply();
            refreshCamera();
          }
        });
    content.addView(
        Ui.text(activity, "仅挥手时快速档优先申请 320×240；同时开脸部识别时保留 640 级图像。最终采集尺寸由设备决定。", 12, Ui.MUTED));
    Spinner region =
        options(
            content,
            "检测区域",
            new String[] {"上方 50%", "上方 70%（默认）", "上方 85%"},
            prefs.getInt("handBottom", 70) == 50
                ? 0
                : prefs.getInt("handBottom", 70) == 85 ? 2 : 1);
    selectPreference(
        region, n -> prefs.edit().putInt("handBottom", new int[] {50, 70, 85}[n]).apply());
    actionChoice(content, "挥手动作", "handAction11");
  }

  private void buildMouth(LinearLayout content) {
    section(content, "张嘴翻页", "先按提示闭嘴 → 张嘴 → 闭嘴标定。张嘴保持后闭嘴执行一次；持续张嘴不会连续翻页。");
    toggle(content, "启用张嘴翻页", "mouth", v -> requestCamera());
    Spinner threshold =
        options(
            content,
            "张嘴幅度阈值",
            new String[] {"55", "65", "75（默认）", "85", "95"},
            Math.max(0, Math.min(4, (prefs.getInt("mouthThreshold12", 75) - 55) / 10)));
    selectPreference(threshold, n -> prefs.edit().putInt("mouthThreshold12", 55 + n * 10).apply());
    slider(content, "张嘴保持", "mouthHold12", 250, 1000, 350, this::refreshCamera);
    content.addView(
        Ui.small(
            activity,
            "重新标定闭嘴 / 张嘴",
            () -> {
              camera.recalibrateMouth();
              refreshCamera();
            }));
    Ui.gap(content, 10);
    actionChoice(content, "张嘴动作", "mouthAction12");
  }

  private void selectPreference(Spinner control, java.util.function.IntConsumer choice) {
    control.setOnItemSelectedListener(
        new AdapterView.OnItemSelectedListener() {
          public void onNothingSelected(AdapterView<?> p) {}

          public void onItemSelected(AdapterView<?> p, View v, int n, long id) {
            choice.accept(n);
          }
        });
  }

  private void actionChoice(LinearLayout content, String label, String key) {
    String[] choices = new String[ReaderAction.values().length + 1];
    choices[0] = "按方向翻页";
    int selected = 0;
    for (int i = 0; i < ReaderAction.values().length; i++) {
      choices[i + 1] = ReaderAction.values()[i].label;
      if (ReaderAction.values()[i].name().equals(prefs.getString(key, ""))) selected = i + 1;
    }
    Spinner control = options(content, label, choices, selected);
    selectPreference(
        control,
        n -> {
          if (n == 0) prefs.edit().remove(key).apply();
          else prefs.edit().putString(key, ReaderAction.values()[n - 1].name()).apply();
        });
  }

  private void section(LinearLayout parent, String title, String detail) {
    Ui.gap(parent, 14);
    parent.addView(Ui.title(activity, title, 15));
    Ui.gap(parent, 4);
    parent.addView(Ui.text(activity, detail, 12, Ui.MUTED));
    Ui.gap(parent, 6);
  }

  private void toggle(LinearLayout parent, String label, String key, Consumer<Boolean> change) {
    Switch control = new Switch(activity);
    control.setText(label);
    control.setTextSize(14);
    control.setTextColor(Ui.INK);
    control.setMinHeight(Ui.dp(activity, 46));
    control.setChecked(enabled(key));
    if (key.equals("wink") || key.equals("wave") || key.equals("mouth"))
      cameraToggles.put(key, control);
    control.setOnCheckedChangeListener(
        (v, on) -> {
          Diagnostics.event("input_setting", "key", key, "value", on);
          prefs.edit().putBoolean(key, on).apply();
          change.accept(on);
          labels();
        });
    parent.addView(control, new LinearLayout.LayoutParams(-1, -2));
  }

  private void slider(
      LinearLayout parent,
      String title,
      String key,
      int min,
      int max,
      int initial,
      Runnable change) {
    TextView text =
        Ui.text(activity, title + " · " + prefs.getInt(key, initial) + " ms", 12, Ui.MUTED);
    parent.addView(text);
    SeekBar slider = new SeekBar(activity);
    slider.setMax((max - min) / 50);
    slider.setProgress((prefs.getInt(key, initial) - min) / 50);
    slider.setContentDescription(title);
    slider.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onProgressChanged(SeekBar s, int p, boolean user) {
            if (user) {
              prefs.edit().putInt(key, min + p * 50).apply();
              text.setText(title + " · " + (min + p * 50) + " ms");
            }
          }

          public void onStartTrackingTouch(SeekBar s) {}

          public void onStopTrackingTouch(SeekBar s) {
            Diagnostics.event("input_setting", "key", key, "value", prefs.getInt(key, initial));
            change.run();
          }
        });
    parent.addView(slider, new LinearLayout.LayoutParams(-1, Ui.dp(activity, 36)));
  }

  private void eyeMode(LinearLayout content) {
    RadioGroup group = new RadioGroup(activity);
    RadioButton both = new RadioButton(activity), single = new RadioButton(activity);
    both.setId(View.generateViewId());
    single.setId(View.generateViewId());
    both.setText("双眼轻闭稍作停留 → 下一页");
    single.setText("单眼分向 → 左眼前翻 / 右眼后翻");
    group.addView(both);
    group.addView(single);
    group.check(prefs.getString("eyeMode", "both").equals("both") ? both.getId() : single.getId());
    group.setOnCheckedChangeListener(
        (g, id) -> {
          String mode = id == both.getId() ? "both" : "wink";
          prefs.edit().putString("eyeMode", mode).apply();
          Diagnostics.event("input_setting", "key", "eyeMode", "value", mode);
          refreshCamera();
        });
    content.addView(group);
  }

  private void diagnosticSettings(LinearLayout content) {
    section(content, "问题反馈", "需要排查时开启详细记录，复现后保存 ZIP。识谱失败另保留最近一次脱敏故障摘要，即使详细记录关闭也可导出；不保存谱面或相机画面。");
    Switch record = new Switch(activity);
    record.setText("记录调试信息");
    record.setMinHeight(Ui.dp(activity, 48));
    record.setChecked(Diagnostics.get().enabled());
    record.setOnCheckedChangeListener((v, on) -> Diagnostics.get().enabled(on));
    content.addView(record);
    LinearLayout actions = Ui.row(activity);
    actions.addView(
        Ui.small(
            activity,
            "标记刚才的问题",
            () -> {
              if (!Diagnostics.get().enabled()) {
                Ui.toast(activity, "请先开启记录，再复现问题");
                return;
              }
              Diagnostics.event("user_marker", "category", "page_turn_issue");
              Ui.toast(activity, "已标记");
            }),
        Ui.weight());
    Ui.gap(actions, 8);
    actions.addView(Ui.button(activity, "保存诊断 ZIP", true, diagnosticExport::save), Ui.weight());
    content.addView(actions);
    if (!Diagnostics.get().health().isEmpty())
      content.addView(Ui.text(activity, Diagnostics.get().health(), 12, Ui.MUTED));
  }

  private void thresholdSlider(LinearLayout parent) {
    TextView label =
        Ui.text(activity, "闭合幅度阈值 · " + prefs.getInt("eyeThreshold11", 65), 12, Ui.MUTED);
    parent.addView(label);
    SeekBar slider = new SeekBar(activity);
    slider.setMax(10);
    slider.setProgress((prefs.getInt("eyeThreshold11", 65) - 45) / 5);
    slider.setContentDescription("闭合幅度阈值");
    slider.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onProgressChanged(SeekBar s, int p, boolean user) {
            if (user) {
              prefs.edit().putInt("eyeThreshold11", 45 + p * 5).apply();
              label.setText("闭合幅度阈值 · " + (45 + p * 5));
            }
          }

          public void onStartTrackingTouch(SeekBar s) {}

          public void onStopTrackingTouch(SeekBar s) {
            Diagnostics.event(
                "input_setting",
                "key",
                "eyeThreshold11",
                "value",
                prefs.getInt("eyeThreshold11", 65));
            refreshCamera();
          }
        });
    parent.addView(slider, new LinearLayout.LayoutParams(-1, Ui.dp(activity, 36)));
  }

  private boolean permission(String name) {
    return activity.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED;
  }

  private boolean midiPermission() {
    return Build.VERSION.SDK_INT >= 31
        ? permission(Manifest.permission.BLUETOOTH_SCAN)
            && permission(Manifest.permission.BLUETOOTH_CONNECT)
        : permission(Manifest.permission.ACCESS_FINE_LOCATION);
  }

  private void scan() {
    if (!enabled("midi")) {
      Ui.toast(activity, "请先开启蓝牙 MIDI 翻页");
      return;
    }
    if (!midiPermission()) {
      if (!permissionPending) {
        permissionPending = true;
        activity.requestPermissions(
            Build.VERSION.SDK_INT >= 31
                ? new String[] {
                  Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT
                }
                : new String[] {Manifest.permission.ACCESS_FINE_LOCATION},
            MIDI_PERMISSION);
      }
      return;
    }
    found.clear();
    if (deviceList != null) deviceList.removeAllViews();
    midi.scan();
  }

  private void requestCamera() {
    if (!(enabled("wink") || enabled("wave") || enabled("mouth"))) {
      refreshCamera();
      return;
    }
    if (!CameraPrivacy.accepted(activity)) {
      showCameraPrivacy(true);
      return;
    }
    if (!permission(Manifest.permission.CAMERA)) {
      if (!permissionPending) {
        permissionPending = true;
        activity.requestPermissions(new String[] {Manifest.permission.CAMERA}, CAMERA_PERMISSION);
      }
      return;
    }
    refreshCamera();
  }

  public void permissionResult(int request) {
    if (request != MIDI_PERMISSION && request != CAMERA_PERMISSION) return;
    Diagnostics.event(
        "input_permissions",
        "request",
        request,
        "camera",
        permission(Manifest.permission.CAMERA),
        "midi",
        midiPermission());
    permissionPending = false;
    if (request == MIDI_PERMISSION) {
      if (midiPermission()) scan();
      else {
        midiStatus = "未授予附近设备 / 定位权限 · 可在系统设置开启";
        labels();
      }
    } else {
      if (!permission(Manifest.permission.CAMERA)) cameraStatus = "未授予相机权限 · 可在系统设置开启";
      refreshCamera();
    }
  }

  private void refreshCamera() {
    if (closed) return;
    boolean on = enabled("wink") || enabled("wave") || enabled("mouth");
    if (!resumed
        || cameraSuspended
        || !on
        || !permission(Manifest.permission.CAMERA)
        || !CameraPrivacy.accepted(activity)) {
      camera.stop();
      if (!on) cameraStatus = "相机翻页已关闭";
      else if (!CameraPrivacy.accepted(activity)) cameraStatus = "相机翻页待确认 · 打开翻页配置查看隐私说明";
    } else
      camera.start(
          enabled("wink"),
          enabled("wave"),
          enabled("swapEyes"),
          prefs.getString("eyeMode", "both").equals("both")
              ? prefs.getInt("blinkMs11", 350)
              : prefs.getInt("winkMs", 150),
          prefs.getInt("eyeThreshold11", 65) / 100f,
          prefs.getString("eyeMode", "both").equals("both"),
          activeTab > 0 ? preview : null);
    if (preview != null) preview.setVisibility(on && activeTab > 0 ? View.VISIBLE : View.GONE);
    if (cameraLabel != null) cameraLabel.setVisibility(activeTab > 0 ? View.VISIBLE : View.GONE);
    labels();
  }

  public void resume() {
    Diagnostics.event(
        "input_resume",
        "midi",
        enabled("midi"),
        "wink",
        enabled("wink"),
        "wave",
        enabled("wave"),
        "previous",
        previous.encode(),
        "next",
        next.encode(),
        "double",
        enabled("double"),
        "double_ms",
        prefs.getInt("doubleMs", 350));
    resumed = true;
    for (var c : controls) c.reset();

    if (enabled("midi") && midiPermission()) {
      String address = prefs.getString("device", "");
      if (!address.isEmpty()) midi.reconnect(address);
    }
    refreshCamera();
  }

  public void pause() {
    Diagnostics.event("input_pause");
    resumed = false;
    camera.stop();
    midi.stopScan();
    midi.disconnect();

    learning = 0;
    learningControl = null;
    for (var c : controls) c.reset();
    main.removeCallbacks(cancelLearning);
  }

  private void disableCameraControls() {
    CameraPrivacy.setAccepted(activity, false);
    prefs
        .edit()
        .putBoolean("wink", false)
        .putBoolean("wave", false)
        .putBoolean("mouth", false)
        .apply();
    for (Switch control : cameraToggles.values()) control.setChecked(false);
    refreshCamera();
  }

  private void showCameraPrivacy(boolean enabling) {
    if (closed || privacyDialog != null) return;
    boolean accepted = CameraPrivacy.accepted(activity);
    var builder =
        new AlertDialog.Builder(activity)
            .setTitle("相机翻页隐私说明")
            .setMessage(
                "相机画面和手、脸部特征在本机处理，不会由 Folio 上传。\n\n"
                    + "相机翻页使用 Google MediaPipe Tasks。按其官方说明，SDK 会向 Google 发送性能和使用指标，用于维护和改进服务。\n\n"
                    + "同意后才会启动模型。不同意仍可使用读谱、MIDI、节拍器和本机识谱；可随时在这里撤回授权并关闭相机翻页。撤回不影响撤回前已发送的指标。\n\n"
                    + "官方说明：developers.google.com/edge/mediapipe/solutions/tasks")
            .setNegativeButton(accepted ? "撤回并关闭" : "暂不使用", (d, w) -> disableCameraControls())
            .setPositiveButton(
                accepted ? "完成" : "同意并继续",
                (d, w) -> {
                  CameraPrivacy.setAccepted(activity, true);
                  if (enabling) requestCamera();
                  else refreshCamera();
                });
    privacyDialog = builder.create();
    privacyDialog.setOnCancelListener(
        d -> {
          if (enabling && !accepted) disableCameraControls();
        });
    privacyDialog.setOnDismissListener(d -> privacyDialog = null);
    privacyDialog.show();
  }

  @Override
  public void close() {
    closed = true;
    if (privacyDialog != null) privacyDialog.dismiss();
    if (dialog != null) dialog.dismiss();
    main.removeCallbacksAndMessages(null);
    midi.close();
    camera.close();
  }
}
