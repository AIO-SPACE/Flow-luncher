package dev.flowrust;

import static dev.flowrust.Home.*;

import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.List;
import java.util.function.IntConsumer;

/** Keep actions beside their anchor. Large menus scroll inside the safe display area. */
final class QuickMenu {
  final Home a;
  FrameLayout layer;
  View behind;
  int prior;
  FlowMotion.Spring transition;

  QuickMenu(Home host) {
    a = host;
  }

  boolean showing() {
    return layer != null;
  }

  void hide() {
    if (layer == null) return;
    if (transition != null) transition.cancel();
    transition = null;
    a.root.removeView(layer);
    FlowEffects.setBackdropOwner(a, "quickMenu", false);
    layer = null;
    if (behind != null) behind.setImportantForAccessibility(prior);
    behind = null;
  }

  void show(View anchor, List<String> names, int selected, IntConsumer pick) {
    show(anchor, names, selected, pick, false);
  }

  void show(View anchor, List<String> names, int selected, IntConsumer pick, boolean iconRow) {
    hide();
    if (anchor == null || !anchor.isAttachedToWindow() || a.preferences.showing()) {
      a.ui.options("Options", names, selected, pick);
      return;
    }
    a.panels.close();
    int width = a.root.getWidth() - a.root.getPaddingLeft() - a.root.getPaddingRight();
    int height = a.root.getHeight() - a.root.getPaddingTop() - a.root.getPaddingBottom();
    int[] xy = new int[2], org = new int[2];
    anchor.getLocationInWindow(xy);
    a.root.getLocationInWindow(org);
    int left = xy[0] - org[0] - a.root.getPaddingLeft(),
        top = xy[1] - org[1] - a.root.getPaddingTop();
    int mid = left + anchor.getWidth() / 2,
        bot = top + anchor.getHeight(),
        margin = a.dp(9),
        tip = a.dp(8);
    int deep = a.drawer.open ? a.ui.drawerDeep : a.ui.deep;
    if (a.n("popupColor") == 1) deep = a.card;
    if (a.n("popupColor") == 2) deep = 0xff101114;
    if (a.n("popupColor") == 3) deep = a.accent;
    boolean bright = Color.luminance(deep) > .40f;
    int fg = bright ? 0xff101524 : Color.WHITE;
    int radius = a.n("popupRadius");
    float font = a.getResources().getConfiguration().fontScale;
    int w = Math.min(width - 2 * margin, a.dp(Math.min(282, Math.max(218, 223 * font))));
    int row = a.dp(Math.max(52, 32 * font + 19)),
        h =
            Math.min(
                row * names.size() + a.dp(6),
                Math.min(height - margin * 2 - tip, (int) (height * .8f)));
    if (iconRow) {
      w = Math.min(width - 2 * margin, a.dp(52) * names.size() + a.dp(8));
      h = a.dp(56);
    }
    if (w < 1 || h < 1) {
      a.ui.options("Options", names, selected, pick);
      return;
    }
    int x = Math.max(margin, Math.min(width - w - margin, mid - w / 2));
    boolean below =
        height - bot >= h + margin + tip
            || (top < h + margin + tip && top + anchor.getHeight() / 2 < height / 2);
    // Preserve a clear view of the icon when a long list of shortcuts needs to scroll.
    int room = (below ? height - bot : top) - margin - tip;
    if (room >= row * 3) h = Math.min(h, room);
    int y = below ? Math.min(height - margin - h, bot + tip) : Math.max(margin, top - h - tip);
    int px = Math.max(x + a.dp(19), Math.min(x + w - a.dp(19), mid));
    layer = new FrameLayout(a);
    FlowEffects.setBackdropOwner(
        a, "quickMenu", a.n("surfaceMode") == 2 && a.performance != null && a.performance.allowBlur());
    layer.setOnClickListener(v -> hide());
    layer.setFocusableInTouchMode(true);
    behind =
        a.finder.showing()
            ? a.finder.overlay
            : a.folders.showing() ? a.folders.layer : a.drawer.open ? a.drawer.panel : a.desktop;
    prior = behind.getImportantForAccessibility();
    behind.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    FrameLayout menu = new FrameLayout(a);
    FrameLayout.LayoutParams bounds =
        new FrameLayout.LayoutParams(w, h + tip, Gravity.TOP | Gravity.LEFT);
    bounds.leftMargin = x;
    bounds.topMargin = below ? y - tip : y;
    layer.addView(menu, bounds);
    int surfaceOpacity = a.n("surfaceMode") == 0 ? 100 : a.n("surfaceOpacity");
    View caret = new View(a);
    caret.setRotation(45);
    caret.setBackground(a.shape(alpha(deep, surfaceOpacity), 2));
    FrameLayout.LayoutParams point =
        new FrameLayout.LayoutParams(a.dp(13), a.dp(13), Gravity.TOP | Gravity.LEFT);
    point.leftMargin = px - x - a.dp(6.5f);
    point.topMargin = (below ? tip : h) - a.dp(6.5f);
    menu.addView(caret, point);
    ScrollView list = new ScrollView(a);
    list.setBackground(a.shape(alpha(deep, surfaceOpacity), radius));
    list.setClipToOutline(true);
    FrameLayout.LayoutParams size = new FrameLayout.LayoutParams(w, h);
    if (below) size.topMargin = tip;
    menu.addView(list, size);
    menu.setElevation(a.dp(9));
    menu.setOutlineProvider(
        new ViewOutlineProvider() {
          @Override
          public void getOutline(View view, Outline outline) {
            outline.setRoundRect(
                0,
                below ? tip : 0,
                view.getWidth(),
                view.getHeight() - (below ? 0 : tip),
                a.dp(radius));
          }
        });
    list.setVerticalScrollBarEnabled(true);
    LinearLayout body = a.line(!iconRow);
    body.setGravity(Gravity.TOP);
    body.setPadding(iconRow ? a.dp(4) : 0, a.dp(3), iconRow ? a.dp(4) : 0, a.dp(3));
    list.addView(body, F, W);
    for (int i = 0; i < names.size(); i++) {
      int position = i;
      String name = names.get(i);
      LinearLayout option = a.line(false);
      option.setPadding(a.dp(16), 0, a.dp(11), 0);
      option.setBackground(
          new RippleDrawable(
              ColorStateList.valueOf(alpha(fg, 22)),
              new ColorDrawable(i == selected ? alpha(fg, bright ? 12 : 14) : 0),
              a.shape(deep, 0)));
      option.setFocusable(true);
      option.setOnClickListener(
          v -> {
            hide();
            pick.accept(position);
          });
      option.setSelected(i == selected);
      int tint =
          name.equals("Uninstall") || name.equals("Remove") || name.startsWith("Remove from")
              ? (bright ? 0xff8e1417 : 0xffffb1a4)
              : fg;
      if (iconRow) {
        option.setGravity(17);
        option.setPadding(0, 0, 0, 0);
        option.setContentDescription(name);
        option.setTooltipText(name);
        option.addView(a.ui.icon(a.ui.iconFor(name), tint), a.dp(23), a.dp(23));
        body.addView(option, new LinearLayout.LayoutParams(0, a.dp(50), 1));
        continue;
      }
      option.addView(a.ui.icon(a.ui.iconFor(name), tint), a.ui.lp(a.dp(22), a.dp(22), 0, 0, 13, 0));
      TextView label = a.text(name, 14, tint);
      label.setTypeface(Typeface.create("sans-serif-medium", 0));
      label.setMaxLines(2);
      label.setEllipsize(TextUtils.TruncateAt.END);
      a.weight(option, label);
      if (i == selected) option.addView(a.ui.icon(R.drawable.ic_tick, fg), a.dp(19), a.dp(19));
      boolean last = !a.on("dividers") || i == names.size() - 1;
      body.addView(option, F, row - (last ? 0 : 1));
      if (!last) {
        View line = new View(a);
        line.setBackgroundColor(alpha(fg, 15));
        body.addView(line, a.ui.lp(F, 1, 45, 0, 0, 0));
      }
    }
    a.root.addView(layer, F, F);
    layer.requestFocus();
    if (a.ms(155) > 0) {
      menu.setPivotX(px - x);
      menu.setPivotY(below ? 0 : h + tip);
      menu.setScaleX(.88f);
      menu.setScaleY(.82f);
      menu.setAlpha(.25f);
      transition = a.fme.spring(
          0f,
          1f,
          0f,
          a.performance.springStiffness(),
          a.performance.springDamping(),
          value -> {
            menu.setScaleX(.88f + .12f * value);
            menu.setScaleY(.82f + .18f * value);
            menu.setAlpha(.25f + .75f * value);
          },
          () -> {
            transition = null;
            menu.setScaleX(1f);
            menu.setScaleY(1f);
            menu.setAlpha(1f);
          });
    }
  }
}
