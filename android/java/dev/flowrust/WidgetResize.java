package dev.flowrust;

import static dev.flowrust.Home.*;

import android.appwidget.AppWidgetProviderInfo;
import android.graphics.*;
import android.os.Build;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import org.json.*;

/** Live layout preview. The Rust engine only commits when the user leaves the frame. */
final class WidgetResize extends FrameLayout {
  final Home a;
  final Home.Cells grid;
  final int id;
  final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
  final RectF frame = new RectF();
  final int[] origin = new int[2], offset = new int[2];
  final JSONObject original;
  JSONObject draft, start;
  final String[] edges = {"left", "top", "right", "bottom", "move", "corner"};
  int active = -1, minW = 1, minH = 1, maxW, maxH, oldX, oldY;
  float downX, downY;
  boolean blocked, softened;
  final Path aperture = new Path();
  final View target;
  final LinearLayout menu;

  WidgetResize(Home app, JSONObject item) {
    super(app);
    a = app;
    grid = a.grid;
    id = item.optInt("id");
    original = draft = item;
    maxW = grid.c;
    maxH = grid.r;
    if (!a.on("freeResize")) {
      AppWidgetProviderInfo info = a.widgets.info(item);
      if (info != null) {
        int[] limits = a.widgets.limits(info, item);
        minW = limits[0];
        minH = limits[1];
        maxW = limits[2];
        maxH = limits[3];
      }
    }
    target = a.itemView(id);
    setWillNotDraw(false);
    menu = a.line(false);
    menu.setBackground(a.shape(0xf2323337, 15));
    menu.setElevation(a.dp(6));
    TextView remove = a.ui.center("Remove widget", 15, Color.WHITE);
    remove.setPadding(a.dp(15), 0, a.dp(2), 0);
    android.graphics.drawable.Drawable cancelIcon = a.getDrawable(R.drawable.ic_remove_circle);
    cancelIcon.setBounds(0, 0, a.dp(23), a.dp(23));
    remove.setCompoundDrawables(cancelIcon, null, null, null);
    remove.setCompoundDrawablePadding(a.dp(9));
    remove.setSingleLine();
    remove.setContentDescription("Remove widget");
    remove.setOnClickListener(
        v -> {
          finish(false);
          a.panels.remove(original);
          a.pulse(ACCEPT);
        });
    a.weight(menu, remove);
    menu.addView(
        a.ui.tool(
            R.drawable.ic_more_vert_24dp,
            "Widget options",
            Color.WHITE,
            () -> {
              finish(true);
              JSONObject now = a.item(id);
              if (now != null) a.panels.item(now);
            }),
        a.dp(46),
        F);
    addView(menu, new LayoutParams(Math.min(a.dp(240), a.width() - a.dp(32)), a.dp(54)));
    setFocusableInTouchMode(true);
    setClickable(true);
    setContentDescription(
        "Resize widget. Drag the white corner or an edge. Drag inside to move. Tap outside to save."
            + " Back cancels.");
  }

  void open() {
    a.root.addView(this, F, F);
    a.desktop.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    requestFocus();
    if (a.ms(125) > 0) {
      setAlpha(0);
      animate().alpha(1).setDuration(a.ms(125)).start();
    }
  }

  float pitchX() {
    return Math.max(1, grid.cellW(grid.getWidth()));
  }

  float pitchY() {
    return Math.max(1, grid.getHeight() / (float) grid.r);
  }

  JSONArray box() {
    int x = draft.optInt("x"), y = draft.optInt("y");
    return new JSONArray()
        .put(Math.round(x * .5f * pitchX()))
        .put(Math.round(y * .5f * pitchY()))
        .put(Math.round((x * .5f + draft.optInt("w")) * pitchX()))
        .put(Math.round((y * .5f + draft.optInt("h")) * pitchY()));
  }

  void coordinates() {
    grid.getLocationInWindow(offset);
    getLocationInWindow(origin);
    int x = offset[0] - origin[0] + grid.getPaddingLeft(), y = offset[1] - origin[1];
    JSONArray b = box();
    float margin = a.dp(9);
    frame.set(
        Math.max(margin, x + b.optInt(0) + a.dp(2)),
        Math.max(margin, y + b.optInt(1) + a.dp(2)),
        Math.min(getWidth() - margin, x + b.optInt(2) - a.dp(2)),
        Math.min(getHeight() - margin, y + b.optInt(3) - a.dp(2)));
  }

