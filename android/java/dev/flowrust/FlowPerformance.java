package dev.flowrust;

import android.app.ActivityManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.view.Display;
import android.view.FrameMetrics;
import android.view.Window;
import android.view.WindowManager;
import java.util.function.Consumer;
import java.util.concurrent.Executor;

/** Device-aware visual quality policy. It never delays or throttles input handling. */
final class FlowPerformance {
  final Home a;
  final ActivityManager memory;
  final PowerManager power;
  final Executor mainExecutor;
  final WindowManager windowManager;
  Consumer<Boolean> blurListener;
  PowerManager.OnThermalStatusChangedListener thermalListener;
  Window.OnFrameMetricsAvailableListener frameMetricsListener;
  HandlerThread frameMetricsThread;
  Handler frameMetricsHandler;
  boolean frameMetricsRegistered;
  volatile boolean destroyed;
  int thermalStatus;
  boolean memoryPressure;
  int slowFrames, healthyFrames;
  long droppedMetricReports;
  boolean frameDegraded;
  float refreshRate = 60f;

  FlowPerformance(Home host) {
    a = host;
    memory = host.getSystemService(ActivityManager.class);
    power = host.getSystemService(PowerManager.class);
    windowManager = host.getSystemService(WindowManager.class);
    mainExecutor = command -> host.main.post(command);
    updateRefreshRate();
    if (Build.VERSION.SDK_INT >= 24) {
      frameMetricsListener = (window, metrics, droppedReports) -> {
        if (destroyed) return;
        try {
          // Android reuses the callback's FrameMetrics object. Copy it before reading so the
          // listener does not retain the producer's mutable instance.
          FrameMetrics sample = new FrameMetrics(metrics);
          droppedMetricReports += Math.max(0, droppedReports);
          if (sample.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1) return;
          long totalNanos = sample.getMetric(FrameMetrics.TOTAL_DURATION);
          long deadlineNanos = Build.VERSION.SDK_INT >= 31
              ? sample.getMetric(FrameMetrics.DEADLINE) : 0;
          if (totalNanos > 0) {
            a.main.post(() -> {
              if (!destroyed && frameMetricsRegistered && profile() == 4)
                recordFrameSampleNanos(totalNanos, deadlineNanos);
            });
          }
        } catch (Exception ignored) {
        }
      };
    }
    if (Build.VERSION.SDK_INT >= 31 && windowManager != null) {
      blurListener = enabled -> a.refreshPerformanceSurface();
      try {
        windowManager.addCrossWindowBlurEnabledListener(mainExecutor, blurListener);
      } catch (Exception ignored) {
        blurListener = null;
      }
    }
    if (Build.VERSION.SDK_INT >= 29 && power != null) {
      thermalStatus = power.getCurrentThermalStatus();
      thermalListener = status -> {
        thermalStatus = status;
        a.refreshPerformanceSurface();
      };
      try {
        power.addThermalStatusListener(mainExecutor, thermalListener);
      } catch (Exception ignored) {
        thermalListener = null;
      }
    }
  }

  void updateRefreshRate() {
    try {
      Display display = a.getWindowManager().getDefaultDisplay();
      if (display != null && display.getRefreshRate() > 0) refreshRate = display.getRefreshRate();
    } catch (Exception ignored) {
    }
  }

  int profile() {
    return a.n("performanceProfile");
  }

  boolean adaptivePressure() {
    boolean lowRam = memory != null && memory.isLowRamDevice();
    return lowRam || memoryPressure || thermalStatus >= 3 || frameDegraded;
  }

  boolean reduceEffects() {
    switch (profile()) {
      case 0: // Efficiency
        return true;
      case 2: // Fluid
      case 3: // Visual
      case 5: // Custom: individual options remain authoritative
        return false;
      case 4: // Adaptive
        return adaptivePressure();
      default: // Balanced
        return false;
    }
  }

  boolean allowBlur() {
    if (a.n("surfaceMode") != 2 || a.on("reduce")) return false;
    if (profile() == 0) return false;
    if (profile() == 4 && adaptivePressure()) return false;
    return true;
  }

  int blurRadius() {
    int configured = a.n("blurRadius");
    if (!allowBlur()) return 0;
    if (profile() == 2) return Math.min(configured, 12);
    if (profile() == 4) return Math.min(configured, 18);
    return configured;
  }

  float motionScale() {
    if (a.on("reduce") || !android.animation.ValueAnimator.areAnimatorsEnabled()) return 0f;
    float configured = Math.max(0f, Math.min(1.5f, a.n("animationIntensity") / 100f));
    return (reduceEffects() ? .82f : 1f) * configured;
  }

  float springStiffness() {
    int option = a.n("springStiffness");
    float value = option == 0 ? 150f : option == 2 ? 430f : 260f;
    if (profile() == 2 || profile() == 3) value *= 1.12f;
    float intensity = Math.max(0f, Math.min(1.5f, a.n("animationIntensity") / 100f));
    value *= .7f + intensity * .3f;
    return value;
  }

