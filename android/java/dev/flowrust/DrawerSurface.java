package dev.flowrust;

import static dev.flowrust.Home.*;

import android.graphics.Rect;
import android.view.*;
import android.widget.*;

// Own the pointer stream across search, tabs, empty space and the grid.
// Stop the child once when a vertical pull takes over at the top of the list.
final class DrawerSurface extends LinearLayout {
  final Drawer d;
  final Home a;
  float x, y, top, amount;
  boolean pulling, ignored, overList, two;
  VelocityTracker tracker;
  FlowMotion.Spring settle;

  DrawerSurface(Drawer drawer) {
    super(drawer.a);
    d = drawer;
    a = d.a;
    setOrientation(VERTICAL);
    setClickable(true);
    setFocusableInTouchMode(true);
    setGravity(Gravity.TOP);
    FlowEffects.panel(a, this, a.ui.drawer, "drawer", 100);
  }

  boolean hit(View v, MotionEvent e) {
    Rect bounds = new Rect();
    return v != null
        && v.getGlobalVisibleRect(bounds)
        && bounds.contains((int) e.getRawX(), (int) e.getRawY());
  }

  @Override
  public boolean dispatchTouchEvent(MotionEvent e) {
    int type = e.getActionMasked();
    if (!d.open || d.panel != this) return true;
    if (type == MotionEvent.ACTION_DOWN) {
      if (settle != null) {
        settle.cancel();
        settle = null;
      }
      x = e.getRawX();
      y = top = e.getRawY();
      amount = 0;
      pulling = two = false;
      ignored = hit(d.track, e);
      overList = hit(d.grid, e);
      if (tracker != null) tracker.recycle();
      tracker = VelocityTracker.obtain();
    }
    if (tracker != null) tracker.addMovement(e);
    if (type == MotionEvent.ACTION_POINTER_DOWN) two = true;
    float dx = e.getRawX() - x, dy = e.getRawY() - y;
    if ((type == MotionEvent.ACTION_MOVE || type == MotionEvent.ACTION_UP)
        && !ignored
        && !a.touch.dragging
        && !a.quick.showing()) {
      if (!pulling) {
        if (Math.abs(dx) > a.dp(14) && Math.abs(dx) > Math.abs(dy) * 1.2f) ignored = true;
        if (overList && d.grid != null && d.grid.canScrollVertically(-1)) top = e.getRawY();
        else if (!ignored
            && e.getRawY() - top > a.dp(10) / Math.max(.6f, Math.min(1.6f, a.n("gestureSensitivity") / 100f))
            && dy > Math.abs(dx) * 1.1f) {
          pulling = true;
          MotionEvent cancel = MotionEvent.obtain(e);
          cancel.setAction(MotionEvent.ACTION_CANCEL);
          super.dispatchTouchEvent(cancel);
          cancel.recycle();
          a.fme.cancel(this);
          setScaleX(1);
          setScaleY(1);
          setAlpha(1);
        }
      }
      if (pulling) {
        amount = Math.max(0, e.getRawY() - top);
        float intensity = Math.max(0f, Math.min(2f, a.n("overscrollIntensity") / 100f));
        if (!a.on("reduce") && a.n("drawerMotion") != 3) {
          setTranslationY(.88f * intensity * Math.max(0, amount - a.dp(8)));
          setAlpha(1 - Math.min(.45f * intensity, amount / Math.max(1, getHeight()) * .72f * intensity));
        }
      }
    }
    if (type == MotionEvent.ACTION_UP || type == MotionEvent.ACTION_CANCEL) {
      int speed = 0;
      if (tracker != null) {
        tracker.computeCurrentVelocity(1000);
        speed = a.touch.dip(tracker.getYVelocity());
        tracker.recycle();
        tracker = null;
      }
      if (pulling) {
        pulling = false;
        boolean close =
            type == MotionEvent.ACTION_UP
                && a.call(
                        "op",
                        "endPull",
                        "distance",
                        a.touch.dip(amount),
                        "velocity",
                        speed,
                        "height",
                        a.touch.dip(getHeight()))
                    .optBoolean("close");
        if (close && !(two && a.on("pull"))) d.dismiss();
        else {
          if (a.ms(170) == 0) {
            setTranslationY(0);
            setAlpha(1);
          } else {
            float intensity = Math.max(0f, Math.min(2f, a.n("overscrollIntensity") / 100f));
            float release = speed * getResources().getDisplayMetrics().density * .88f * intensity;
            float from = getTranslationY();
            settle = a.fme.spring(
                from,
                0f,
                release,
                a.performance.springStiffness(),
                a.performance.springDamping(),
                value -> {
                  setTranslationY(value);
                  setAlpha(1 - Math.min(.45f * intensity, Math.max(0f, value) / Math.max(1, getHeight()) * .72f * intensity));
                },
                () -> {
                  settle = null;
                  setTranslationY(0);
                  setAlpha(1);
                });
          }
          if (close) a.finder.show();
        }
        return true;
      }
    }
    return pulling || super.dispatchTouchEvent(e);
  }
}
