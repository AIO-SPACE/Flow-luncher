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

final class Drawer {
  final Home a;
  boolean open;
  LinearLayout panel, body;
  View track, more;
  TextView hint;
  int iconPx;
  View closing;
  FlowMotion.Spring transition;
  float transitionProgress = 1f;
  int savedIndex;
  String savedGroup = "";
  int tint;
  GridView grid;
  ArrayList<String> all = new ArrayList<>(), shown = new ArrayList<>();
  int pos, sort, index;
  String group = "";

  Drawer(Home a) {
    this.a = a;
  }

  void setAccessibility(boolean available) {
    if (open && panel != null)
      panel.setImportantForAccessibility(
          available
              ? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
              : View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
  }

  void hide() {
    close(false);
  }

  void refreshSurface() {
    if (open && panel != null) FlowEffects.panel(a, panel, a.ui.drawer, "drawer", 100);
  }

  void dismiss() {
    close(true);
  }

  private void close(boolean animate) {
    if (closing != null) {
      if (transition != null) transition.cancel();
      transition = null;
      transitionProgress = 1f;
      a.root.removeView(closing);
      closing = null;
      FlowEffects.setBackdropOwner(a, "drawer", false);
      if (!open) a.desktop.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
    }
    if (!open) return;
    open = false;
    a.quick.hide();
    a.systemIcons(a.on("darkText"));
    if (grid != null) pos = grid.getFirstVisiblePosition();
    savedIndex = index;
    savedGroup = group;
    a.desktop.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
    focusTarget(-1);
    View old = panel;
    grid = null;
    int mode = a.n("drawerMotion");
    if (!animate || a.ms(150) == 0 || mode == 3 || old.getVisibility() != View.VISIBLE) {
      if (transition != null) transition.cancel();
      transition = null;
      transitionProgress = 0f;
      a.root.removeView(old);
      FlowEffects.setBackdropOwner(a, "drawer", false);
      return;
    }
    closing = old;
    animatePanel(old, 0f, 150, mode, () -> {
      a.root.removeView(old);
      if (closing == old) closing = null;
      FlowEffects.setBackdropOwner(a, "drawer", false);
    });
  }

  void fit() {
    if (!open || panel == null) return;
    int l = a.root.getPaddingLeft(),
        r = a.root.getPaddingRight(),
        t = a.root.getPaddingTop(),
        b = a.root.getPaddingBottom();
    FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) panel.getLayoutParams();
    if (lp.leftMargin == -l && lp.rightMargin == -r && lp.topMargin == -t && lp.bottomMargin == -b)
      return;
    lp.setMargins(-l, -t, -r, -b);
    panel.setLayoutParams(lp);
    panel.setPadding(l, t, r, a.n("style") == 1 || a.n("drawerSearch") == 1 ? b : 0);
    if (grid != null && a.n("style") != 1 && a.n("drawerSearch") != 1)
      grid.setPadding(
          grid.getPaddingLeft(), grid.getPaddingTop(), grid.getPaddingRight(), b + a.dp(7));
  }

