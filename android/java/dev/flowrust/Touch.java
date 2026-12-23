package dev.flowrust;

import static dev.flowrust.Home.*;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.function.*;
import org.json.*;

final class Touch {
  Home a;
  float x, y, dist, angle, midY;
  long last;
  float lx, ly;
  boolean twice, multi, hot, ignore, dragging, consumed;
  JSONObject start;
  View source;

  void endDrag() {
    if (source != null) {
      source.setAlpha(1);
      source = null;
    }
    dragging = false;
  }

  View.DragShadowBuilder shadow(View v) {
    View icon =
        v instanceof LinearLayout
                && ((LinearLayout) v).getChildCount() > 0
                && ((LinearLayout) v).getChildAt(0) instanceof FrameLayout
            ? ((LinearLayout) v).getChildAt(0)
            : v;
    return new View.DragShadowBuilder(icon) {
      public void onProvideShadowMetrics(Point size, Point touch) {
        size.set(
            Math.max(1, (int) (icon.getWidth() * 1.10)),
            Math.max(1, (int) (icon.getHeight() * 1.10)));
        touch.set(size.x / 2, size.y / 2);
      }

      public void onDrawShadow(Canvas c) {
        c.scale(1.10f, 1.10f);
        icon.draw(c);
      }
    };
  }

  Touch(Home a) {
    this.a = a;
  }

  float sensitivity() {
    return Math.max(60f, Math.min(160f, a.n("gestureSensitivity"))) / 100f;
  }

  boolean event(MotionEvent e) {
    if (dragging) return false;
    float xx = e.getRawX(), yy = e.getRawY(), dx = xx - x, dy = yy - y;
    int action = e.getActionMasked();
    if (a.motion.tracking && action != MotionEvent.ACTION_MOVE) {
      a.motion.release(e, action != MotionEvent.ACTION_UP);
      consumed = true;
      last = 0;
      return true;
    }
    switch (action) {
      case MotionEvent.ACTION_MOVE:
        if (!ignore
            && !multi
            && !consumed
            && (a.motion.tracking
                || Math.abs(dx) > a.dp(10) / sensitivity()
                    && Math.abs(dx) > Math.abs(dy) * 1.18f))
          return a.motion.drag(e, dx, hot, start == null ? "" : start.optString("key"));
        break;
      case MotionEvent.ACTION_DOWN:
        x = xx;
        y = yy;
        multi = consumed = ignore = false;
        int[] xy = new int[2];
        hot = false;
        if (a.dock != null) {
          a.dock.getLocationOnScreen(xy);
          hot = yy >= xy[1] && yy <= xy[1] + a.dock.getHeight();
        }
        start = (hot ? a.dock : a.grid).hit(x, y);
        if (start != null && Widgets.isWidget(start)) ignore = true;
        twice = e.getEventTime() - last < 320 && Math.hypot(x - lx, y - ly) < a.dp(44);
        break;
      case MotionEvent.ACTION_POINTER_DOWN:
        if (e.getPointerCount() == 2) {
          multi = true;
          dist = distance(e);
          angle = angle(e);
          midY = (e.getY(0) + e.getY(1)) / 2;
        }
        break;
      case MotionEvent.ACTION_POINTER_UP:
        if (multi && !consumed && !ignore && e.getPointerCount() == 2) {
          String key =
              a.call(
                      "op",
                      "motion",
                      "multi",
                      true,
                      "turn",
                      Math.round((angle(e) - angle) * sensitivity()),
                      "span",
                      Math.round(dip(distance(e) - dist) * sensitivity()),
                      "dy",
                      Math.round(dip((e.getY(0) + e.getY(1)) / 2 - midY) * sensitivity()))
                  .optString("gesture");
          if (!key.isEmpty()) a.gesture(key, "");
          consumed = true;
          return true;
        }
        break;
      case MotionEvent.ACTION_UP:
        if (ignore) return false;
        if (multi || consumed) return true;
        String direction =
            a.call(
                    "op",
                    "motion",
                    "dx",
                    Math.round(dip(dx) * sensitivity()),
                    "dy",
                    Math.round(dip(dy) * sensitivity()),
                    "twice",
                    twice)
                .optString("gesture");
        if (!direction.isEmpty() && !direction.equals("double")) {
          last = 0;
          if (hot && a.n("docks") > 1 && (direction.equals("left") || direction.equals("right")))
            a.step(dx < 0 ? 1 : -1, true);
          else if (start != null
              && start.optString("key").equals("!folder")
              && direction.equals("up")) a.panels.folder(start);
          else a.gesture(direction, start == null ? "" : start.optString("key"));
          return true;
        }
        if (start == null) {
          if (twice) {
            a.gesture("double", "");
            last = 0;
            return true;
          }
          last = e.getEventTime();
          lx = x;
          ly = y;
        } else last = 0;
    }
    return false;
  }

  int dip(float pixels) {
    return Math.round(pixels / a.getResources().getDisplayMetrics().density);
  }

