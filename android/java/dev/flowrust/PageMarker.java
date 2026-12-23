package dev.flowrust;

import android.graphics.*;
import android.view.*;

/** Occupies a single fixed row. Indicator and caret share the exact horizontal center. */
final class PageMarker extends View {
  final Home a;
  final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  final float density, unit;
  final int count, style, mode, color;
  final boolean arrow;
  float active, t;
  int from, to;
  String position;
  FlowMotion.Spring fade;
  final Runnable rest = () -> setMix(0);

  PageMarker(Home h) {
    super(h);
    a = h;
    density = getResources().getDisplayMetrics().density;
    unit = density * a.n("markerSize") / 100f;
    count = a.pages();
    style = a.n("indicator");
    mode = a.n("markerMode");
    arrow = a.on("arrow");
    color =
        a.n("markerColor") == 1 ? a.ui.home : a.n("markerColor") == 2 ? Color.BLACK : Color.WHITE;
    active = style != 0 && (mode == 1 || !arrow) ? 1 : 0;
    paint.setStrokeCap(Paint.Cap.ROUND);
    paint.setTextAlign(Paint.Align.CENTER);
    paint.setTextSize(12 * unit);
    paint.setShadowLayer(1.5f * density, 0, .5f * density, 0x56000000);
    from = to = a.page;
    label();
    setOnClickListener(
        v -> {
          if (arrow) a.action("!drawer");
          else a.panels.pages();
        });
    setOnLongClickListener(
        v -> {
          a.panels.pages();
          return true;
        });
  }

  void label() {
    position = (a.page + 1) + " / " + count;
    setContentDescription(
        (arrow ? "Open app drawer. " : "") + "Page " + (a.page + 1) + " of " + count);
  }

  void setMix(float target) {
    if (style == 0 || mode == 1 || !arrow) return;
    int duration = a.ms(135);
    if (duration == 0 || a.fme == null) {
      if (fade != null) fade.cancel();
      fade = null;
      active = target;
      invalidate();
      return;
    }
    if (fade != null && fade.isRunning()) {
      // Direction changes preserve the current spring velocity rather than restarting a tween.
      fade.retarget(target);
      return;
    }
    float stiffness = a.performance == null ? 260f : a.performance.springStiffness();
    float damping = a.performance == null ? .92f : a.performance.springDamping();
    fade =
        a.fme.spring(
            active,
            target,
            0f,
            stiffness,
            damping,
            value -> {
              active = Math.max(0f, Math.min(1f, value));
              invalidate();
            },
            () -> fade = null);
  }

  void start() {
    removeCallbacks(rest);
    if (mode == 0) setMix(1);
  }

  void progress(int old, int next, float f) {
    from = old;
    to = next;
    t = f;
    invalidate();
  }

  void end() {
    from = to = a.page;
    t = 0;
    label();
    setMix(1);
    removeCallbacks(rest);
    postDelayed(rest, a.n("markerDelay"));
    invalidate();
  }

  protected void onDetachedFromWindow() {
    removeCallbacks(rest);
    if (fade != null) fade.cancel();
    fade = null;
    super.onDetachedFromWindow();
  }

  protected void onDraw(Canvas c) {
    float x = getWidth() / 2f, y = getHeight() / 2f;
    paint.setColor(color);
    if (arrow && active < .5f) {
      paint.setAlpha(Math.round(255 * (1 - 2 * active)));
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(1.65f * unit);
      float w = 5 * unit;
      c.drawLine(x - w, y + 2 * unit, x, y - 2.4f * unit, paint);
      c.drawLine(x, y - 2.4f * unit, x + w, y + 2 * unit, paint);
    }
    if (style == 0 || active <= .5f) return;
    float strength = 2 * active - 1;
    paint.setStyle(Paint.Style.FILL);
    paint.setAlpha(Math.round(strength * 255));
    if (style == 3) {
      c.drawText(position, x, y + 4 * unit, paint);
      return;
    }
    float gap = Math.min((getWidth() - 32 * density) / count, (style == 2 ? 19 : 12) * unit);
    for (int i = 0; i < count; i++) {
      float f = (i == from ? 1 - t : 0) + (i == to ? t : 0), cx = x + (i - (count - 1) / 2f) * gap;
      paint.setAlpha(Math.round(strength * (105 + 150 * f)));
      if (style == 2) {
        paint.setStrokeWidth(2 * unit);
        c.drawLine(cx - gap * .35f, y, cx + gap * .35f, y, paint);
      } else {
        paint.setStyle(style == 4 && f < .5f ? Paint.Style.STROKE : Paint.Style.FILL);
        paint.setStrokeWidth(1.1f * unit);
        c.drawCircle(cx, y, Math.min(.36f * gap, (2.3f + .85f * f) * unit), paint);
      }
    }
  }
}
