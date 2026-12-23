package dev.flowrust;

import static dev.flowrust.Home.*;

import android.app.*;
import android.appwidget.*;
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
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import org.json.*;

// Workspace overview and widget tray share one overlay. Only the workspace is scaled.
final class Studio {
  final Home a;
  final Ui ui;
  FrameLayout scene, peek;
  LinearLayout sheet;
  EditText search;
  ScrollView list;
  ListView browser;
  ArrayList<Entry> providers;
  volatile int catalogVersion;
  boolean scanning;
  final android.util.LruCache<String, Drawable.ConstantState> previews =
      new android.util.LruCache<>(18);
  final Runnable updateFilter = () -> populate();

  LinearLayout rows;
  boolean open, expanded, work, fromEdit, hasWork, managing, loading;
  LinearLayout tabBar;
  volatile int revision;
  final HashMap<String, Drawable.ConstantState> icons = new HashMap<>();
  final Map<String, ImageView> waitingIcons = new HashMap<>();

  // Catalog order and row measurements don't depend on remote icon resources.
  // At most one view represents a provider per profile. Rebinding a row updates
  // the tag, so a late result cannot paint the wrong app after a fast scroll.
  void providerIcon(Entry e, ImageView dest) {
    String id = e.id();
    if (dest != null) dest.setTag(id);
    if (e.provider == null || icons.containsKey(id) || io.isShutdown()) return;
    boolean active = waitingIcons.containsKey(id);
    if (!active || dest != null) waitingIcons.put(id, dest);
    if (active) return;
    int version = catalogVersion;
    io.execute(
        () -> {
          if (version != catalogVersion) return;
          Drawable.ConstantState value = null;
          try {
            Drawable icon = e.provider.loadIcon(a, 0);
            if (icon != null) value = icon.getConstantState();
          } catch (RuntimeException ignored) {
          }
          final Drawable.ConstantState result = value;
          a.main.post(
              () -> {
                if (version != catalogVersion || !a.ready) return;
                ImageView v = waitingIcons.remove(id);
                icons.put(id, result);
                if (v != null && id.equals(v.getTag()) && result != null)
                  v.setImageDrawable(result.newDrawable(a.getResources()));
              });
        });
  }

  void manage() {
    show(true, 0);
    managing = true;
    search.setHint("Search home widgets");
    opened = "";
    renderTabs(tabBar);
    populate();
  }

  void forApp(String app) {
    a.finder.hide();
    show(true, 0);
    opened = app;
    search.setText(app);
    search.setSelection(app.length());
  }

  ArrayList<JSONObject> placed() {
    ArrayList<JSONObject> result = new ArrayList<>();
    JSONArray items = a.state.optJSONArray("items");
    for (int i = 0; i < items.length(); i++) {
      JSONObject it = items.optJSONObject(i);
      if (Widgets.isWidget(it)) result.add(it);
    }
    result.sort(
        Comparator.comparingInt(
            it -> it.optInt("page") * 10000 + it.optInt("y") * 100 + it.optInt("x")));
    return result;
  }

  void focus(JSONObject item, boolean resize) {
    int id = item.optInt("id");
    hide();
    a.page = item.optInt("page");
    a.render();
    Home.Cells target = a.grid;
    target.post(
        () -> {
          if (a.grid != target || !a.ready) return;
          if (resize) a.beginResize(id);
          else a.panels.item(item);
        });
  }

  void homeWidgets() {
    int last = -1;
    for (JSONObject it : placed()) {
      String name = it.optString("title");
      if (name.isEmpty()) name = it.optString("key").replace("!", "");
      if (!(name + " " + it.optString("provider")).toLowerCase(Locale.ROOT).contains(filter))
        continue;
      int page = it.optInt("page");
      if (page != last) {
        rows.addView(a.text("Page " + (page + 1), 14, a.accent), ui.lp(F, a.dp(42), 10, 3, 0, 2));
        last = page;
      }
      LinearLayout bar = a.line(false);
      bar.setBackground(a.shape(a.card, 16));
      boolean pending =
          it.optString("key").equals("!pending")
              || (it.optString("key").startsWith("!widget:") && a.widgets.info(it) == null);
      ImageView icon = ui.icon(R.drawable.ic_widget, a.accent);
      AppWidgetProviderInfo info = a.widgets.info(it);
      if (info != null)
        try {
          Drawable art = info.loadIcon(a, 0);
          if (art != null) {
            icon.setImageTintList(null);
            icon.setImageDrawable(art);
          }
        } catch (RuntimeException ignored) {
        }
      bar.addView(icon, ui.lp(a.dp(34), a.dp(34), 14, 0, 14, 0));
      LinearLayout copy = a.line(true);
      TextView nameView = a.text(name, 16, a.ink);
      nameView.setMaxLines(1);
      nameView.setEllipsize(TextUtils.TruncateAt.END);
      copy.addView(nameView, F, W);
      copy.addView(
          a.text(
              pending
                  ? "Tap to reconnect"
                  : it.optInt("w") + " × " + it.optInt("h") + "  ·  Options",
              13,
              a.muted));
      a.weight(bar, copy);
      if (!a.on("locked"))
        bar.addView(
            ui.tool(R.drawable.ic_resize, "Resize " + name, a.accent, () -> focus(it, true)),
            ui.lp(a.dp(48), a.dp(48), 5, 0, 6, 0));
      bar.setForeground(
          new RippleDrawable(
              ColorStateList.valueOf(alpha(a.accent, 18)), null, a.shape(Color.WHITE, 16)));
      bar.setOnClickListener(
          v -> {
            if (pending && !a.on("locked")) {
              hide();
              a.widgets.pick(it.optInt("id"));
            } else focus(it, false);
          });
      rows.addView(bar, ui.lp(F, a.dp(78), 0, 0, 0, 5));
    }
    if (last < 0) {
      rows.addView(
          ui.center(
              filter.isEmpty() ? "No widgets on your home pages" : "No matching widgets",
              16,
              a.muted),
          F,
          a.dp(84));
      rows.addView(
          a.button(
              "Browse widgets",
              a.accent,
              () -> {
                managing = work = false;
                search.setText("");
                renderTabs(tabBar);
                populate();
              }),
          F,
          a.dp(46));
    }
  }