  void show(boolean focus) {
    if (focus) {
      a.finder.show();
      return;
    }
    if (open) return;
    hide();
    open = true;
    sort = a.n("sort");
    group = a.on("remember") && a.state.optJSONObject("groups").has(savedGroup) ? savedGroup : "";
    index = a.on("remember") ? savedIndex : 0;
    tint = a.ui.drawerAccent;
    panel = new DrawerSurface(this);
    a.root.addView(panel, new FrameLayout.LayoutParams(F, F));
    fit();
    a.systemIcons(!a.dark);
    a.desktop.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    panel.requestFocus();
    int motion = a.n("drawerMotion");
    transitionProgress = 0f;
    applyPanelMotion(panel, 0f, motion);
    if (motion < 3 && a.ms(220) > 0) animatePanel(panel, 1f, 220, motion, null);
    else {
      transitionProgress = 1f;
      applyPanelMotion(panel, 1f, motion);
    }
    LinearLayout search = a.line(false);
    search.setBackground(a.shape(a.ui.drawerDeep, 36));
    search.setOnClickListener(v -> a.finder.show());
    search.setOnLongClickListener(
        v -> {
          menu();
          return true;
        });
    ImageView lens = a.ui.icon(R.drawable.ic_find, a.ui.drawerMuted);
    lens.setPadding(a.dp(14), a.dp(8), a.dp(6), a.dp(8));
    if (a.state.optJSONObject("groups").length() > 0) {
      lens.setContentDescription("Choose drawer group");
      lens.setOnClickListener(
          v -> {
            ArrayList<String> names = new ArrayList<>();
            names.add("All");
            a.state.optJSONObject("groups").keys().forEachRemaining(names::add);
            a.quick.show(
                v,
                names,
                group.isEmpty() ? 0 : names.indexOf(group),
                i -> {
                  int sign = i < (group.isEmpty() ? 0 : names.indexOf(group)) ? -1 : 1;
                  group = i == 0 ? "" : names.get(i);
                  index = 0;
                  reload();
                  revealPage(sign);
                });
          });
    }
    search.addView(lens, a.dp(50), F);
    hint = a.text("Search apps", 17, a.ui.drawerMuted);
    hint.setSingleLine();
    hint.setEllipsize(TextUtils.TruncateAt.END);
    hint.setPadding(a.dp(14), 0, 0, 0);
    a.weight(search, hint);
    more = a.ui.tool(R.drawable.ic_overflow, "Drawer options", a.ui.drawerMuted, this::menu);
    search.addView(more, a.dp(44), F);
    LinearLayout.LayoutParams lp = a.ui.lp(F, a.dp(46), 16, 14, 16, 12);
    if (a.n("drawerSearch") == 0) panel.addView(search, lp);
    body = a.line(true);
    body.setGravity(Gravity.TOP);
    a.weight(panel, body);
    if (a.n("drawerSearch") == 1) panel.addView(search, lp);
    reload();
    if (a.on("remember") && grid != null && a.n("style") != 1) grid.setSelection(pos);
    if (a.on("keyboard")) a.finder.show();
  }

  void applyPanelMotion(View target, float value, int mode) {
    float t = Math.max(0f, Math.min(1f, value));
    transitionProgress = t;
    target.setAlpha(t);
    target.setTranslationY(mode == 0 ? (1f - t) * a.height() * .27f : 0f);
    float scale = mode == 2 ? .93f + .07f * t : 1f;
    target.setScaleX(scale);
    target.setScaleY(scale);
  }

  void animatePanel(View target, float destination, int duration, int mode, Runnable end) {
    float from = transition != null && transition.isRunning() ? transition.value() : transitionProgress;
    float velocity = transition != null && transition.isRunning() ? transition.velocity() : 0f;
    if (transition != null) transition.cancel();
    transition = null;
    if (a.ms(duration) == 0 || mode == 3) {
      applyPanelMotion(target, destination, mode);
      if (end != null) end.run();
      return;
    }
    transition = a.fme.spring(
        from,
        destination,
        velocity,
        a.performance.springStiffness(),
        a.performance.springDamping(),
        value -> applyPanelMotion(target, value, mode),
        () -> {
          transition = null;
          applyPanelMotion(target, destination, mode);
          if (end != null) end.run();
        });
  }

