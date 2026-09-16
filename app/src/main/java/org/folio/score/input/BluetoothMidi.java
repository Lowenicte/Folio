package org.folio.score.input;

import android.annotation.SuppressLint;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.Context;
import android.media.midi.*;
import android.os.*;
import java.util.*;
import org.folio.score.diagnostics.Diagnostics;

/** Owns one BLE-MIDI connection. No MIDI messages are sent back to the instrument. */
@SuppressLint("MissingPermission")
public final class BluetoothMidi implements AutoCloseable {
  public interface Listener {
    void status(String text);

    void found(BluetoothDevice device, String name);

    void message(int status, int key, int value);

    default void foundUsb(MidiDeviceInfo info, String name) {}
  }

  public static final UUID SERVICE = UUID.fromString("03b80e5a-ede8-4b33-a751-6ce34ec4c700");
  private final Handler main = new Handler(Looper.getMainLooper());
  private final MidiManager manager;
  private final BluetoothAdapter adapter;
  private final Listener listener;
  private BluetoothLeScanner scanner;
  private MidiDevice device;
  private MidiOutputPort port;
  private boolean closed;
  private int generation;
  private final MidiParser parser;
  private final Runnable endScan = this::scanFinished;

  private void scanFinished() {
    stopScan();
    listener.status(device == null ? "扫描结束 · 可重新扫描" : "已连接 · 等待琴键或踏板");
  }

  private final MidiManager.DeviceCallback devices =
      new MidiManager.DeviceCallback() {
        @Override
        public void onDeviceAdded(MidiDeviceInfo info) {
          if (info.getType() == MidiDeviceInfo.TYPE_USB) listUsb();
        }

        @Override
        public void onDeviceRemoved(MidiDeviceInfo info) {
          if (device != null && device.getInfo().getId() == info.getId()) {
            disconnect();
            listener.status("琴已断开 · 请重新连接");
          }
        }
      };
  private final ScanCallback scan =
      new ScanCallback() {
        @Override
        public void onScanResult(int type, ScanResult result) {
          BluetoothDevice found = result.getDevice();
          String name =
              result.getScanRecord() == null ? null : result.getScanRecord().getDeviceName();
          if (name == null || name.isBlank()) name = found.getName();
          String label = name == null ? "MIDI 设备 " + found.getAddress() : name;
          main.post(
              () -> {
                if (!closed && scanner != null) listener.found(found, label);
              });
        }

        @Override
        public void onScanFailed(int code) {
          main.post(
              () -> {
                stopScan();
                listener.status("扫描失败 (" + code + ") · 请稍后重试");
              });
        }
      };

  public BluetoothMidi(Context context, Listener listener) {
    this.listener = listener;
    manager = context.getSystemService(MidiManager.class);
    BluetoothManager bluetooth = context.getSystemService(BluetoothManager.class);
    adapter = bluetooth == null ? null : bluetooth.getAdapter();
    parser =
        new MidiParser(
            (s, k, v) -> {
              if (!closed && device != null) listener.message(s, k, v);
            });
    if (manager != null) manager.registerDeviceCallback(devices, main);
  }

  public void scan() {
    stopScan();
    if (closed) return;
    if (manager == null || adapter == null) {
      listener.status("此设备不支持蓝牙 MIDI");
      return;
    }
    try {
      if (!adapter.isEnabled()) {
        listener.status("请先在系统中开启蓝牙，再重新扫描");
        return;
      }
      scanner = adapter.getBluetoothLeScanner();
      if (scanner == null) {
        listener.status("蓝牙扫描暂不可用");
        return;
      }
      scanner.startScan(
          List.of(new ScanFilter.Builder().setServiceUuid(new ParcelUuid(SERVICE)).build()),
          new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
          scan);
      listener.status("正在寻找 MIDI 琴 · 请在琴上开启蓝牙 MIDI");
      main.postDelayed(endScan, 12000);
    } catch (RuntimeException e) {
      Diagnostics.failure("bluetooth_midi", e);
      stopScan();
      listener.status("无法扫描 · 请检查蓝牙权限和系统定位开关");
    }
  }