  boolean allowed(int edge) {
    if (edge == 5) return maxW > minW || maxH > minH;
    return edge % 2 == 0 ? maxW > minW : maxH > minH;
  }

  @Override
  protected void onLayout(boolean changed, int l, int t, int r, int b) {
    super.onLayout(changed, l, t, r, b);
    positionMenu();
  }

  void positionMenu() {
    if (menu.getMeasuredWidth() == 0) return;
    coordinates();
    int w = menu.getMeasuredWidth(), h = menu.getMeasuredHeight();
    int x = (int) Math.max(a.dp(6), Math.min(frame.centerX() - w / 2f, getWidth() - w - a.dp(6)));
    int y = (int) frame.bottom + a.dp(14);
    if (y + h > getHeight() - a.dp(5)) y = (int) frame.top - a.dp(14) - h;
    if (y < 0) y = Math.max(a.dp(4), getHeight() - h - a.dp(8));
    menu.layout(x, y, x + w, y + h);
  }

  @Override
  protected void onDraw(Canvas c) {
    coordinates();
    float radius = Math.max(1, Math.min(a.dp(16), Math.min(frame.width(), frame.height()) / 2));
    if (active < 0) {
      aperture.rewind();
      aperture.addRoundRect(frame, radius, radius, Path.Direction.CW);
      int mark = c.save();
      c.clipOutPath(aperture);
      c.drawColor(0x57000000);
      c.restoreToCount(mark);
    } else {
      ink.setStyle(Paint.Style.FILL);
      ink.setColor(0x1affffff);
      c.drawRoundRect(frame, radius, radius, ink);
    }
    ink.setStyle(Paint.Style.STROKE);
    ink.setStrokeCap(Paint.Cap.ROUND);
    ink.setStrokeWidth(a.dp(active >= 0 ? 3.5f : 1.8f));
    ink.setColor(blocked ? 0xc9ffaf91 : 0x67ffffff);
    c.drawRoundRect(frame, radius, radius, ink);
    if (allowed(5)) {
      ink.setColor(blocked ? 0xffffb095 : Color.WHITE);
      ink.setStrokeWidth(a.dp(active == 5 ? 8 : 5.5f));
      c.drawArc(
          frame.right - 2 * radius,
          frame.bottom - 2 * radius,
          frame.right,
          frame.bottom,
          0,
          90,
          false,
          ink);
    }
  }

  int select(float x, float y) {
    float slop = a.dp(16);
    if (allowed(5) && Math.hypot(x - frame.right, y - frame.bottom) <= a.dp(31)) return 5;
    if (x < frame.left - slop
        || y < frame.top - slop
        || x > frame.right + slop
        || y > frame.bottom + slop) return -1;
    float[] gaps = {
      Math.abs(x - frame.left),
      Math.abs(y - frame.top),
      Math.abs(x - frame.right),
      Math.abs(y - frame.bottom)
    };
    int edge = -1;
    for (int i = 0; i < 4; i++)
      if (allowed(i) && gaps[i] < slop) {
        edge = i;
        slop = gaps[i];
      }
    return edge < 0 && frame.contains(x, y) ? 4 : edge;
  }

