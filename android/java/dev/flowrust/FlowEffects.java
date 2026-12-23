package dev.flowrust;

import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;

/** One policy point for translucent panels and native window background blur. */
final class FlowEffects {
  private static final WeakHashMap<Home, HashSet<String>> owners = new WeakHashMap<>();

  private FlowEffects() {}

  static int surfaceColor(Home a, int base) {
    int opacity = a.n("surfaceMode") == 0 ? 100 : a.n("surfaceOpacity");
    return Home.alpha(base, opacity);
  }

  static boolean blurRequested(Home a) {
    return a.n("surfaceMode") == 2 && a.performance != null && a.performance.allowBlur();
  }

  static void panel(Home a, View target, int tint, String owner, int solidOpacity) {
    int mode = a.n("surfaceMode");
    int opacity = mode == 0 ? solidOpacity : a.n("surfaceOpacity");
    if ("drawer".equals(owner) && mode != 0) opacity = Math.min(opacity, a.n("opacity"));
    target.setBackgroundColor(Home.alpha(tint, opacity));
    setBackdropOwner(a, owner, mode == 2 && a.performance != null && a.performance.allowBlur());
  }

  static void setBackdropOwner(Home a, String owner, boolean enabled) {
    HashSet<String> active = owners.get(a);
    if (enabled) {
      if (active == null) {
        active = new HashSet<>();
        owners.put(a, active);
      }
      active.add(owner);
    } else if (active != null) {
      active.remove(owner);
      if (active.isEmpty()) owners.remove(a);
    }
    refresh(a);
  }

  static void refresh(Home a) {
    Set<String> active = owners.get(a);
    boolean wanted = active != null && !active.isEmpty();
    boolean enabled = wanted && blurSupported(a);
    int radius = enabled ? a.dp(a.performance.blurRadius()) : 0;
    // Blur launcher content in the Activity separately from content behind its window.
    if (Build.VERSION.SDK_INT >= 31 && a.desktop != null) {
      try {
        a.desktop.setRenderEffect(
            enabled && a.desktop.isHardwareAccelerated()
                ? android.graphics.RenderEffect.createBlurEffect(
                    radius, radius, android.graphics.Shader.TileMode.CLAMP)
                : null);
      } catch (Exception ignored) {
        a.desktop.setRenderEffect(null);
      }
    }
    configureWindow(a, a.getWindow(), enabled);
  }

  static boolean blurSupported(Home a) {
    if (Build.VERSION.SDK_INT < 31 || a.performance == null
        || !a.performance.allowBlur() || a.performance.blurRadius() <= 0) return false;
    try {
      WindowManager manager = a.getSystemService(WindowManager.class);
      return manager != null && manager.isCrossWindowBlurEnabled();
    } catch (Exception ignored) {
      return false;
    }
  }

  static void configureWindow(Home a, Window window, boolean requested) {
    if (!requested || !blurSupported(a)) {
      clear(window);
      return;
    }
    try {
      WindowManager.LayoutParams lp = window.getAttributes();
      lp.setBlurBehindRadius(a.dp(a.performance.blurRadius()));
      lp.flags |= WindowManager.LayoutParams.FLAG_DIM_BEHIND
          | WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
      lp.dimAmount = 0f;
      window.setAttributes(lp);
    } catch (Exception ignored) {
      clear(window);
    }
  }

  static void clearAll(Home a) {
    owners.remove(a);
    if (Build.VERSION.SDK_INT >= 31 && a.desktop != null) {
      try {
        a.desktop.setRenderEffect(null);
      } catch (Exception ignored) {
      }
    }
    clear(a.getWindow());
  }

  static void clear(Window window) {
    if (Build.VERSION.SDK_INT < 31) return;
    try {
      WindowManager.LayoutParams lp = window.getAttributes();
      lp.setBlurBehindRadius(0);
      lp.flags &= ~(WindowManager.LayoutParams.FLAG_DIM_BEHIND
          | WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
      lp.dimAmount = 0f;
      window.setAttributes(lp);
    } catch (Exception ignored) {
    }
  }
}