  volatile long generation;
  int reconnect;
  String opened = "", filter = "";
  Entry carried;
  JSONArray catalog;
  ArrayList<Entry> entries;
  final ExecutorService io = Executors.newSingleThreadExecutor();

  Studio(Home a) {
    this.a = a;
    ui = a.ui;
  }

  static class Entry {
    String app, name, pkg, key;
    long serial;
    boolean work, shortcut;
    int w, h;
    AppWidgetProviderInfo provider;

    Entry(String name, String key, int w, int h, boolean shortcut) {
      this.name = name;
      this.key = key;
      app = "Flow Launcher";
      pkg = SELF;
      this.w = w;
      this.h = h;
      this.shortcut = shortcut;
    }

    String id() {
      return work ? serial + "@" + pkg : pkg;
    }

    JSONObject item() {
      return obj(
          "app",
          app,
          "profile",
          serial,
          "name",
          name,
          "package",
          pkg,
          "work",
          work,
          "shortcut",
          shortcut);
    }
  }

  void destroy() {
    generation++;
    catalogVersion++;
    a.main.removeCallbacks(updateFilter);
    io.shutdownNow();
  }

  void hide() {
    if (!open) return;
    open = false;
    generation++;
    revision++;
    tabBar = null;
    browser = null;
    a.main.removeCallbacks(updateFilter);
    a.keyboard(scene, false);
    a.root.removeView(scene);
    FlowEffects.setBackdropOwner(a, "studio", false);
    a.fme.cancel(a.desktop);
    a.desktop.setScaleX(1);
    a.desktop.setScaleY(1);
    a.desktop.setTranslationY(0);
    for (int i = 0; i < a.desktop.getChildCount(); i++) a.desktop.getChildAt(i).setAlpha(1);
    a.desktop.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
    a.root.setBackgroundColor(alpha(Color.BLACK, a.n("dim")));
    entries = null;
    catalog = null;
    sheet = null;
    peek = null;
    list = null;
    rows = null;
    scene = null;
    search = null;
  }

  void back() {
    if (expanded && fromEdit) fold();
    else hide();
  }

  void show(boolean full, int id) {
    if (open) hide();
    a.panels.close();
    a.drawer.hide();
    reconnect = id;
    open = true;
    fromEdit = !full;
    expanded = full;
    hasWork = work = managing = false;
    filter = opened = "";
    entries = new ArrayList<>();
    catalog = new JSONArray();
    scene = new FrameLayout(a);
    FlowEffects.setBackdropOwner(a, "studio", FlowEffects.blurRequested(a));
    scene.setClickable(true);
    scene.setFocusableInTouchMode(true);
    scene.setOnClickListener(v -> hide());
    FrameLayout.LayoutParams fullArea = new FrameLayout.LayoutParams(F, F);
    fullArea.bottomMargin = -a.root.getPaddingBottom();
    a.root.addView(scene, fullArea);
    scene.requestFocus();
    a.desktop.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    a.root.setBackgroundColor(alpha(Color.BLACK, full ? 50 : Math.max(22, a.n("dim"))));
    if (!full) a.pulse(HOLD);
    if (!full) overview();
    sheet = a.line(true);
    sheet.setGravity(Gravity.TOP);
    sheet.setBackground(ui.corners(FlowEffects.surfaceColor(a, a.bg), 28, 0));
    sheet.setClickable(true);
    sheet.setFocusableInTouchMode(true);
    scene.addView(sheet, new FrameLayout.LayoutParams(F, F, Gravity.BOTTOM));
    if (full) expand();
    else sheet.setVisibility(View.GONE);
  }

  void layoutTools() {
    ui.options(
        "Layout",
        Arrays.asList(
            "Home grid & icons", "Desktop pages", "Set as default page", "Add apps", "New folder"),
        -1,
        i -> {
          if (i == 0) a.panels.section("Home screen");
          if (i == 1) a.panels.pages();
          if (i == 2 && a.apply("op", "default", "page", a.page)) {
            a.say("Default page set");
            a.render();
          }
          if (i == 3)
            a.panels.select(
                "Add apps",
                new ArrayList<>(),
                keys -> a.change("op", "bulk", "keys", new JSONArray(keys), "page", a.page));
          if (i == 4) a.folders.create();
        });
  }

