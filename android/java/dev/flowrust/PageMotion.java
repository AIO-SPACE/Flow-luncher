package dev.flowrust;

import android.view.*;
import android.widget.FrameLayout;
import java.util.LinkedHashMap;
import org.json.JSONObject;

/** Translate the two live grids only. The dock, search and wallpaper stay in place. */
final class PageMotion {
  final Home a;
  final LinkedHashMap<Integer, Home.Cells> spare = new LinkedHashMap<>();
  Home.Cells out, in;
  FrameLayout host;
  FlowMotion.Spring settle;
  int dir, target, style, from;
  float progress, releaseVelocity;
  boolean dock, tracking, committing;
  VelocityTracker velocity;

  PageMotion(Home a) {
    this.a = a;
  }

  void clear() {
    if (settle != null) {
      settle.cancel();
      settle = null;
    }
    if (velocity != null) {
      velocity.recycle();
      velocity = null;
    }
    tracking = false;
    clearSpare();
    in = out = null;
    host = null;
  }

  void finish() {
    if (settle != null) settle.finish();
    if (tracking) complete(false);
  }

  void clearSpare() {
    for (Home.Cells cell : spare.values()) cell.dispose();
    spare.clear();
  }

  Home.Cells obtain(int index) {
    Home.Cells cached = spare.remove(index);
    if (cached != null) return cached;
    return a.new Cells(index);
  }

  boolean begin(int dest, boolean hot, int sign) {
    finish();
    from = hot ? a.dockPage : a.page;
    if (dest == from || dest < 0 || dest >= (hot ? a.n("docks") : a.pages())) return false;
    host = hot ? a.dockSlot : a.pageSlot;
    if (host == null) return false;
    dock = hot;
    target = dest;
    releaseVelocity = 0;
    dir = sign < 0 ? -1 : 1;
    style = a.ms(100) == 0 ? 4 : a.n("effect");
    out = dock ? a.dock : a.grid;
    in = obtain(hot ? -1 - target : target);
    host.addView(in, style == 5 ? 0 : host.getChildCount(), new FrameLayout.LayoutParams(-1, -1));
    if (!dock && a.marker != null) a.marker.start();
    frame(0);
    return true;
  }

  void go(int dest, boolean hot, int sign) {
    if (begin(dest, hot, sign)) animate(true, 238);
  }

  boolean drag(MotionEvent e, float dx, boolean onDock, String app) {
    if (!tracking) {
      boolean hot = onDock && a.n("docks") > 1;
      int delta = dx < 0 ? 1 : -1;
      if (!hot) {
        String cmd = a.gestureAction(dx < 0 ? "left" : "right", app);
        if (!cmd.equals("!next") && !cmd.equals("!prev")) return false;
        if (!cmd.equals(dx < 0 ? "!next" : "!prev")) return false;
      }
      int dest = a.pageTarget(hot ? a.dockPage : a.page, delta, hot).optInt("page");
      if (!begin(dest, hot, delta)) return false;
      tracking = true;
      velocity = VelocityTracker.obtain();
    }
    velocity.addMovement(e);
    float delta = -dx * dir / Math.max(1, host.getWidth());
    frame(Math.max(0, Math.min(1, delta)));
    return true;
  }

  void release(MotionEvent e, boolean cancel) {
    if (!tracking) return;
    velocity.addMovement(e);
    velocity.computeCurrentVelocity(1000);
    float v = -dir * velocity.getXVelocity() / Math.max(1, host.getWidth());
    if (e.getEventTime() - e.getDownTime() > 350 && Math.abs(v) < .04f) v = 0;
    velocity.recycle();
    velocity = null;
    tracking = false;
    JSONObject decision =
        a.call("op", "settlePage", "progress", progress, "velocity", v, "cancel", cancel);
    releaseVelocity = v;
    animate(decision.optBoolean("commit"), decision.optInt("ms"));
  }

  void frame(float t) {
    progress = t;
    if (!dock && a.marker != null) a.marker.progress(from, target, t);
    float x = host.getWidth() * dir;
    switch (style) {
      case 1:
        out.setAlpha(1 - t);
        in.setAlpha(t);
        break;
      case 2:
        scale(out, 1 - .15f * t);
        scale(in, .87f + .13f * t);
        out.setAlpha(1 - t);
        in.setAlpha(t);
        break;
      case 3:
        out.setCameraDistance(a.dp(2500));
        in.setCameraDistance(a.dp(2500));
        out.setRotationY(-dir * 90 * t);
        in.setRotationY(dir * 90 * (1 - t));
        out.setTranslationX(-x * t * .68f);
        in.setTranslationX(x * (1 - t) * .68f);
        out.setAlpha(1 - t * t);
        in.setAlpha(t * (2 - t));
        break;
      case 4:
        out.setAlpha(t < .5f ? 1 : 0);
        in.setAlpha(t < .5f ? 0 : 1);
        break;
      case 5:
        out.setTranslationX(-x * t);
        in.setTranslationX(x * .28f * (1 - t));
        scale(in, .82f + .18f * t);
        in.setAlpha(t);
        break;
      case 6:
        out.setTranslationX(-x * .34f * t);
        out.setAlpha(1 - t);
        scale(out, 1 - .16f * t);
        in.setTranslationX(x * (1 - t));
        break;
      default:
        out.setTranslationX(-x * t);
        in.setTranslationX(x * (1 - t));
    }
  }

  void scale(View v, float s) {
    v.setScaleX(s);
    v.setScaleY(s);
  }

  void reset(View v) {
    scale(v, 1);
    v.setAlpha(1);
    v.setRotationY(0);
    v.setTranslationX(0);
  }

  void animate(boolean commit, int duration) {
    int ms = style == 4 ? 0 : a.ms(duration);
    if (ms == 0 || host.getWidth() == 0) {
      complete(commit);
      return;
    }
    committing = commit;
    float speed = new float[] {0.78f, 1f, 1.36f, 1.8f}[a.n("speed")];
    float stiffness = a.performance.springStiffness() * speed;
    float damping = a.performance.springDamping();
    settle =
        a.fme.spring(
            progress,
            commit ? 1f : 0f,
            releaseVelocity,
            stiffness,
            damping,
            value -> frame(value),
            () -> {
              settle = null;
              complete(committing);
            });
  }

  void complete(boolean commit) {
    if (velocity != null) {
      velocity.recycle();
      velocity = null;
    }
    tracking = false;
    Home.Cells drop = commit ? out : in;
    host.removeView(drop);
    reset(out);
    reset(in);
    if (spare.size() >= 2) {
      Integer oldest = spare.keySet().iterator().next();
      Home.Cells removed = spare.remove(oldest);
      if (removed != null) removed.dispose();
    }
    spare.put(drop.which, drop);
    if (commit) {
      if (dock) {
        a.dockPage = target;
        a.dock = in;
      } else {
        a.page = target;
        a.grid = in;
        a.wallOffset();
      }
    }
    if (!dock && a.marker != null) a.marker.end();
    out = in = null;
    host = null;
  }
}