  float springDamping() {
    int option = a.n("springDamping");
    return option == 0 ? .72f : option == 2 ? 1.12f : .92f;
  }

  /** Fallback signal from the shared scheduler when FrameMetrics is unavailable. */
  void recordFrame(float frameMillis) {
    if (!frameMetricsRegistered && profile() == 4 && frameMillis > 0f)
      recordFrameSampleNanos(Math.round(frameMillis * 1_000_000f), 0);
  }

  /** Compare nanosecond metrics directly to the API 31+ deadline or refresh-budget fallback. */
  void recordFrameSampleNanos(long totalNanos, long deadlineNanos) {
    if (profile() != 4 || totalNanos <= 0) return;
    double budgetNanos = 1_000_000_000d / Math.max(30f, refreshRate);
    boolean missedDeadline = deadlineNanos > 0
        ? totalNanos > deadlineNanos
        : totalNanos > budgetNanos * 1.15d;
    if (missedDeadline) {
      slowFrames = Math.min(12, slowFrames + 1);
      healthyFrames = 0;
      if (slowFrames >= 3 && !frameDegraded) {
        frameDegraded = true;
        a.refreshPerformanceSurface();
      }
    } else {
      slowFrames = Math.max(0, slowFrames - 1);
      healthyFrames++;
      if (healthyFrames >= 90 && thermalStatus < 3
          && !systemLowMemory() && !(memory != null && memory.isLowRamDevice())) {
        boolean recovered = frameDegraded || memoryPressure;
        frameDegraded = false;
        memoryPressure = false;
        healthyFrames = 0;
        if (recovered) a.refreshPerformanceSurface();
      }
    }
  }

  boolean systemLowMemory() {
    if (memory == null) return false;
    ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
    memory.getMemoryInfo(info);
    return info.lowMemory;
  }

  /** Register detailed frame sampling only while Adaptive is selected and the Activity is visible. */
  void syncFrameMetrics() {
    if (Build.VERSION.SDK_INT < 24 || frameMetricsListener == null || destroyed) return;
    boolean wanted = profile() == 4 && a.visible;
    if (wanted == frameMetricsRegistered) return;
    try {
      if (wanted) {
        frameMetricsThread = new HandlerThread("FlowFrameMetrics");
        frameMetricsThread.start();
        frameMetricsHandler = new Handler(frameMetricsThread.getLooper());
        a.getWindow().addOnFrameMetricsAvailableListener(frameMetricsListener, frameMetricsHandler);
      } else {
        a.getWindow().removeOnFrameMetricsAvailableListener(frameMetricsListener);
      }
      frameMetricsRegistered = wanted;
      if (!wanted) stopFrameMetricsThread();
    } catch (Exception ignored) {
      frameMetricsRegistered = false;
      stopFrameMetricsThread();
    }
  }

  private void stopFrameMetricsThread() {
    if (frameMetricsThread != null) {
      frameMetricsThread.quitSafely();
      frameMetricsThread = null;
      frameMetricsHandler = null;
    }
  }

  void onPause() {
    if (Build.VERSION.SDK_INT >= 24 && frameMetricsRegistered && frameMetricsListener != null) {
      try {
        a.getWindow().removeOnFrameMetricsAvailableListener(frameMetricsListener);
      } catch (Exception ignored) {
      }
    }
    frameMetricsRegistered = false;
    stopFrameMetricsThread();
  }

  void onConfigurationChanged() {
    updateRefreshRate();
    slowFrames = 0;
    healthyFrames = 0;
    syncFrameMetrics();
  }

  void onTrimMemory(int level) {
    if (level >= 10) {
      memoryPressure = true;
      healthyFrames = 0;
    }
    if (level >= 40) {
      slowFrames = Math.max(slowFrames, 3);
      frameDegraded = true;
      healthyFrames = 0;
    }
    if (level >= 10) if (a.art != null) a.art.trim();
    a.refreshPerformanceSurface();
  }

  void onResume() {
    memoryPressure = systemLowMemory();
    updateRefreshRate();
    if (Build.VERSION.SDK_INT >= 29 && power != null) {
      thermalStatus = power.getCurrentThermalStatus();
    }
    syncFrameMetrics();
    a.refreshPerformanceSurface();
  }

  void destroy() {
    destroyed = true;
    onPause();
    frameMetricsListener = null;
    if (Build.VERSION.SDK_INT >= 31 && windowManager != null && blurListener != null) {
      try {
        windowManager.removeCrossWindowBlurEnabledListener(blurListener);
      } catch (Exception ignored) {
      }
    }
    blurListener = null;
    if (Build.VERSION.SDK_INT >= 29 && power != null && thermalListener != null) {
      try {
        power.removeThermalStatusListener(thermalListener);
      } catch (Exception ignored) {
      }
    }
    thermalListener = null;
  }
}