  void tool(int index) {
    a.pulse(TICK);
    if (index == 0) {
      expand();
      return;
    }
    hide();
    if (index == 1)
      ui.options(
          "Wallpapers & style",
          Arrays.asList("Wallpaper", "Style", "Look & feel"),
          -1,
          i -> {
            if (i == 0) a.action("!wallpaper");
            else a.panels.section(i == 1 ? "Style" : "Look & feel");
          });
    else if (index == 2) layoutTools();
    else a.panels.settings();
  }

  void overview() {
    a.motion.finish();
    int available = Math.max(1, a.height() - a.root.getPaddingTop() - a.root.getPaddingBottom());
    boolean small = available < a.dp(530);
    int tools = a.dp(small ? 69 : 91), top = a.dp(small ? 37 : 58);
    int footer = tools + a.dp(small ? 37 : 62);
    float scale =
        Math.max(
            .28f,
            Math.min(.91f, (available - top - footer) / (float) Math.max(1, a.grid.getHeight())));
    a.desktop.setPivotX(a.desktop.getWidth() * .5f);
    a.desktop.setPivotY(0);
    for (int i = 0; i < a.desktop.getChildCount(); i++) {
      View v = a.desktop.getChildAt(i);
      if (v != a.pageSlot) v.setAlpha(0);
    }
    a.fme.to(a.desktop, a.desktop.getAlpha(), a.desktop.getTranslationX(),
        top - scale * a.pageSlot.getTop(), scale, scale);
    peek = new FrameLayout(a);
    FrameLayout.LayoutParams safe = new FrameLayout.LayoutParams(F, F);
    safe.bottomMargin = a.root.getPaddingBottom();
    scene.addView(peek, safe);
    peek.setOnClickListener(v -> hide());
    peek.setOnTouchListener(
        new View.OnTouchListener() {
          float x, y;

          public boolean onTouch(View v, MotionEvent e) {
            if (e.getActionMasked() == 0) {
              x = e.getX();
              y = e.getY();
            }
            if (e.getActionMasked() == 1) {
              float dx = e.getX() - x, dy = e.getY() - y;
              if (Math.abs(dx) > a.dp(54) && Math.abs(dx) > Math.abs(dy)) {
                hide();
                a.step(dx < 0 ? 1 : -1, false);
                a.motion.finish();
                a.root.post(
                    () -> {
                      if (a.ready && !open && !a.preferences.showing()) show(false, 0);
                    });
                return true;
              }
              if (dy < -a.dp(50)) {
                expand();
                return true;
              }
            }
            return false;
          }
        });
    if (!a.on("locked"))
      for (int i = 0; i < a.grid.getChildCount(); i++) {
        View child = a.grid.getChildAt(i);
        if (!(child instanceof WidgetFrame)) continue;
        JSONObject it = a.grid.specs.get(i);
        int left =
            Math.round(
                a.desktop.getWidth() * (1 - scale) * .5f
                    + (a.pageSlot.getLeft() + a.grid.getLeft() + child.getLeft()) * scale);
        int y = top + Math.round((a.grid.getTop() + child.getTop()) * scale);
        int w = Math.round(child.getWidth() * scale), h = Math.round(child.getHeight() * scale);
        View panel = new View(a);
        panel.setBackground(a.shape(0x2cffffff, 20));
        panel.setContentDescription("Edit widget");
        panel.setOnClickListener(
            v -> {
              hide();
              a.beginResize(it.optInt("id"));
            });
        FrameLayout.LayoutParams frame =
            new FrameLayout.LayoutParams(
                Math.max(1, w - a.dp(3)), Math.max(1, h - a.dp(3)), Gravity.TOP | Gravity.LEFT);
        frame.leftMargin = left + a.dp(1.5f);
        frame.topMargin = y + a.dp(1.5f);
        peek.addView(panel, frame);
        FrameLayout remove = new FrameLayout(a);
        TextView badge = ui.center("−", 17, 0xff42454b);
        badge.setIncludeFontPadding(false);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setBackground(a.shape(0xf7ffffff, 20));
        remove.addView(badge, new FrameLayout.LayoutParams(a.dp(20), a.dp(20), 17));
        remove.setContentDescription("Remove widget");
        remove.setOnClickListener(
            v -> {
              a.pulse(ACCEPT);
              hide();
              a.panels.remove(it);
              a.root.post(
                  () -> {
                    if (a.ready && !open) show(false, 0);
                  });
            });
        FrameLayout.LayoutParams hit =
            new FrameLayout.LayoutParams(a.dp(40), a.dp(40), Gravity.TOP | Gravity.LEFT);
        hit.leftMargin = left + w - a.dp(26);
        hit.topMargin = y - a.dp(14);
        peek.addView(remove, hit);
      }
    TextView done = ui.center("Done", 13, Color.WHITE);
    done.setTypeface(Typeface.DEFAULT_BOLD);
    done.setBackground(a.shape(0x55ffffff, 30));
    done.setOnClickListener(
        v -> {
          a.pulse(ACCEPT);
          hide();
        });
    FrameLayout.LayoutParams dp =
        new FrameLayout.LayoutParams(a.dp(76), a.dp(32), Gravity.TOP | Gravity.RIGHT);
    dp.rightMargin = a.dp(22);
    dp.topMargin = a.dp(small ? 1 : 8);
    peek.addView(done, dp);
    LinearLayout dots = a.line(false);
    dots.setGravity(17);
    dots.setPadding(a.dp(13), 0, a.dp(13), 0);
    dots.setBackground(a.shape(0x38ffffff, 30));
    dots.setOnClickListener(
        v -> {
          hide();
          a.panels.pages();
        });
    dots.setContentDescription("Desktop pages. Page " + (a.page + 1) + " of " + a.pages());
    if (a.pages() > 8) dots.addView(ui.center((a.page + 1) + " / " + a.pages(), 13, Color.WHITE));
    else
      for (int i = 0; i < a.pages(); i++) {
        View dot = new View(a);
        dot.setBackground(a.shape(i == a.page ? Color.WHITE : 0x66ffffff, 9));
        dots.addView(dot, ui.lp(a.dp(6), a.dp(6), 3, 0, 3, 0));
      }
    FrameLayout.LayoutParams marker =
        new FrameLayout.LayoutParams(
            W, a.dp(small ? 23 : 29), Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
    marker.bottomMargin = tools + a.dp(small ? 5 : 21);
    peek.addView(dots, marker);
    LinearLayout actions = a.line(false);
    actions.setGravity(Gravity.CENTER);
    actions.setPadding(a.dp(11), 0, a.dp(11), 0);
    String[] labels = {"Widgets", "Wallpapers & style", "Layout", "Home screen settings"};
    int[] res = {
      R.drawable.ic_overview_widgets,
      R.drawable.ic_overview_style,
      R.drawable.ic_overview_layout,
      R.drawable.ic_overview_settings
    };
    for (int i = 0; i < 4; i++) {
      int j = i;
      LinearLayout b = a.line(true);
      b.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
      b.setContentDescription(labels[i]);
      int size = small ? 37 : 46;
      ImageView icon = ui.icon(res[i], Color.WHITE);
      int pad = a.dp(small ? 8 : 11);
      icon.setPadding(pad, pad, pad, pad);
      GradientDrawable glass =
          new GradientDrawable(
              GradientDrawable.Orientation.TL_BR, new int[] {0x58ffffff, 0x2affffff});
      glass.setShape(GradientDrawable.OVAL);
      glass.setStroke(Math.max(1, a.dp(.55f)), 0x15ffffff);
      icon.setBackground(glass);
      b.addView(icon, a.dp(size), a.dp(size));
      TextView text = ui.center(labels[i], 12, Color.WHITE);
      text.setTypeface(Typeface.create("sans-serif-medium", 0));
      text.setShadowLayer(a.dp(3), 0, 1, 0xaa000000);
      text.setMaxLines(2);
      text.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
      text.setAutoSizeTextTypeUniformWithConfiguration(9, 12, 1, 2);
      b.addView(text, ui.lp(F, a.dp(small ? 27 : 34), 1, 4, 1, 0));
      a.weight(actions, b);
      ui.ripple(b, 20);
      b.setOnClickListener(v -> tool(j));
    }
    FrameLayout.LayoutParams bottom = new FrameLayout.LayoutParams(F, tools, Gravity.BOTTOM);
    bottom.bottomMargin = a.dp(small ? 0 : 4);
    peek.addView(actions, bottom);
    peek.setAlpha(0);
    a.fme.to(peek, 1f, peek.getTranslationX(), peek.getTranslationY(), 1f, 1f);
  }

  void openSheet() {
    sheet.setVisibility(View.VISIBLE);
    sheet.removeAllViews();
    if (peek != null) peek.setVisibility(View.INVISIBLE);
    sheet.setTranslationY(a.dp(68));
    a.fme.to(sheet, sheet.getAlpha(), sheet.getTranslationX(), 0f, sheet.getScaleX(), sheet.getScaleY());
    View handle = ui.handle();
    handle.setContentDescription("Close widgets");
    handle.setOnClickListener(v -> back());
    sheet.addView(handle, F, a.dp(32));
  }

  void swipe(View view) {
    view.setOnTouchListener(
        new View.OnTouchListener() {
          float y;

          public boolean onTouch(View v, MotionEvent e) {
            if (e.getAction() == 0) y = e.getRawY();
            if (e.getAction() == 1) {
              float dy = e.getRawY() - y;
              if (dy > a.dp(28)) {
                back();
                return true;
              }
              if (dy < -a.dp(25) && !expanded) {
                expand();
                return true;
              }
            }
            return false;
          }
        });
  }

  void fold() {
    a.keyboard(search, false);
    expanded = false;
    generation++;
    a.root.setBackgroundColor(alpha(Color.BLACK, Math.max(22, a.n("dim"))));
    a.fme.cancel(sheet);
    sheet.setVisibility(View.GONE);
    sheet.removeAllViews();
    peek.setVisibility(View.VISIBLE);
    peek.setAlpha(1);
    a.main.removeCallbacks(updateFilter);
    browser = null;
    rows = null;
    list = null;
    search = null;
    opened = "";
  }

  LinearLayout header(
      String title, String sub, Drawable icon, boolean active, int top, int bottom) {
    LinearLayout b = a.line(false);
    b.setMinimumHeight(a.dp(86));
    b.setPadding(0, a.dp(12), 0, a.dp(12));
    b.setBackground(ui.corners(a.card, top, bottom));
    ImageView image = new ImageView(a);
    image.setImageDrawable(icon);
    b.addView(image, ui.lp(a.dp(42), a.dp(42), 20, 0, 17, 0));
    LinearLayout copy = a.line(true);
    TextView name = a.text(title, 16, a.ink);
    name.setMaxLines(1);
    name.setEllipsize(TextUtils.TruncateAt.END);
    copy.addView(name, F, W);
    copy.addView(a.text(sub, 14, alpha(a.muted, 80)), F, W);
    b.addView(copy, new LinearLayout.LayoutParams(0, W, 1));
    ImageView more = ui.icon(R.drawable.ic_expand_more, a.muted);
    more.setRotation(active ? 180 : 0);
    b.addView(more, ui.lp(a.dp(23), a.dp(23), 10, 0, 16, 0));
    b.setForeground(
        new RippleDrawable(
            ColorStateList.valueOf(alpha(a.accent, 17)), null, a.shape(Color.WHITE, 18)));
    return b;
  }

  void expand() {
    expanded = true;
    openSheet();
    filter = "";
    work = managing = false;
    loading = true;
    generation++;
    entries = new ArrayList<>();
    catalog = new JSONArray();
    a.root.setBackgroundColor(alpha(Color.BLACK, 50));
    sheet.requestFocus();
    search =
        ui.search(
            sheet,
            reconnect == 0 ? "Search Widgets" : "Reconnect widget",
            a.card,
            q -> {
              filter = q;
              a.main.removeCallbacks(updateFilter);
              a.main.postDelayed(updateFilter, 48);
            });
    swipe(sheet.getChildAt(0));
    LinearLayout tabs = tabBar = a.line(false);
    tabs.setGravity(17);
    renderTabs(tabs);
    sheet.addView(tabs, ui.lp(F, a.dp(41), 28, 10, 28, 13));
    list = new ScrollView(a);
    list.setFillViewport(true);
    list.setClipToPadding(false);
    list.setPadding(a.dp(16), a.dp(4), a.dp(16), a.dp(14) + a.root.getPaddingBottom());
    rows = a.line(true);
    rows.setGravity(Gravity.TOP);
    list.addView(rows, F, W);
    list.setVerticalScrollBarEnabled(false);
    FrameLayout container = new FrameLayout(a);
    container.addView(list, F, F);
    browser = new ListView(a);
    browser.setBackgroundColor(0);
    browser.setSelector(new ColorDrawable(0));
    browser.setDivider(new ColorDrawable(0));
    browser.setDividerHeight(a.dp(2));
    browser.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
    browser.setClipToPadding(false);
    browser.setPadding(a.dp(16), a.dp(4), a.dp(16), a.dp(14) + a.root.getPaddingBottom());
    browser.setVerticalScrollBarEnabled(true);
    if (Build.VERSION.SDK_INT >= 29)
      browser.setVerticalScrollbarThumbDrawable(a.shape(a.accent, 9));
    browser.setSmoothScrollbarEnabled(true);
    browser.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
    container.addView(browser, F, F);
    a.weight(sheet, container);
    sheet.setOnClickListener(v -> {});
    if (reconnect == 0) {
      String[] labels = {
        "Clock", "Date", "Battery", "Search bar", "Launcher action", "App drawer", "Flow settings"
      };
      String[] keys = {"!clock", "!date", "!battery", "!bar", "!pick", "!drawer", "!settings"};
      for (int j = 0; j < keys.length; j++)
        add(
            new Entry(
                labels[j],
                keys[j],
                Math.min(a.n("cols"), new int[] {3, 3, 2, 5, 1, 1, 1}[j]),
                1,
                j >= 4));
    }
    if (reconnect > 0) {
      JSONObject old = a.item(reconnect);
      if (old != null && !old.optString("provider").isEmpty()) {
        opened = pkg(old.optString("provider"));
        search.setText(opened);
        search.setSelection(opened.length());
      }
    }
    if (providers != null) attachProviders();
    else {
      populate();
      warm();
    }
  }

  void invalidateCatalog() {
    catalogVersion++;
    providers = null;
    scanning = false;
    icons.clear();
    waitingIcons.clear();
    previews.evictAll();
    if (!a.ready) return;
    if (open && expanded) {
      loading = true;
      int local = reconnect > 0 ? 0 : 7;
      while (entries.size() > local) entries.remove(entries.size() - 1);
      catalog = new JSONArray();
      for (Entry entry : entries) catalog.put(entry.item());
      populate();
    }
    // Provider discovery is lazy: the next explicit widget-catalog opening invokes warm().
    if (expanded && open) warm();
  }

  // Reuse package metadata across openings. The worker only publishes a
  // complete snapshot after checking that the installed providers still match.
  void warm() {
    if (!a.ready || scanning || providers != null || io.isShutdown()) return;
    scanning = true;
    final int version = catalogVersion;
    io.execute(
        () -> {
          android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
          ArrayList<Entry> found = new ArrayList<>();
          HashMap<String, String> names = new HashMap<>();

          UserHandle self = android.os.Process.myUserHandle();
          UserManager users = a.getSystemService(UserManager.class);
          try {
            for (UserHandle user : users.getUserProfiles()) {
              try {
                long serial = users.getSerialNumberForUser(user);
                for (AppWidgetProviderInfo p : a.widgets.wm.getInstalledProvidersForProfile(user)) {
                  if (version != catalogVersion) return;
                  if ((p.widgetCategory & AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN) == 0)
                    continue;
                  if (Build.VERSION.SDK_INT >= 28
                      && (p.widgetFeatures & AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER)
                          != 0) continue;
                  try {
                    Entry e = new Entry(String.valueOf(p.loadLabel(a.pm)), "!pending", 1, 1, false);
                    e.provider = p;
                    e.work = !self.equals(user);
                    e.serial = serial;
                    e.pkg = p.provider.getPackageName();
                    String tag = e.id();
                    if (!names.containsKey(tag)) {
                      String label = e.name;
                      try {
                        label = a.pm.getApplicationInfo(e.pkg, 0).loadLabel(a.pm).toString();
                      } catch (Exception ignored) {
                      }
                      names.put(tag, label);
                    }
                    e.app = names.get(tag);
                    found.add(e);
                  } catch (RuntimeException ignored) {
                  }
                }
              } catch (RuntimeException ignored) {
              }
            }
          } catch (RuntimeException ignored) {
          }
          a.main.post(
              () -> {
                if (version != catalogVersion || !a.ready) return;
                providers = found;
                scanning = false;
                attachProviders();
                if (!open || !expanded) {
                  int count = 0;
                  for (Entry e : found) {
                    if (e.work || waitingIcons.containsKey(e.id())) continue;
                    providerIcon(e, null);
                    if (++count >= 10) break;
                  }
                }
              });
        });
  }

  void attachProviders() {
    if (!open || !expanded || !loading || providers == null) return;
    loading = false;
    hasWork = false;
    for (Entry t : providers) {
      int[] spans = a.widgets.span(t.provider);
      t.w = spans[0];
      t.h = spans[1];
      hasWork |= t.work;
      add(t);
      if (reconnect > 0 && t.pkg.equals(opened) && t.work) {
        work = true;
        opened = t.id();
      }
    }
    renderTabs(tabBar);
    populate();
  }

  void renderTabs(LinearLayout bar) {
    bar.removeAllViews();
    int count = placed().size();
    bar.setVisibility(reconnect == 0 || hasWork ? View.VISIBLE : View.GONE);
    int size = (hasWork ? 2 : 1) + (reconnect == 0 ? 1 : 0);
    for (int i = 0; i < size; i++) {
      boolean job = hasWork && i == 1,
          home = i > 0 && !job,
          chosen = home ? managing : !managing && job == work;
      String title =
          home ? "On home (" + count + ")" : job ? "Work" : hasWork ? "Personal" : "Browse";
      TextView tab =
          a.button(
              title,
              chosen ? a.ink : a.muted,
              () -> {
                work = job;
                managing = home;
                opened = "";
                search.setHint(home ? "Search home widgets" : "Search widgets");
                search.setText("");
                renderTabs(bar);
                populate();
                if (list != null) list.scrollTo(0, 0);
              });
      tab.setSelected(chosen);
      tab.setPadding(a.dp(4), 0, a.dp(4), 0);
      tab.setMaxLines(1);
      tab.setAutoSizeTextTypeUniformWithConfiguration(10, 15, 1, 2);
      tab.setBackground(a.shape(chosen ? ui.selection : a.card, 17));
      LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, F, 1);
      p.setMargins(a.dp(2), 0, a.dp(2), 0);
      bar.addView(tab, p);
    }
  }