  float distance(MotionEvent e) {
    return (float) Math.hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0));
  }

  float angle(MotionEvent e) {
    return (float) Math.toDegrees(Math.atan2(e.getY(1) - e.getY(0), e.getX(1) - e.getX(0)));
  }

  // A stationary hold opens actions while the finger is still down. Only a
  // deliberate continuation starts a platform drag and reveals the workspace.
  void iconHold(View tile, String key, JSONObject item) {
    tile.setHapticFeedbackEnabled(false);
    class Hold implements View.OnTouchListener, View.OnLongClickListener {
      boolean armed;
      int downX, downY;

      @Override
      public boolean onLongClick(View v) {
        a.pulse(HOLD);
        if (item == null) a.panels.app(key, v);
        else a.panels.item(item);
        armed = a.quick.showing() && !a.on("locked");
        if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(true);
        return true;
      }

      @Override
      public boolean onTouch(View v, MotionEvent e) {
        switch (e.getActionMasked()) {
          case MotionEvent.ACTION_DOWN:
            if (a.on("tapPop") && a.ms(80) > 0)
              a.fme.scale(v, .94f, .94f);
            armed = false;
            downX = Math.round(e.getRawX());
            downY = Math.round(e.getRawY());
            break;
          case MotionEvent.ACTION_MOVE:
            if (!armed
                || !a.quick.showing()
                || dragging
                || Math.hypot(e.getRawX() - downX, e.getRawY() - downY) < a.dp(14)) break;
            armed = false;
            a.fme.scale(v, 1f, 1f);
            a.quick.hide();
            v.setPressed(false);
            if (item != null) {
              startDrag(v, item);
              break;
            }
            JSONObject drag =
                obj("drawer", true, "key", key, "w", 1, "h", 1, "startX", downX, "startY", downY);
            dragging = v.startDragAndDrop(ClipData.newPlainText("flow", "add"), shadow(v), drag, 0);
            if (dragging) a.drawer.panel.setVisibility(View.INVISIBLE);
            else a.panels.app(key, v);
            break;
          case MotionEvent.ACTION_UP:
          case MotionEvent.ACTION_CANCEL:
          case MotionEvent.ACTION_POINTER_DOWN:
            if (a.on("tapPop")) a.fme.scale(v, 1f, 1f);
            armed = false;
            break;
        }
        return false;
      }
    }
    Hold hold = new Hold();
    tile.setOnLongClickListener(hold);
    tile.setOnTouchListener(hold);
  }

  boolean startDrag(View v, JSONObject it) {
    if (a.on("locked")) {
      a.panels.item(it);
      return true;
    }
    a.pulse(HOLD);
    dragging = v.startDragAndDrop(ClipData.newPlainText("flow", "move"), shadow(v), it, 0);
    if (!dragging) a.panels.item(it);
    else {
      source = v;
      v.setAlpha(0);
    }
    return true;
  }

  boolean drop(Home.Cells target, DragEvent e) {
    if (!(e.getLocalState() instanceof JSONObject)) return false;
    JSONObject it = (JSONObject) e.getLocalState();
    switch (e.getAction()) {
      case DragEvent.ACTION_DRAG_ENTERED:
        target.setForeground(new Guide(a, target, it));
        break;
      case DragEvent.ACTION_DRAG_LOCATION:
        if (target.getForeground() instanceof Guide)
          ((Guide) target.getForeground()).update(e.getX(), e.getY());
        break;
      case DragEvent.ACTION_DRAG_EXITED:
        target.setForeground(null);
        break;
      case DragEvent.ACTION_DRAG_ENDED:
        target.setForeground(null);
        endDrag();
        if (it.optBoolean("tray")) a.studio.carried = null;
        if (it.optBoolean("drawer")
            && !e.getResult()
            && a.drawer.open
            && a.drawer.panel.getVisibility() != View.VISIBLE) {
          a.drawer.panel.setVisibility(View.VISIBLE);
          a.panels.app(it.optString("key"), a.drawer.anchor(it.optString("key")));
        }
        break;
      case DragEvent.ACTION_DROP:
        dragging = false;
        int w = it.optInt("w"), h = it.optInt("h");
        float col = (e.getX() - target.getPaddingLeft()) / target.cellW(target.getWidth()),
            row = e.getY() * target.r / target.getHeight();
        JSONObject snap =
            a.call("op", "snap", "page", target.which, "col", col, "row", row, "w", w, "h", h);
        int tx = snap.optInt("x"), ty = snap.optInt("y");
        if (it.optBoolean("tray")) {
          Studio.Entry choice = a.studio.carried;
          JSONObject check =
              a.call(
                  "op",
                  "preview",
                  "page",
                  target.which,
                  "col",
                  col,
                  "row",
                  row,
                  "w",
                  w,
                  "h",
                  h,
                  "key",
                  it.optString("key"));
          if (check.optString("kind").equals("blocked")) {
            a.say("Choose a free space for this widget");
            return true;
          }
          a.main.post(() -> a.studio.drop(choice, target.which, tx, ty));
          return true;
        }
        if (it.optBoolean("drawer")) {
          boolean moved =
              Math.hypot(
                      e.getX() + offset(target, 0) - it.optInt("startX"),
                      e.getY() + offset(target, 1) - it.optInt("startY"))
                  > a.dp(22);
          if (moved) {
            a.main.post(
                () -> {
                  a.drawer.hide();
                  a.change(
                      "op",
                      "add",
                      "key",
                      it.optString("key"),
                      "x",
                      tx,
                      "y",
                      ty,
                      "page",
                      target.which);
                });
          } else
            a.main.post(
                () -> {
                  a.drawer.panel.setVisibility(View.VISIBLE);
                  a.panels.app(it.optString("key"), a.drawer.anchor(it.optString("key")));
                });
          return true;
        }
        boolean same =
            target.which == it.optInt("page")
                && ((tx == it.optInt("x") && ty == it.optInt("y"))
                    || Math.hypot(
                            e.getX() + offset(target, 0) - this.x,
                            e.getY() + offset(target, 1) - this.y)
                        < a.dp(18));
        a.main.post(
            () -> {
              if (same) a.panels.item(it);
              else a.moveDelta(it.optInt("id"), target.which, tx, ty);
            });
    }
    return true;
  }

  int offset(View v, int index) {
    int[] xy = new int[2];
    v.getLocationOnScreen(xy);
    return xy[index];
  }
}