  public void connect(BluetoothDevice target) {
    stopScan();
    disconnect();
    int token = generation;
    if (closed || manager == null) return;
    listener.status("正在连接 MIDI…");
    try {
      manager.openBluetoothDevice(
          target,
          opened -> {
            if (closed || token != generation) {
              closeQuietly(opened);
              return;
            }
            if (opened == null) {
              listener.status("连接失败 · 检查琴是否已被其他 App 占用");
              return;
            }
            attach(opened, token);
          },
          main);
      main.postDelayed(
          () -> {
            if (!closed && token == generation && device == null) {
              disconnect();
              listener.status("连接超时 · 请确认琴的 MIDI 蓝牙已开启");
            }
          },
          12000);
    } catch (RuntimeException e) {
      Diagnostics.failure("bluetooth_midi", e);
      disconnect();
      listener.status("连接失败 · 请检查蓝牙权限");
    }
  }

  private void attach(MidiDevice opened, int token) {
    if (closed || token != generation) {
      closeQuietly(opened);
      return;
    }
    try {
      if (opened == null || opened.getInfo() == null) {
        closeQuietly(opened);
        listener.status("MIDI 设备信息未就绪，请重新连接");
        return;
      }
      device = opened;
      for (MidiDeviceInfo.PortInfo info : opened.getInfo().getPorts()) {
        if (info.getType() != MidiDeviceInfo.PortInfo.TYPE_OUTPUT) continue;
        port = opened.openOutputPort(info.getPortNumber());
        if (port != null) break;
      }
      if (port == null) {
        disconnect();
        listener.status("这台设备没有可读取的 MIDI 输出端口");
        return;
      }
      port.connect(
          new MidiReceiver() {
            @Override
            public void onSend(byte[] data, int offset, int count, long timestamp) {
              byte[] copy = Arrays.copyOfRange(data, offset, offset + count);
              main.post(
                  () -> {
                    if (!closed && token == generation && device != null)
                      parser.accept(copy, 0, copy.length);
                  });
            }
          });
      listener.status("已连接 · 等待 MIDI 输入");
    } catch (RuntimeException e) {
      Diagnostics.failure("midi_attach", e);
      disconnect();
      listener.status("MIDI 端口连接失败，请重新连接");
    }
  }

  public void listUsb() {
    if (manager == null || closed) return;
    for (MidiDeviceInfo info : manager.getDevices())
      if (info.getType() == MidiDeviceInfo.TYPE_USB && info.getOutputPortCount() > 0)
        listener.foundUsb(
            info, info.getProperties().getString(MidiDeviceInfo.PROPERTY_NAME, "USB MIDI"));
  }

  public void connectUsb(MidiDeviceInfo info) {
    stopScan();
    disconnect();
    if (manager == null || closed) return;
    int token = generation;
    listener.status("正在连接 USB MIDI…");
    try {
      manager.openDevice(
          info,
          opened -> {
            if (opened == null) {
              listener.status("USB MIDI 连接失败");
              return;
            }
            attach(opened, token);
          },
          main);
    } catch (RuntimeException e) {
      listener.status("无法打开 USB MIDI");
    }
  }

  public void reconnect(String address) {
    if (adapter == null) return;
    try {
      if (adapter.isEnabled()) connect(adapter.getRemoteDevice(address));
    } catch (RuntimeException e) {
      Diagnostics.failure("bluetooth_midi", e);
      listener.status("无法重新连接 · 请手动扫描");
    }
  }

  public void stopScan() {
    main.removeCallbacks(endScan);
    if (scanner != null) {
      try {
        scanner.stopScan(scan);
      } catch (RuntimeException ignored) {
      }
      scanner = null;
    }
  }

  public void disconnect() {
    generation++;
    closeQuietly(port);
    port = null;
    closeQuietly(device);
    device = null;
    synchronized (parser) {
      parser.reset();
    }
  }

  private static void closeQuietly(AutoCloseable value) {
    if (value != null)
      try {
        value.close();
      } catch (Exception ignored) {
      }
  }

  @Override
  public void close() {
    closed = true;
    stopScan();
    disconnect();
    if (manager != null) manager.unregisterDeviceCallback(devices);
    main.removeCallbacksAndMessages(null);
  }
}