  void add(Entry e) {
    entries.add(e);
    catalog.put(e.item());
  }

  void populate() {
    if (rows == null || !open || !expanded || catalog == null) return;
    a.main.removeCallbacks(updateFilter);

    list.setVisibility(managing ? View.VISIBLE : View.GONE);
    browser.setVisibility(managing ? View.GONE : View.VISIBLE);
    revision++;
    rows.removeAllViews();
    if (managing) {
      homeWidgets();
      return;
    }
    JSONArray groups =
        a.call("op", "widgetList", "items", catalog, "work", work, "q", filter)
            .optJSONArray("groups");
    if (groups == null) return;
    if (groups.length() == 0) {
      browser.setVisibility(View.GONE);
      list.setVisibility(View.VISIBLE);
      rows.addView(
          ui.center(
              loading
                  ? "Loading widgets…"
                  : reconnect > 0 && !filter.isEmpty()
                      ? "No match. Clear search to choose another widget."
                      : "No matching widgets",
              16,
              a.muted),
          F,
          a.dp(82));
      return;
    }
    // Only inflate visible rows. Retain the tapped header when its preview opens.
    final String openId = opened;
    final boolean autoOpen = !filter.isEmpty() && groups.length() == 1 && openId.isEmpty();
    final ArrayList<Entry> snapshot = new ArrayList<>(entries);
    int chosen = -1;
    for (int j = 0; j < groups.length(); j++)
      if (openId.equals(snapshot.get(groups.optJSONArray(j).optInt(0)).id())) chosen = j;
    browser.setAdapter(
        new BaseAdapter() {
          public int getCount() {
            return groups.length();
          }

          public Object getItem(int j) {
            return groups.optJSONArray(j);
          }

          public long getItemId(int j) {
            return j;
          }

          public boolean areAllItemsEnabled() {
            return false;
          }

          public boolean isEnabled(int i) {
            return false;
          }

          public View getView(int j, View old, ViewGroup parent) {
            LinearLayout holder = old instanceof LinearLayout ? (LinearLayout) old : a.line(true);
            holder.setGravity(Gravity.TOP);
            LinearLayout reusable =
                holder.getChildCount() > 0 ? (LinearLayout) holder.getChildAt(0) : null;
            if (holder.getChildCount() > 1) holder.removeViewAt(1);
            ArrayList<Entry> entries = snapshot;
            JSONArray ids = groups.optJSONArray(j);
            Entry first = entries.get(ids.optInt(0));
            int shortcuts = 0;
            for (int i = 0; i < ids.length(); i++)
              if (entries.get(ids.optInt(i)).shortcut) shortcuts++;
            int widgets = ids.length() - shortcuts;
            String desc = widgets > 0 ? widgets + (widgets == 1 ? " widget" : " widgets") : "";
            if (shortcuts > 0)
              desc +=
                  (widgets > 0 ? ", " : "")
                      + shortcuts
                      + (shortcuts == 1 ? " shortcut" : " shortcuts");
            Drawable.ConstantState cached = icons.get(first.id());
            Drawable icon =
                cached != null
                    ? cached.newDrawable(a.getResources())
                    : a.getDrawable(
                        first.provider == null ? R.drawable.ic_flow : R.drawable.ic_widget);
            boolean active = openId.equals(first.id()) || autoOpen;
            int end = j == groups.length() - 1 ? 28 : 4;
            LinearLayout b = reusable;
            if (b == null) {
              b = header(first.app, desc, icon, active, j == 0 ? 28 : 4, active ? 4 : end);
              holder.addView(b, F, W);
            } else {
              b.setBackground(ui.corners(a.card, j == 0 ? 28 : 4, active ? 4 : end));
              ((ImageView) b.getChildAt(0)).setImageDrawable(icon);
              ViewGroup copy = (ViewGroup) b.getChildAt(1);
              ((TextView) copy.getChildAt(0)).setText(first.app);
              ((TextView) copy.getChildAt(1)).setText(desc);
              b.getChildAt(2).setRotation(active ? 180 : 0);
            }
            providerIcon(first, (ImageView) b.getChildAt(0));
            b.setOnClickListener(
                v -> {
                  int firstVisible = browser.getFirstVisiblePosition();
                  int top =
                      browser.getChildCount() == 0
                          ? 0
                          : browser.getChildAt(0).getTop() - browser.getPaddingTop();
                  opened = active ? (filter.isEmpty() ? "" : "#closed") : first.id();
                  a.pulse(TICK);
                  populate();
                  if (active && browser != null) browser.setSelectionFromTop(firstVisible, top);
                });

            if (active) {
              LinearLayout choices = a.line(true);
              choices.setBackground(ui.corners(alpha(a.card, 82), 4, end));
              choices.setPadding(a.dp(5), a.dp(6), a.dp(5), a.dp(6));
              int across =
                  Math.min(ids.length(), Math.max(1, Math.min(4, a.touch.dip(a.width()) / 158)));
              for (int i = 0; i < ids.length(); i += across) {
                LinearLayout band = a.line(false);
                for (int z = 0; z < across; z++)
                  a.weight(
                      band,
                      i + z < ids.length() ? choice(entries.get(ids.optInt(i + z))) : new View(a));
                choices.addView(band, F, a.dp(165));
              }
              holder.addView(choices, ui.lp(F, W, 0, 2, 0, 0));
            }
            return holder;
          }
        });
    if (chosen >= 0) browser.setSelection(chosen);
  }