  void soften(boolean enabled) {
    boolean use = enabled && a.on("resizeBlur") && !a.on("reduce");
    if (target == null || softened == use) return;
    softened = use;
    if (Build.VERSION.SDK_INT >= 31 && target.isHardwareAccelerated()) {
      float radius = Math.max(1, a.dp(4));
      target.setRenderEffect(
          use ? RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP) : null);
    } else target.setAlpha(use ? .71f : 1f);
  }

  void settle() {
    soften(false);
    active = -1;
    blocked = false;
    menu.setVisibility(VISIBLE);
    positionMenu();
    if (target instanceof WidgetFrame) {
      WidgetFrame frameView = (WidgetFrame) target;
      frameView.removeCallbacks(frameView.updateSize);
      frameView.post(frameView.updateSize);
    }
    invalidate();
  }

  @Override
  protected void onDetachedFromWindow() {
    soften(false);
    super.onDetachedFromWindow();
  }

  void adjust(int edge, int dx, int dy) {
    if (dx == oldX && dy == oldY) return;
    oldX = dx;
    oldY = dy;
    JSONObject next =
        a.call(
            "op",
            "adjust",
            "id",
            id,
            "edge",
            edges[edge],
            "start",
            start,
            "dx",
            dx,
            "dy",
            dy,
            "minW",
            minW,
            "minH",
            minH,
            "maxW",
            maxW,
            "maxH",
            maxH);
    if (!next.has("w")) return;
    boolean before = blocked;
    blocked = next.optBoolean("blocked");
    if (blocked && !before) a.pulse(BLOCK);
    if (!same(draft, next)) {
      draft = next;
      grid.preview(id, box());
      if (!blocked) a.pulse(TICK);
    }
    invalidate();
  }

  boolean same(JSONObject a, JSONObject b) {
    return a.optInt("x") == b.optInt("x")
        && a.optInt("y") == b.optInt("y")
        && a.optInt("w") == b.optInt("w")
        && a.optInt("h") == b.optInt("h");
  }

  void move(MotionEvent e) {
    float scale = active == 4 && a.on("half") ? 2 : 1;
    float dx = (e.getX() - downX) * scale / pitchX(), dy = (e.getY() - downY) * scale / pitchY();
    adjust(
        active,
        (active >= 4 || active % 2 == 0) ? Math.round(dx) : 0,
        (active >= 4 || active % 2 == 1) ? Math.round(dy) : 0);
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    switch (e.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        coordinates();
        downX = e.getX();
        downY = e.getY();
        active = select(downX, downY);
        if (active >= 0) {
          menu.setVisibility(INVISIBLE);
          if (active != 4) {
            soften(true);
            a.pulse(TICK);
          }
        }
        oldX = oldY = 0;
        start = draft;
        blocked = false;
        invalidate();
        break;
      case MotionEvent.ACTION_MOVE:
        if (active >= 0) move(e);
        break;
      case MotionEvent.ACTION_UP:
        if (active < 0) {
          performClick();
          return true;
        }
        move(e);
        settle();
        if (!same(start, draft)) a.pulse(ACCEPT);
        if (!same(start, draft))
          announceForAccessibility(draft.optInt("w") + " by " + draft.optInt("h"));
        break;
      case MotionEvent.ACTION_CANCEL:
        if (start != null) {
          draft = start;
          grid.preview(id, box());
        }
        settle();
        break;
    }
    return true;
  }

  @Override
  public boolean performClick() {
    super.performClick();
    finish(true);
    return true;
  }

  @Override
  public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo node) {
    super.onInitializeAccessibilityNodeInfo(node);
    String[] labels = {"Wider", "Narrower", "Taller", "Shorter", "Cancel changes", "Save changes"};
    for (int i = 0; i < labels.length; i++)
      node.addAction(new AccessibilityNodeInfo.AccessibilityAction(0x01400000 + i, labels[i]));
  }

  @Override
  public boolean performAccessibilityAction(int action, android.os.Bundle args) {
    int i = action - 0x01400000;
    if (i == 5) {
      finish(true);
      return true;
    }
    if (i == 4) {
      finish(false);
      return true;
    }
    if (i >= 0 && i < 4) {
      oldX = oldY = 0;
      start = draft;
      int d = i % 2 == 0 ? 1 : -1;
      if (i < 2) adjust(2, d, 0);
      else adjust(3, 0, d);
      if (same(start, draft) && d == 1) {
        if (i < 2) adjust(0, -1, 0);
        else adjust(1, 0, -1);
      }
      settle();
      announceForAccessibility(draft.optInt("w") + " by " + draft.optInt("h"));
      return true;
    }
    return super.performAccessibilityAction(action, args);
  }

  void finish(boolean save) {
    if (a.resize != this) return;
    soften(false);
    a.resize = null;
    a.root.removeView(this);
    a.desktop.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
    if (save && !same(original, draft) && a.item(id) != null)
      a.apply(
          "op",
          "resize",
          "id",
          id,
          "x",
          draft.optInt("x"),
          "y",
          draft.optInt("y"),
          "w",
          draft.optInt("w"),
          "h",
          draft.optInt("h"));
    grid.sync(id);
  }
}
