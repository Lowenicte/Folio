package org.folio.score.input;

import android.content.Context;
import android.graphics.*;
import android.os.*;
import android.util.Size;
import androidx.camera.core.*;
import androidx.camera.core.resolutionselector.*;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LifecycleOwner;
import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.*;
import org.folio.score.diagnostics.Diagnostics;

/** Local-only, latest-frame camera analysis on a dedicated serial worker. */
public final class CameraInput implements AutoCloseable {
  public interface Listener {
    void status(String text);

    void turn(int direction);

    default void turn(int direction, String source) {
      turn(direction);
    }
  }

  private final Context context;
  private final LifecycleOwner owner;
  private final Listener listener;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private final PersonalizedEyes calibration = new PersonalizedEyes();
  private final android.content.SharedPreferences cameraPrefs;
  private String savedCalibration = "";
  private final MouthCalibration mouthCalibration = new MouthCalibration();
  private final EyeHold mouthGate = new EyeHold();
  private String savedMouth = "";
  private volatile int calibrationTab = 1;

  public void calibrationTab(int tab) {
    calibrationTab = tab;
  }

  private final EyeHold wink = new EyeHold();
  private final AirSwipe wave = new AirSwipe();
  private FaceLandmarker face;
  private HandLandmarker hand;
  private ProcessCameraProvider provider;
  private ImageAnalysis analysis;
  private Preview preview;
  private volatile int generation;
  private volatile boolean closed, calibrationVisible;
  private long frameTime, statusTime;
  private float previousHandSize;
  private String previousHandSide = "";

  public CameraInput(Context context, LifecycleOwner owner, Listener listener) {
    this.context = context;
    this.owner = owner;
    this.listener = listener;
    cameraPrefs = context.getSharedPreferences("reader-inputs", Context.MODE_PRIVATE);
    savedCalibration = cameraPrefs.getString("eyeProfile11", "");
    calibration.restore(savedCalibration);
    savedMouth = cameraPrefs.getString("mouthProfile12", "");
    mouthCalibration.restore(savedMouth);
  }

  public static FaceLandmarker faceModel(Context context) {
    CameraPrivacy.requireAccepted(context);
    return FaceLandmarker.createFromOptions(
        context,
        FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(
                BaseOptions.builder().setModelAssetPath("models/face_landmarker.task").build())
            .setRunningMode(RunningMode.VIDEO)
            .setNumFaces(1)
            .setOutputFaceBlendshapes(true)
            .setMinFaceDetectionConfidence(.65f)
            .setMinFacePresenceConfidence(.65f)
            .setMinTrackingConfidence(.65f)
            .build());
  }

  public static HandLandmarker handModel(Context context) {
    CameraPrivacy.requireAccepted(context);
    return HandLandmarker.createFromOptions(
        context,
        HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(
                BaseOptions.builder().setModelAssetPath("models/hand_landmarker.task").build())
            .setRunningMode(RunningMode.VIDEO)
            .setNumHands(1)
            .setMinHandDetectionConfidence(.5f)
            .setMinHandPresenceConfidence(.5f)
            .setMinTrackingConfidence(.5f)
            .build());
  }

  public void start(boolean eyes, boolean hands, boolean swap, int hold, PreviewView surface) {
    start(eyes, hands, swap, hold, .35f, surface);
  }

  public void start(
      boolean eyes, boolean hands, boolean swap, int hold, float threshold, PreviewView surface) {
    start(eyes, hands, swap, hold, threshold, false, surface);
  }