  int showCards(LinearLayout container) {
    if (!a.on("dateCard") && !a.on("charge")) return 0;
    LinearLayout l = a.line(false);
    if (a.on("dateCard")) {
      TextClock clock = new TextClock(a);
      clock.setFormat12Hour("EEE, MMM d   ·   h:mm a");
      clock.setFormat24Hour("EEE, MMM d   ·   HH:mm");
      clock.setTextColor(a.ink);
      clock.setGravity(17);
      clock.setMaxLines(1);
      clock.setAutoSizeTextTypeUniformWithConfiguration(10, 15, 1, 2);
      clock.setBackground(a.shape(a.ui.drawerCard, 17));
      a.weight(l, clock);
    }
    if (a.on("charge")) {
      int pct =
          a.getSystemService(BatteryManager.class)
              .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
      if (pct >= 0 && pct <= 100) {
        TextView battery = a.ui.center("Battery  " + pct + "%", 14, a.ui.drawerAccent);
        battery.setBackground(a.shape(a.ui.drawerCard, 17));
        battery.setMaxLines(1);
        battery.setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, 2);
        if (l.getChildCount() == 0) a.weight(l, battery);
        else l.addView(battery, a.ui.lp(a.dp(114), F, 8, 0, 0, 0));
      }
    }
    if (l.getChildCount() == 0) return 0;
    container.addView(l, a.ui.lp(F, a.dp(44), 14, 11, 14, 3));
    return a.dp(58);
  }

  void menu() {
    a.quick.show(
        more,
        Arrays.asList(
            "Alphabetical",
            "Recent",
            "Frequent",
            "New & updated",
            "Drawer groups",
            "Select apps to add",
            "New folder",
            "App drawer settings",
            "Flow settings"),
        sort,
        i -> {
          if (i < 4) {
            if (!a.apply("op", "set", "key", "sort", "value", i)) return;
            sort = i;
            index = 0;
            reload();
          } else if (i == 4) a.panels.groups();
          else if (i == 5)
            a.panels.select(
                "Add to home",
                new ArrayList<>(),
                keys -> a.change("op", "bulk", "keys", new JSONArray(keys), "page", a.page));
          else {
            hide();
            if (i == 6) a.panels.newFolder();
            else if (i == 7) a.panels.section("App drawer");
            else a.panels.settings();
          }
        });
  }

  View tabRow() {
    HorizontalScrollView hsv = new HorizontalScrollView(a);
    hsv.setHorizontalScrollBarEnabled(false);
    LinearLayout row = a.line(false);
    row.setPadding(a.dp(9), 0, a.dp(9), 0);
    List<String> gs = new ArrayList<>();
    gs.add("");
    a.state.optJSONObject("groups").keys().forEachRemaining(gs::add);
    for (String g : gs) {
      TextView chip =
          a.button(
              g.isEmpty() ? "All" : g,
              group.equals(g) ? tint : a.muted,
              () -> {
                group = g;
                index = 0;
                reload();
              });
      chip.setSelected(group.equals(g));
      if (group.equals(g)) chip.setBackground(a.shape(alpha(tint, 17), 10));
      row.addView(chip, W, a.dp(36));
    }
    hsv.addView(row);
    return hsv;
  }

  void revealPage(int sign) {
    if (grid == null || a.ms(170) == 0) return;
    grid.setTranslationX(sign * a.dp(40));
    grid.setAlpha(.45f);
    a.fme.to(grid, 1f, 0f, grid.getTranslationY(), 1f, 1f);
  }

  View anchor(String key) {
    if (grid != null)
      for (int i = 0; i < grid.getChildCount(); i++) {
        View v = grid.getChildAt(i);
        if (key.equals(v.getTag())) return v;
      }
    return more;
  }

  View entry(String k, boolean list) {
    return entry(k, list, null);
  }

  View entry(String k, boolean list, View old) {
    View v = a.art.recycle(k, old, list);
    v.setTag(k);
    if (!list) {
      View icon = ((LinearLayout) v).getChildAt(0);
      icon.getLayoutParams().width = icon.getLayoutParams().height = iconPx;
    }
    v.setOnClickListener(t -> a.openFrom(k, t));
    a.touch.iconHold(v, k, null);
    return v;
  }

  int focusIndex = -1;
  View focusedIcon;
  final Runnable showFocus = this::highlight;

  void highlight() {
    if (!open || grid == null || focusIndex < 0) return;
    View row = grid.getChildAt(focusIndex - grid.getFirstVisiblePosition());
    if (!(row instanceof LinearLayout)) return;
    View icon = ((LinearLayout) row).getChildAt(0);
    if (icon == focusedIcon) return;
    clearFocusIcon();
    focusedIcon = icon;
    float ratio = a.n("style") == 2 ? 1.05f : 1.15f;
    a.fme.scale(icon, ratio, ratio);
  }

  void clearFocusIcon() {
    if (focusedIcon != null) {
      a.fme.scale(focusedIcon, 1f, 1f);
      focusedIcon = null;
    }
  }

  void focusTarget(int index) {
    if (grid == null || (index >= 0 && index == focusIndex)) return;
    grid.removeCallbacks(showFocus);
    focusIndex = index;
    if (index < 0) {
      clearFocusIcon();
      return;
    }
    if (a.ms(225) > 0) grid.postOnAnimation(showFocus);
  }

  void reload() {
    focusTarget(-1);
    if (!open) return;
    body.removeAllViews();
    boolean list = a.n("style") == 2,
        paged = a.n("style") == 1,
        hasTabs = a.state.optJSONObject("groups").length() > 0;
    hint.setText(group.isEmpty() || a.n("tabs") != 2 ? "Search apps" : "Search apps  ·  " + group);
    track = null;
    boolean tabsVisible = hasTabs && a.n("tabs") != 2;
    int width = a.width() - a.root.getPaddingLeft() - a.root.getPaddingRight(),
        height = a.height() - a.root.getPaddingTop() - a.root.getPaddingBottom();
    int label =
        a.touch.dip(
            android.util.TypedValue.applyDimension(
                android.util.TypedValue.COMPLEX_UNIT_SP,
                a.n("textSize"),
                a.getResources().getDisplayMetrics()));
    JSONObject metrics =
        a.call(
            "op",
            "drawerLayout",
            "width",
            a.touch.dip(width),
            "label",
            label,
            "rail",
            a.on("letters") && !paged && sort == 0);
    int columns = metrics.optInt("columns", 5), rowHeight = a.dp(metrics.optInt("row", 100));
    iconPx = a.dp(metrics.optInt("icon", 51));
    if (hasTabs && a.n("tabs") == 0) body.addView(tabRow(), F, a.dp(46));
    int cardH = a.n("cards") == 2 ? showCards(body) : 0;
    boolean recent = a.n("cards") == 2 && a.on("recents");
    boolean predicted = false;
    if ((recent || a.on("predict"))
        && group.isEmpty()
        && sort == 0
        && !list
        && a.height() > a.dp(485)) {
      ArrayList<String> top =
          strings(
              a.call("op", "query", "sort", recent ? 1 : 2, "usedOnly", true, "limit", columns)
                  .optJSONArray("keys"));
      if (!top.isEmpty()) {
        predicted = true;
        LinearLayout l = a.line(false);
        for (String k : top) a.weight(l, entry(k, false));
        while (l.getChildCount() < columns) a.weight(l, new View(a));
        body.addView(l, F, rowHeight);
        View divider = new View(a);
        divider.setBackgroundColor(alpha(a.ink, 12));
        body.addView(divider, F, a.dp(1));
      }
    }
    int available =
        height
            - a.dp(90)
            - cardH
            - (predicted ? rowHeight + a.dp(1) : 0)
            - (tabsVisible ? a.dp(46) : 0)
            - (paged ? a.dp(46) : 0);
    int cap = Math.max(1, available / rowHeight) * columns;
    JSONObject model =
        a.call("op", "drawer", "group", group, "sort", sort, "capacity", cap, "index", index);
    if (!model.has("keys")) return;
    all = strings(model.optJSONArray("keys"));
    int count = model.optInt("pages", 1);
    index = model.optInt("index");
    JSONArray range = model.optJSONArray("range"), rail = model.optJSONArray("rail");
    shown = new ArrayList<>(all.subList(range.optInt(0), range.optInt(1)));
    final ArrayList<String> visible = shown;
    boolean letters = a.on("letters") && rail.length() > 0;
    grid =
        new GridView(a) {
          float startX, startY;

          @Override
          public boolean dispatchTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
              startX = e.getX();
              startY = e.getY();
            }
            if (e.getActionMasked() == MotionEvent.ACTION_UP
                && !a.touch.dragging
                && !a.quick.showing()) {
              float dx = e.getX() - startX, dy = e.getY() - startY;
              boolean horizontal = Math.abs(dx) > a.dp(55) && Math.abs(dx) > Math.abs(dy);
              boolean paging = paged && horizontal;
              boolean switchingTabs = !paged && hasTabs && horizontal;

              if (paging || switchingTabs) {
                MotionEvent stop = MotionEvent.obtain(e);
                stop.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(stop);
                stop.recycle();
                if (paging) {
                  index += dx < 0 ? 1 : -1;
                  reload();
                  revealPage(dx < 0 ? 1 : -1);
                } else if (switchingTabs) {
                  ArrayList<String> tabs = new ArrayList<>();
                  tabs.add("");
                  a.state.optJSONObject("groups").keys().forEachRemaining(tabs::add);
                  int next =
                      Math.max(
                          0, Math.min(tabs.size() - 1, tabs.indexOf(group) + (dx < 0 ? 1 : -1)));
                  group = tabs.get(next);
                  index = 0;
                  reload();
                  revealPage(dx < 0 ? 1 : -1);
                }
                return true;
              }
            }
            return super.dispatchTouchEvent(e);
          }
        };
    grid.setNumColumns(columns);
    grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
    grid.setGravity(17);
    grid.setPadding(
        a.dp(5),
        a.dp(paged || tabsVisible ? 4 : 11),
        a.dp(5),
        a.dp(7) + (paged || a.n("drawerSearch") == 1 ? 0 : a.root.getPaddingBottom()));
    grid.setClipToPadding(paged);
    grid.setOverScrollMode(View.OVER_SCROLL_NEVER);
    grid.setSelector(new ColorDrawable(0));
    grid.setVerticalScrollBarEnabled(false);
    grid.setAdapter(
        new BaseAdapter() {
          public int getCount() {
            return visible.size();
          }

          public Object getItem(int i) {
            return visible.get(i);
          }

          public long getItemId(int i) {
            return i;
          }

          public View getView(int i, View old, ViewGroup parent) {
            View v = entry(visible.get(i), list, old);
            if (v.getLayoutParams() == null)
              v.setLayoutParams(new AbsListView.LayoutParams(F, rowHeight));
            else v.getLayoutParams().height = rowHeight;
            return v;
          }
        });
    if (all.isEmpty()) {
      TextView e = a.text(group.isEmpty() ? "No apps" : "This tab is empty", 16, a.muted);
      e.setGravity(17);
      a.weight(body, e);
    } else if (letters) a.weight(body, indexedGrid(rail, columns, rowHeight));
    else if (!paged && a.on("fast")) a.weight(body, scrollGrid(rail, columns, rowHeight));
    else a.weight(body, grid);
    if (count > 1) {
      LinearLayout bottom = a.line(false);
      a.weight(
          bottom,
          a.button(
              "‹",
              tint,
              () -> {
                index--;
                reload();
              }));
      bottom.addView(a.text((index + 1) + " / " + count, 14, a.muted));
      a.weight(
          bottom,
          a.button(
              "›",
              tint,
              () -> {
                index++;
                reload();
              }));
      body.addView(bottom, F, a.dp(46));
    }
    if (hasTabs && a.n("tabs") == 1) body.addView(tabRow(), F, a.dp(46));
  }

  /**
   * GridView in touch mode can lose the row index passed to setSelectionFromTop. Jump to distant
   * rows, then use the actual first child's offset for exact positioning. GridView caps a single
   * scroll to one viewport.
   */
  final class ScrollTarget implements Runnable {
    final GridView list;
    final int columns, pitch;
    int target;
    boolean scheduled;

    ScrollTarget(int cols, int row) {
      list = grid;
      columns = cols;
      pitch = row;
    }

    int current() {
      if (list.getChildCount() == 0) return 0;
      return list.getFirstVisiblePosition() / columns * pitch
          + list.getPaddingTop()
          - list.getChildAt(0).getTop();
    }

    void move(int px) {
      // Coalesce rail events to a single scroll operation per display frame.
      int rows = (list.getCount() + columns - 1) / columns;
      int limit = rows * pitch + list.getPaddingTop() + list.getPaddingBottom() - list.getHeight();
      target = Math.max(0, Math.min(px, limit));
      if (!scheduled) {
        scheduled = true;
        list.postOnAnimation(this);
      }
    }

    public void run() {
      scheduled = false;
      if (!open || grid != list || !list.isAttachedToWindow() || list.getChildCount() == 0) return;
      if (Math.abs(target - current()) > list.getHeight() * 2) {
        list.setSelection(target / pitch * columns);
        scheduled = true;
        list.postOnAnimation(this);
        return;
      }
      int before = current();
      if (target == before) return;
      list.scrollListBy(target - before);
      int now = current();
      if (now != before && Math.abs(target - now) < Math.abs(target - before) && target != now) {
        scheduled = true;
        list.postOnAnimation(this);
      }
    }
  }

  View indexedGrid(JSONArray rail, int columns, int pitch) {
    ScrollTarget seek = new ScrollTarget(columns, pitch);
    LinkedHashMap<String, Integer> offsets = new LinkedHashMap<>();
    for (int i = 0; i < rail.length(); i++) {
      JSONArray section = rail.optJSONArray(i);
      offsets.put(section.optString(0), section.optInt(1));
    }
    ArrayList<String> labels = new ArrayList<>(offsets.keySet());
    FrameLayout frame = new FrameLayout(a);
    FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(F, F);
    params.rightMargin = a.dp(20);
    frame.addView(grid, params);
    TextView bubble = a.ui.center("", 29, a.ink);
    bubble.setBackground(a.shape(a.ui.drawerCard, 55));
    bubble.setVisibility(View.INVISIBLE);
    bubble.setAlpha(0);
    frame.addView(bubble, new FrameLayout.LayoutParams(a.dp(74), a.dp(74), 17));
    View strip =
        new View(a) {
          Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
          int current = -1;

          protected void onDraw(Canvas c) {
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setColor(tint);
            int step =
                Math.max(
                    1,
                    (int) Math.ceil(labels.size() * a.dp(13) / (double) Math.max(1, getHeight())));
            float h = getHeight() / (float) labels.size();
            paint.setTextSize(a.dp(11));
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            for (int i = 0; i < labels.size(); i += step)
              c.drawText(
                  labels.get(i),
                  getWidth() * .47f,
                  (i + .5f) * h - (paint.descent() + paint.ascent()) * .5f,
                  paint);
          }

          @Override
          public boolean onTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_UP
                || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
              current = -1;
              focusTarget(-1);
              a.fme.to(bubble, 0f, bubble.getTranslationX(), bubble.getTranslationY(), .87f, .87f);
              return true;
            }
            int i =
                Math.min(
                    labels.size() - 1,
                    Math.max(0, (int) (e.getY() * labels.size() / Math.max(1, getHeight()))));
            if (i != current) {
              current = i;
              String letter = labels.get(i);
              bubble.setText(letter);
              bubble.setVisibility(View.VISIBLE);
              a.fme.to(bubble, 1f, bubble.getTranslationX(), bubble.getTranslationY(), 1f, 1f);
              seek.move(offsets.get(letter) / columns * pitch);
              focusTarget(offsets.get(letter));
              a.pulse(TICK);
            }
            return true;
          }
        };
    this.track = strip;
    strip.setContentDescription("Alphabet index");
    FrameLayout.LayoutParams track = new FrameLayout.LayoutParams(a.dp(22), F, Gravity.RIGHT);
    track.setMargins(
        0, a.dp(16), 0, a.dp(16) + (a.n("drawerSearch") == 1 ? 0 : a.root.getPaddingBottom()));
    frame.addView(strip, track);
    return frame;
  }

  View scrollGrid(JSONArray rail, int columns, int pitch) {
    ScrollTarget seek = new ScrollTarget(columns, pitch);
    GridView list = grid;
    FrameLayout frame = new FrameLayout(a);
    frame.addView(list, F, F);
    TextView bubble = a.ui.center("", 26, a.ui.drawerInk);
    bubble.setBackground(a.shape(a.ui.drawerDeep, 32));
    bubble.setVisibility(View.INVISIBLE);
    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(a.dp(60), a.dp(60), Gravity.RIGHT);
    lp.rightMargin = a.dp(24);
    frame.addView(bubble, lp);
    class Thumb extends View {
      final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
      int rows = (list.getCount() + columns - 1) / columns;
      boolean held;

      Thumb() {
        super(a);
        setContentDescription("Fast scroll");
      }

      int extent() {
        return Math.max(
            0, rows * pitch + list.getPaddingTop() + list.getPaddingBottom() - list.getHeight());
      }

      int length() {
        return Math.min(a.dp(38), getHeight() / 3);
      }

      protected void onDraw(Canvas c) {
        if (extent() == 0 || list.getChildCount() == 0) return;
        int offset = seek.current();
        float top =
            Math.min(
                getHeight() - length(),
                Math.max(0, (getHeight() - length()) * (offset / (float) extent())));
        paint.setColor(held ? tint : alpha(tint, 90));
        c.drawRoundRect(
            getWidth() - a.dp(held ? 9 : 6),
            top,
            getWidth() + a.dp(1),
            top + length(),
            a.dp(4),
            a.dp(4),
            paint);
      }

      public boolean onTouchEvent(MotionEvent e) {
        if (extent() == 0) return false;
        int type = e.getActionMasked();
        if (type == MotionEvent.ACTION_CANCEL || type == MotionEvent.ACTION_UP) {
          held = false;
          focusTarget(-1);
          invalidate();
          a.fme.to(bubble, 0f, bubble.getTranslationX(), bubble.getTranslationY(),
              bubble.getScaleX(), bubble.getScaleY(), () -> bubble.setVisibility(INVISIBLE));
          return true;
        }
        held = true;
        float y = Math.max(0, Math.min(getHeight() - length(), e.getY() - length() / 2f));
        int offset = Math.round(y * extent() / Math.max(1f, getHeight() - length())),
            first = offset / pitch * columns;
        seek.move(offset);
        focusTarget(first);
        String label = String.valueOf(1 + first / columns);
        for (int i = 0; i < rail.length(); i++) {
          JSONArray pair = rail.optJSONArray(i);
          if (pair.optInt(1) > first) break;
          label = pair.optString(0);
        }
        if (!label.contentEquals(bubble.getText())) {
          bubble.setText(label);
          a.pulse(TICK);
        }
        bubble.setTranslationY(Math.max(0, Math.min(getHeight() - a.dp(60), y - a.dp(12))));
        a.fme.cancel(bubble);
        bubble.setVisibility(VISIBLE);
        bubble.setAlpha(1);
        invalidate();
        return true;
      }
    }
    Thumb thumb = new Thumb();
    track = thumb;
    FrameLayout.LayoutParams thumbBounds = new FrameLayout.LayoutParams(a.dp(18), F, Gravity.RIGHT);
    thumbBounds.bottomMargin = a.n("drawerSearch") == 1 ? 0 : a.root.getPaddingBottom();
    frame.addView(thumb, thumbBounds);
    list.setOnScrollListener(
        new AbsListView.OnScrollListener() {
          public void onScrollStateChanged(AbsListView l, int s) {}

          public void onScroll(AbsListView l, int start, int count, int total) {
            thumb.invalidate();
          }
        });
    frame.addOnLayoutChangeListener(
        (v, l, t, r, b, ol, ot, or, ob) ->
            thumb.setVisibility(thumb.extent() > 0 ? View.VISIBLE : View.INVISIBLE));
    return frame;
  }
}
