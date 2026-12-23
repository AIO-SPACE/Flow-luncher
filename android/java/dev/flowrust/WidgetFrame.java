package dev.flowrust;

import static dev.flowrust.Home.*;

import android.appwidget.AppWidgetHostView;
import android.graphics.*;
import android.os.Build;
import android.util.SizeF;
import android.view.*;
import android.widget.FrameLayout;
import java.util.Collections;
import org.json.JSONObject;

/** Taps and scroll gestures go to RemoteViews, stationary holds belong to Flow. */
final class WidgetFrame extends FrameLayout {
  final Home a;
  boolean held, tracking, moved;
  float x, y;
  final int slop;
  final View content;
  final boolean searchPill;
  int lastW, lastH;

  WidgetFrame(Home host, JSONObject spec, View v) {
    super(host);
    a = host;
    content = v;
    setTag(spec);
    setLongClickable(true);
    setFocusable(true);
    String title = spec.optString("title");
    if (!title.isEmpty()) setContentDescription(title + " widget");
    slop = ViewConfiguration.get(a).getScaledTouchSlop();
    int mode = spec.optInt("inset"),
        pad = a.dp(new int[] {0, 0, 8, 16}[mode]),
        tint = spec.optInt("tint");
    setPadding(pad, pad, pad, pad);
    searchPill = "!bar".equals(spec.optString("key"));
    addView(v, new FrameLayout.LayoutParams(F, F, Gravity.CENTER));
    if (v instanceof AppWidgetHostView) {
      AppWidgetHostView w = (AppWidgetHostView) v;
      Rect p = AppWidgetHostView.getDefaultPaddingForWidget(a, w.getAppWidgetInfo().provider, null);
      if (mode == 1) w.setPadding(0, 0, 0, 0);
      else w.setPadding(p.left, p.top, p.right, p.bottom);
      if (a.n("widgetRadius") > 0) {
        w.setOutlineProvider(
            new ViewOutlineProvider() {
              public void getOutline(View view, Outline out) {
                out.setRoundRect(
                    0, 0, view.getWidth(), view.getHeight(), a.dp(a.n("widgetRadius")));
              }
            });
        w.setClipToOutline(true);
      } else w.setClipToOutline(false);
    }
    if (tint != 0 && !"!battery".equals(spec.optString("key"))) {
      Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
      paint.setColorFilter(new PorterDuffColorFilter(alpha(tint, 26), PorterDuff.Mode.SRC_ATOP));
      setLayerType(LAYER_TYPE_HARDWARE, paint);
    }
  }

  /** Detach the provider view before its stable-ID wrapper is discarded or moved. */
  void detachContent() {
    if (content.getParent() == this) removeView(content);
  }

  // A search field keeps its touch height even in a tall grid allocation.
  // Only the outer selection frame follows a vertical resize.
  @Override
  protected void onMeasure(int widthSpec, int heightSpec) {
    if (searchPill) {
      int h = Math.max(1, MeasureSpec.getSize(heightSpec) - getPaddingTop() - getPaddingBottom());
      content.getLayoutParams().height = Math.min(a.dp(48), h);
    }
    super.onMeasure(widthSpec, heightSpec);
  }

  final Runnable updateSize = () -> sendSize();

  private void sendSize() {
    if (!(content instanceof AppWidgetHostView)
        || !isAttachedToWindow()
        || content.getParent() != this) return;
    AppWidgetHostView view = (AppWidgetHostView) content;
    int w = a.touch.dip(view.getWidth()), h = a.touch.dip(view.getHeight());
    if (w < 1 || h < 1 || (w == lastW && h == lastH)) return;
    try {
      if (Build.VERSION.SDK_INT >= 31)
        view.updateAppWidgetSize(
            new android.os.Bundle(), Collections.singletonList(new SizeF(w, h)));
      else view.updateAppWidgetSize(null, w, h, w, h);
      lastW = w;
      lastH = h;
    } catch (RuntimeException ignored) {
    }
  }

  @Override
  protected void onLayout(boolean changed, int l, int t, int r, int b) {
    super.onLayout(changed, l, t, r, b);
    if (content instanceof AppWidgetHostView && (changed || lastW == 0)) {
      removeCallbacks(updateSize);
      if (a.resize == null || a.resize.active < 0 || a.resize.target != this) post(updateSize);
    }
  }

  void showMenu() {
    if (!tracking
        || !isAttachedToWindow()
        || a.touch.dragging
        || a.resize != null
        || a.studio.open
        || a.drawer.open
        || !a.visible) return;
    tracking = false;
    held = true;
    long now = android.os.SystemClock.uptimeMillis();
    MotionEvent abort = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, x, y, 0);
    super.dispatchTouchEvent(abort);
    abort.recycle();
    performLongClick();
  }

  final Runnable hold = () -> showMenu();

  void cancel() {
    tracking = false;
    removeCallbacks(hold);
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    return true;
  }

  @Override
  public boolean dispatchTouchEvent(MotionEvent e) {
    int type = e.getActionMasked();
    if (type == MotionEvent.ACTION_DOWN) {
      x = e.getX();
      y = e.getY();
      cancel();
      held = moved = false;
      tracking = true;
      postDelayed(hold, ViewConfiguration.getLongPressTimeout());
    }
    if (type == MotionEvent.ACTION_MOVE) {
      double delta = Math.hypot(e.getX() - x, e.getY() - y);
      if (delta > slop) cancel();
      if (held && !moved && delta > a.dp(14) && !a.on("locked")) {
        moved = true;
        if (a.resize != null) a.resize.finish(true);
        a.quick.hide();
        a.touch.startDrag(this, (JSONObject) getTag());
      }
    }
    if (type == MotionEvent.ACTION_POINTER_DOWN) cancel();
    if (type == MotionEvent.ACTION_CANCEL || type == MotionEvent.ACTION_UP) {
      cancel();
      if (held) {
        held = false;
        return true;
      }
    }
    if (!held) super.dispatchTouchEvent(e);
    return true;
  }

  @Override
  protected void onDetachedFromWindow() {
    cancel();
    removeCallbacks(updateSize);
    super.onDetachedFromWindow();
  }

  @Override
  public boolean performLongClick() {
    a.pulse(HOLD);
    JSONObject spec = (JSONObject) getTag();
    if (a.on("locked") || spec.optString("key").equals("!pending")) a.panels.item(spec);
    else a.beginResize(spec.optInt("id"));
    return true;
  }
}