  public void start(
      boolean eyes,
      boolean hands,
      boolean swap,
      int hold,
      float threshold,
      boolean bothEyes,
      PreviewView surface) {
    stop();
    if (closed || (!eyes && !hands && !cameraPrefs.getBoolean("mouth", false))) return;
    if (!CameraPrivacy.accepted(context)) {
      listener.status("相机翻页待确认隐私说明");
      return;
    }
    Diagnostics.event(
        "camera_start",
        "wink",
        eyes,
        "wave",
        hands,
        "swap",
        swap,
        "hold_ms",
        hold,
        "threshold",
        threshold,
        "preview",
        surface != null,
        "eye_mode",
        bothEyes ? "both" : "wink");
    calibrationVisible = surface != null;
    int token = generation;
    listener.status("正在启动前置相机…");
    var future = ProcessCameraProvider.getInstance(context);
    future.addListener(
        () -> {
          if (closed || token != generation) return;
          try {
            provider = future.get();
            if (!provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
              Diagnostics.event("camera_unavailable");
              listener.status("此设备没有可用的前置相机");
              return;
            }
            analysis =
                new ImageAnalysis.Builder()
                    .setResolutionSelector(
                        resolutions(
                            cameraPrefs.getBoolean("handFast12", true)
                                && !eyes
                                && !cameraPrefs.getBoolean("mouth", false)))
                    .setTargetRotation(
                        ((android.app.Activity) context)
                            .getWindowManager()
                            .getDefaultDisplay()
                            .getRotation())
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build();
            analysis.setAnalyzer(
                worker,
                image -> analyze(image, token, eyes, hands, swap, hold, threshold, bothEyes));
            if (surface != null) {
              preview =
                  new Preview.Builder()
                      .setResolutionSelector(
                          resolutions(
                              cameraPrefs.getBoolean("handFast12", true)
                                  && !eyes
                                  && !cameraPrefs.getBoolean("mouth", false)))
                      .build();
              preview.setSurfaceProvider(surface.getSurfaceProvider());
              provider.bindToLifecycle(
                  owner, CameraSelector.DEFAULT_FRONT_CAMERA, analysis, preview);
            } else provider.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, analysis);
          } catch (Exception e) {
            Diagnostics.failure("camera_bind", e);
            stop();
            listener.status("相机暂不可用 · 检查权限或其他相机应用");
          }
        },
        ContextCompat.getMainExecutor(context));
  }

  public static ResolutionSelector resolutions() {
    return resolutions(false);
  }

  public static ResolutionSelector resolutions(boolean fast) {
    return new ResolutionSelector.Builder()
        .setResolutionStrategy(
            new ResolutionStrategy(
                fast ? new Size(320, 240) : new Size(640, 480),
                ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
        .setResolutionFilter(
            (sizes, rotation) -> {
              ArrayList<Size> small = new ArrayList<>();
              for (Size size : sizes)
                if (Math.max(size.getWidth(), size.getHeight()) <= 960) small.add(size);
              if (small.isEmpty() && !sizes.isEmpty()) {
                small.add(
                    sizes.stream()
                        .min(Comparator.comparingLong(s -> (long) s.getWidth() * s.getHeight()))
                        .get());
              }
              return small;
            })
        .build();
  }

  private void analyze(
      ImageProxy image,
      int token,
      boolean eyes,
      boolean hands,
      boolean swap,
      int hold,
      float threshold,
      boolean bothEyes) {
    Bitmap raw = null, upright = null;
    try {
      long now = SystemClock.uptimeMillis();
      if (closed || token != generation || now - frameTime < 10) return;
      long interval = frameTime == 0 ? 0 : now - frameTime;
      frameTime = now;
      boolean mouth = cameraPrefs.getBoolean("mouth", false);
      if ((eyes || mouth) && face == null) face = faceModel(context);
      if (hands && hand == null) hand = handModel(context);
      if (closed || token != generation) return;
      var plane = image.getPlanes()[0];
      raw =
          RgbaFrame.copy(
              plane.getBuffer(),
              image.getWidth(),
              image.getHeight(),
              plane.getRowStride(),
              plane.getPixelStride(),
              !eyes && !mouth && cameraPrefs.getBoolean("handFast12", true) ? 384 : 640);
      Matrix rotation = new Matrix();
      rotation.postRotate(image.getImageInfo().getRotationDegrees());
      upright = Bitmap.createBitmap(raw, 0, 0, raw.getWidth(), raw.getHeight(), rotation, false);
      long preprocessingMs = SystemClock.uptimeMillis() - now;
      String faceStatus = "", handStatus = "";
      int direction = 0;
      String source = "camera";
      try (var input = new BitmapImageBuilder(upright).build()) {
        if (eyes || mouth) {
          long inferenceStart = SystemClock.uptimeMillis();
          var result = face.detectForVideo(input, now);
          long inferenceMs = SystemClock.uptimeMillis() - inferenceStart;
          float left = -1, right = -1;
          boolean valid = !result.faceLandmarks().isEmpty();
          String faceReason = valid ? "no_scores" : "no_face";
          float eyeSpan = 0, roll = 0, yaw = 0, leftEar = -1, rightEar = -1;
          if (valid
              && result.faceBlendshapes().isPresent()
              && !result.faceBlendshapes().get().isEmpty()) {
            for (var category : result.faceBlendshapes().get().get(0)) {
              if (category.categoryName().equals("eyeBlinkLeft")) left = category.score();
              if (category.categoryName().equals("eyeBlinkRight")) right = category.score();
            }
            var points = result.faceLandmarks().get(0);
            leftEar =
                eyeAspect(
                    points, 362, 263, 385, 380, 387, 373, upright.getWidth(), upright.getHeight());
            rightEar =
                eyeAspect(
                    points, 33, 133, 160, 144, 158, 153, upright.getWidth(), upright.getHeight());
            var l = points.get(33);
            var r = points.get(263);
            var nose = points.get(1);
            eyeSpan = Math.abs(l.x() - r.x());
            roll =
                Math.abs(l.y() - r.y())
                    * upright.getHeight()
                    / Math.max(1f, eyeSpan * upright.getWidth());
            yaw = Math.abs(nose.x() - (l.x() + r.x()) / 2) / Math.max(.001f, eyeSpan);
            faceReason =
                eyeSpan <= .065f
                    ? "face_too_small"
                    : roll >= .45f ? "face_roll" : yaw >= .38f ? "face_yaw" : "valid";
            // Reject small/distant faces and strong yaw/roll; do not infer a wink from occlusion.
            valid =
                eyeSpan > .065f
                    && roll < .45f
                    && Math.abs(nose.x() - (l.x() + r.x()) / 2) < eyeSpan * .38f;
          }
          valid &= left >= 0 && right >= 0;
          if (eyes && calibrationVisible && calibrationTab == 1)
            calibration.update(leftEar, rightEar, left, right, valid, now);
          if (calibration.ready() && savedCalibration.isEmpty()) {
            savedCalibration = calibration.encode();
            cameraPrefs.edit().putString("eyeProfile11", savedCalibration).apply();
            Diagnostics.event("eye_calibration", "profile", savedCalibration);
          }
          float closureLeft = calibration.closure(leftEar, left, 0),
              closureRight = calibration.closure(rightEar, right, 1);
          direction =
              wink.update(
                  closureLeft,
                  closureRight,
                  eyes && valid && calibration.ready(),
                  now,
                  hold,
                  threshold,
                  bothEyes,
                  cameraPrefs.getInt("eyeContrast12", 0) / 100f);
          if (direction != 0) source = "wink";
          Diagnostics.event(
              "wink_frame",
              "frame_ms",
              now,
              "interval_ms",
              interval,
              "inference_ms",
              inferenceMs,
              "left",
              left,
              "right",
              right,
              "valid",
              valid,
              "face_reason",
              faceReason,
              "calibrated",
              calibration.ready(),
              "baseline_left",
              calibration.openReference(0),
              "baseline_right",
              calibration.openReference(1),
              "closed_baseline_left",
              calibration.closedReference(0),
              "closed_baseline_right",
              calibration.closedReference(1),
              "blink_open_left",
              calibration.openReference(2),
              "blink_open_right",
              calibration.openReference(3),
              "blink_closed_left",
              calibration.closedReference(2),
              "blink_closed_right",
              calibration.closedReference(3),
              "closure_left",
              closureLeft,
              "closure_right",
              closureRight,
              "eye_mode",
              bothEyes ? "both" : "wink",
              "left_ear",
              leftEar,
              "right_ear",
              rightEar,
              "eye_span",
              eyeSpan,
              "roll_ratio",
              roll,
              "yaw_ratio",
              yaw,
              "threshold",
              threshold,
              "open_threshold",
              Math.max(.45f, Math.min(.95f, threshold)),
              "contrast_threshold",
              cameraPrefs.getInt("eyeContrast12", 0) / 100f,
              "hold_ms",
              hold,
              "held_ms",
              wink.heldMs(now),
              "reason",
              wink.reason(),
              "direction",
              direction);
          if (swap && !bothEyes) direction = -direction;
          faceStatus =
              valid && !calibration.ready()
                  ? (calibrationVisible ? calibration.hint() : "请打开翻页配置，完成睁眼 / 闭眼标定")
                  : valid
                      ? "闭合幅度 · 左 "
                          + Math.round(closureLeft * 100)
                          + " / 右 "
                          + Math.round(closureRight * 100)
                          + " · 阈值 "
                          + Math.round(threshold * 100)
                          + "\n"
                          + (bothEyes && wink.reason().equals("ready")
                              ? "已就绪 · 闭眼保持后重新睁眼翻页"
                              : winkHint(wink.reason()))
                      : "请正对前摄，让双眼清晰可见";
          if (!eyes || calibrationVisible && calibrationTab != 1) faceStatus = "";
          if (mouth) {
            float ratio = 0;
            if (valid) {
              var points = result.faceLandmarks().get(0);
              ratio =
                  distance(points.get(13), points.get(14), upright.getWidth(), upright.getHeight())
                      / Math.max(
                          1f,
                          distance(
                              points.get(61),
                              points.get(291),
                              upright.getWidth(),
                              upright.getHeight()));
            }
            if (calibrationVisible && calibrationTab == 3)
              mouthCalibration.update(ratio, valid, now);
            if (mouthCalibration.ready() && savedMouth.isEmpty()) {
              savedMouth = mouthCalibration.encode();
              cameraPrefs.edit().putString("mouthProfile12", savedMouth).apply();
              Diagnostics.event("mouth_calibration", "profile", savedMouth);
            }
            float amplitude = mouthCalibration.amplitude(ratio);
            int mouthTurn =
                mouthGate.update(
                    amplitude,
                    amplitude,
                    valid && mouthCalibration.ready(),
                    now,
                    cameraPrefs.getInt("mouthHold12", 350),
                    cameraPrefs.getInt("mouthThreshold12", 75) / 100f,
                    true);
            if (mouthTurn != 0 && direction == 0) {
              direction = 1;
              source = "mouth";
            }
            Diagnostics.event(
                "mouth_frame",
                "ratio",
                ratio,
                "amplitude",
                amplitude,
                "calibrated",
                mouthCalibration.ready(),
                "valid",
                valid,
                "reason",
                mouthGate.reason(),
                "trigger",
                mouthTurn != 0,
                "inference_ms",
                inferenceMs);
            if (!calibrationVisible || calibrationTab == 3)
              faceStatus +=
                  (faceStatus.isEmpty() ? "" : "\n")
                      + (mouthCalibration.ready()
                          ? "张嘴幅度 "
                              + Math.round(amplitude * 100)
                              + " · "
                              + (mouthGate.reason().equals("reopen_to_turn")
                                  ? "请闭嘴完成动作"
                                  : mouthGate.reason().equals("ready") ? "已就绪" : "张嘴保持后闭嘴触发")
                          : calibrationVisible && calibrationTab == 3
                              ? mouthCalibration.hint()
                              : "请在张嘴选项卡完成标定");
          }
        }
        if (hands) {
          long inferenceStart = SystemClock.uptimeMillis();
          var result = hand.detectForVideo(input, now);
          long inferenceMs = SystemClock.uptimeMillis() - inferenceStart;
          boolean seen = !result.landmarks().isEmpty();
          float x = 0, y = 0, handSize = 0;
          String side = "";
          if (seen) {
            var points = result.landmarks().get(0);
            for (int index : new int[] {0, 5, 9, 13, 17}) {
              x += points.get(index).x() / 5;
              y += points.get(index).y() / 5;
            }
            x = 1 - x; // PreviewView front camera is mirrored; use the same coordinates for
            // directions.
            handSize =
                distance(points.get(0), points.get(9), upright.getWidth(), upright.getHeight())
                    / upright.getWidth();
            if (!result.handedness().isEmpty() && !result.handedness().get(0).isEmpty())
              side = result.handedness().get(0).get(0).categoryName();
          }
          int swipe =
              wave.update(
                  x, y, handSize, side, seen, now, cameraPrefs.getInt("handBottom", 70) / 100f);
          boolean triggered = swipe != 0, palm = false, consistent = true;
          String category = "landmark_trajectory";
          float score = 0;

          Diagnostics.event(
              "wave_frame",
              "frame_ms",
              now,
              "interval_ms",
              interval,
              "inference_ms",
              inferenceMs,
              "hand",
              seen,
              "category",
              category,
              "score",
              score,
              "palm",
              palm,
              "x",
              x,
              "y",
              y,
              "hand_consistent",
              consistent,
              "hand_side",
              side,
              "hand_size",
              handSize,
              "travel",
              wave.travel(),
              "reason",
              wave.reason(),
              "trigger",
              triggered);
          if (triggered && direction == 0) {
            direction = cameraPrefs.getBoolean("swipeBothDirections", false) ? swipe : 1;
            source = "wave";
          } else if (triggered)
            Diagnostics.event("camera_suppressed", "source", "wave", "reason", "wink_priority");
          handStatus = seen ? "手部已跟踪 · " + waveHint(wave.reason()) : "滑动待命 · 从画面左/右边缘横向划过，避开底部琴键区";
        }
      }
      Diagnostics.event(
          "camera_frame",
          "frame_ms",
          now,
          "interval_ms",
          interval,
          "total_ms",
          SystemClock.uptimeMillis() - now,
          "source_width",
          image.getWidth(),
          "source_height",
          image.getHeight(),
          "preprocessing_ms",
          preprocessingMs,
          "width",
          upright.getWidth(),
          "height",
          upright.getHeight(),
          "rotation",
          image.getImageInfo().getRotationDegrees());
      int command = direction;
      String commandSource = source;
      if (command != 0)
        main.post(
            () -> {
              Diagnostics.event(
                  "camera_command",
                  "source",
                  commandSource,
                  "direction",
                  command,
                  "frame_ms",
                  now,
                  "latency_ms",
                  SystemClock.uptimeMillis() - now,
                  "stale",
                  closed || token != generation);
              if (!closed && token == generation) listener.turn(command, commandSource);
            });
      if (now - statusTime > 300) {
        statusTime = now;
        if (calibrationVisible && calibrationTab != 2) handStatus = "";
        String text =
            faceStatus + (!faceStatus.isEmpty() && !handStatus.isEmpty() ? "\n" : "") + handStatus;
        main.post(
            () -> {
              if (!closed && token == generation) listener.status(text);
            });
      }
    } catch (RuntimeException | LinkageError e) {
      Diagnostics.failure("camera_inference", e);
      main.post(
          () -> {
            if (!closed && token == generation) {
              stop();
              listener.status("识别启动失败 · 可关闭相机翻页后继续阅读");
            }
          });
    } finally {
      if (upright != null && upright != raw) upright.recycle();
      if (raw != null) raw.recycle();
      image.close();
    }
  }

  // Pixel-space lid height / eye width, normalized against the session open-eye reference.
  // Anatomical eye indices: MediaPipe FaceLandmarksConnections (see test-build research notes).
  private static float eyeAspect(
      List<NormalizedLandmark> p,
      int a,
      int b,
      int u1,
      int d1,
      int u2,
      int d2,
      int width,
      int height) {
    return (distance(p.get(u1), p.get(d1), width, height)
            + distance(p.get(u2), p.get(d2), width, height))
        / Math.max(1f, 2 * distance(p.get(a), p.get(b), width, height));
  }

  private static float distance(NormalizedLandmark a, NormalizedLandmark b, int width, int height) {
    return (float) Math.hypot((a.x() - b.x()) * width, (a.y() - b.y()) * height);
  }

  private static String winkHint(String reason) {
    return switch (reason) {
      case "ready" -> "已就绪 · 请单独闭合一眼";
      case "reopen_to_turn" -> "已确认保持 · 请睁眼完成翻页";
      case "holding" -> "已达到评分 · 请再保持片刻";
      case "trigger" -> "已触发 · 请重新睁开双眼";
      case "both_eyes_closed" -> "双眼同时闭合，不翻页";
      case "score_or_contrast_low" -> "未越过阈值，或尚未完成睁眼就绪";
      case "frame_gap" -> "处理间隔过长 · 请尝试只开一种识别";
      default -> "等待双眼睁开后重新就绪";
    };
  }

  private static String waveHint(String reason) {
    return switch (reason) {
      case "trigger", "withdraw_hand" -> "已触发 · 请将手移出画面";
      case "need_palm" -> "等待清晰张掌，可直接横向挥动";
      case "track_reset" -> "运动轨迹中断，请再试一次";
      default -> "从画面一侧横向划过约五分之一宽度";
    };
  }

  public void recalibrateMouth() {
    cameraPrefs.edit().remove("mouthProfile12").apply();
    worker.execute(
        () -> {
          savedMouth = "";
          mouthCalibration.reset();
          mouthGate.reset();
        });
  }

  public void recalibrate() {
    cameraPrefs.edit().remove("eyeProfile11").apply();
    worker.execute(
        () -> {
          savedCalibration = "";
          calibration.reset();
          wink.reset();
        });
  }

  public void stop() {
    Diagnostics.event("camera_stop", "generation", generation);
    generation++;
    if (analysis != null) analysis.clearAnalyzer();
    if (provider != null) {
      if (analysis != null) provider.unbind(analysis);
      if (preview != null) provider.unbind(preview);
    }
    analysis = null;
    preview = null;
    if (!worker.isShutdown())
      worker.execute(
          () -> {
            previousHandSide = "";
            previousHandSize = 0;
            if (!calibration.ready()) calibration.reset();
            wink.reset();
            mouthGate.reset();
            if (!mouthCalibration.ready()) mouthCalibration.reset();
            wave.reset();
            frameTime = statusTime = 0;
          });
  }

  @Override
  public void close() {
    stop();
    closed = true;
    worker.execute(
        () -> {
          if (face != null) face.close();
          if (hand != null) hand.close();
        });
    worker.shutdown();
    main.removeCallbacksAndMessages(null);
  }
}