  View choice(Entry e) {
    LinearLayout cell = a.line(true);
    cell.setGravity(Gravity.CENTER);
    cell.setPadding(a.dp(5), a.dp(5), a.dp(5), a.dp(5));
    ui.ripple(cell, 16);
    FrameLayout preview = new FrameLayout(a);
    preview.setBackground(a.shape(alpha(a.ink, 6), 15));
    ImageView img = ui.icon(e.shortcut ? R.drawable.ic_pin : R.drawable.ic_widget, a.muted);
    img.setScaleType(ImageView.ScaleType.FIT_CENTER);
    img.setPadding(a.dp(13), a.dp(9), a.dp(13), a.dp(9));
    preview.addView(img, F, F);
    cell.addView(preview, F, a.dp(96));
    if (e.provider != null) {
      String previewKey = e.id() + "/" + e.provider.provider.flattenToString();
      Drawable.ConstantState ready = previews.get(previewKey);
      if (ready != null) {
        img.setImageTintList(null);
        img.setImageDrawable(ready.newDrawable(a.getResources()));
      } else {
        int token = revision;
        long epoch = generation;
        io.execute(
            () -> {
              if (epoch != generation || token != revision) return;
              try {
                Drawable pic =
                    e.provider.loadPreviewImage(a, a.getResources().getDisplayMetrics().densityDpi);
                final boolean fallback = pic == null;
                Drawable art = fallback ? e.provider.loadIcon(a, 0) : pic;
                if (art != null)
                  a.runOnUiThread(
                      () -> {
                        if (epoch != generation || token != revision) return;
                        img.setImageTintList(null);
                        img.setImageDrawable(art);
                        if (!fallback && art.getConstantState() != null)
                          previews.put(previewKey, art.getConstantState());
                        if (fallback) img.setPadding(a.dp(18), a.dp(22), a.dp(18), a.dp(22));
                      });
              } catch (RuntimeException ignored) {
              }
            });
      }
    } else if (!e.shortcut) {
      preview.removeAllViews();
      View sample = a.widgets.content(obj("key", e.key));
      sample.setClickable(false);
      sample.setFocusable(false);
      if (sample instanceof TextView) ((TextView) sample).setTextColor(a.ink);
      if (sample instanceof ViewGroup)
        for (int i = 0; i < ((ViewGroup) sample).getChildCount(); i++) {
          View child = ((ViewGroup) sample).getChildAt(i);
          child.setClickable(false);
          child.setLongClickable(false);
        }
      sample.setLongClickable(false);
      FrameLayout.LayoutParams size =
          new FrameLayout.LayoutParams(F, a.dp(e.key.equals("!bar") ? 42 : 63), Gravity.CENTER);
      size.leftMargin = size.rightMargin = a.dp(7);
      preview.addView(sample, size);
    } else {
      img.setImageResource(
          e.key.equals("!settings")
              ? R.drawable.ic_edit_mode_settings
              : e.key.equals("!drawer") ? R.drawable.ic_pref_drawer : R.drawable.ic_pin);
      img.setPadding(a.dp(20), a.dp(21), a.dp(20), a.dp(21));
    }
    TextView title = ui.center(e.name, 15, a.ink);
    title.setMaxLines(1);
    title.setEllipsize(TextUtils.TruncateAt.END);
    cell.addView(title, ui.lp(F, a.dp(23), 1, 5, 1, 0));
    String desc = e.shortcut ? "Shortcut" : e.w + " × " + e.h;
    cell.addView(ui.center(desc, 13, a.muted), F, a.dp(20));
    cell.setContentDescription(e.name + ", " + desc + ". Tap to add, hold to drag.");
    cell.setOnClickListener(v -> place(e));
    if (reconnect != 0) cell.setContentDescription(e.name + ", " + desc + ". Tap to reconnect.");
    else if (e.key.equals("!pick"))
      cell.setContentDescription(e.name + ". Tap to choose a launcher action.");
    if (reconnect == 0 && !e.key.equals("!pick"))
      cell.setOnLongClickListener(
          v -> {
            if (a.on("locked")) {
              a.say("Unlock the home layout first");
              return true;
            }
            JSONObject drag = obj("tray", true, "key", e.key, "w", e.w, "h", e.h);
            a.pulse(HOLD);
            carried = e;
            a.touch.dragging =
                v.startDragAndDrop(
                    ClipData.newPlainText("flow", "widget"), a.touch.shadow(preview), drag, 0);
            if (a.touch.dragging) a.main.post(() -> hide());
            else {
              carried = null;
              place(e);
            }
            return true;
          });
    return cell;
  }

  void drop(Entry e, int page, int x, int y) {
    if (e == null) return;
    if (e.provider != null) {
      a.widgets.bind(e.provider, 0, page, x, y);
      return;
    }
    addLocal(e, page, x, y);
  }

  void place(Entry e) {
    if (a.on("locked")) {
      a.say("Unlock the home layout first");
      return;
    }
    hide();
    if (e.provider != null) {
      a.widgets.bind(e.provider, reconnect, a.page, -1, -1);
      return;
    }
    if (e.key.equals("!pick")) {
      a.panels.actionPicker(k -> a.change("op", "add", "page", a.page, "key", k, "auto", true));
      return;
    }
    addLocal(e, a.page, -1, -1);
  }

  void addLocal(Entry e, int page, int x, int y) {
    if (!a.apply(
        "op", "add", "key", e.key, "title", e.name, "page", page, "w", e.w, "h", e.h, "auto", x < 0,
        "x", x, "y", y)) return;
    if (e.shortcut) a.render();
    else a.widgets.reveal(0);
  }
}
