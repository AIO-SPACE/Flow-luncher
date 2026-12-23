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
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.util.*;
import java.util.function.*;
import org.json.*;

// Full-screen navigator. Child dialogs stay on top of the current settings page.
final class Preferences {
  final Home a;
  final Ui u;
  final Panels panels;
  Dialog dialog;
  LinearLayout rows;
  ScrollView scroll;
  final ArrayDeque<String> parents = new ArrayDeque<>();
  String area = "", query = "";
  boolean style;
  FrameLayout stage;
  FlowMotion.Spring pageTransition;

  static final class Page {
    LinearLayout screen, rows;
    ScrollView scroll;
    EditText search;
    String q = "";
    int y;
  }

  Page current;
  boolean pendingRender;
  final LinkedHashMap<String, Page> cache =
      new LinkedHashMap<String, Page>(8, .75f, true) {
        protected boolean removeEldestEntry(Map.Entry<String, Page> entry) {
          if (size() <= 6) return false;
          if (stage != null) stage.removeView(entry.getValue().screen);
          return true;
        }
      };
  final String[] pages = {
    "Home screen",
    "App drawer",
    "Folders",
    "Search",
    "Cards",
    "Themes",
    "Dock",
    "Look & feel",
    "Motion & menus",
    "Performance",
    "Gestures & inputs",
    "Notification badges",
    "Backup & restore"
  };
  final String[] details = {
    "Set grid, icon layout, dock settings, and more",
    "Set layout, style, opening animation, and more",
    "Set window style, folder previews, and icon layout",
    "Configure the search window, bar, and web provider",
    "Choose which cards appear in search and the app drawer",
    "Try full looks with matching colors and icons",
    "Change dock pages, spacing, and background",
    "Choose icons, typography, orientation, and night mode",
    "Animation speed, transitions and shortcut menus",
    "Balance battery use, responsiveness and visual effects",
    "Assign taps, swipes, and two-finger gestures",
    "Choose a badge style, color, and position",
    "Save or restore your home screen and settings"
  };

  Preferences(Home a, Panels p) {
    this.a = a;
    panels = p;
    u = a.ui;
  }

  boolean showing() {
    return dialog != null && dialog.isShowing();
  }

  void close() {
    if (dialog == null) return;
    Dialog old = dialog;
    dialog = null;
    if (pageTransition != null) pageTransition.cancel();
    pageTransition = null;
    current = null;
    stage = null;
    cache.clear();
    parents.clear();
    FlowEffects.clear(old.getWindow());
    old.dismiss();
    if (pendingRender && a.ready) a.render();
    pendingRender = false;
  }

  void open(String page) {
    parents.clear();
    style = page.equals("Style");
    showPage(page, 0);
  }

  void go(String page) {
    if (page.equals(area)) return;
    parents.push(area);
    showPage(page, 1);
  }

  boolean top() {
    return area.isEmpty() || area.equals("Style");
  }

  void back() {
    if (!query.isEmpty()) {
      current.search.setText("");
      return;
    }
    if (top()) close();
    else showPage(parents.isEmpty() ? (style ? "Style" : "") : parents.pop(), -1);
  }

  void bind(Page p) {
    current = p;
    rows = p.rows;
    scroll = p.scroll;
    query = p.q;
  }

  // One window per session. Page changes animate only the foreground content.
  void initWindow() {
    panels.close();
    a.folders.hide();
    a.finder.hide();
    a.drawer.hide();
    a.studio.hide();
    dialog =
        new Dialog(
            a,
            a.dark
                ? android.R.style.Theme_Material_NoActionBar
                : android.R.style.Theme_Material_Light_NoActionBar) {
          @Override
          public void onBackPressed() {
            back();
          }
        };
    Window w = dialog.getWindow();
    w.setSoftInputMode(
        WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
            | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    stage = new FrameLayout(a);
    if (Build.VERSION.SDK_INT >= 30) {
      w.setDecorFitsSystemWindows(false);
      stage.setOnApplyWindowInsetsListener(
          (v, insets) -> {
            Insets i =
                insets.getInsets(
                    WindowInsets.Type.systemBars()
                        | WindowInsets.Type.ime()
                        | WindowInsets.Type.displayCutout());
            v.setPadding(i.left, i.top, i.right, i.bottom);
            return insets;
          });
    }
    dialog.setContentView(stage);
    tintWindow();
  }

  void tintWindow() {
    Window w = dialog.getWindow();
    int surface = FlowEffects.surfaceColor(a, a.bg);
    w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
    stage.setBackgroundColor(Color.TRANSPARENT);
    if (current != null) current.screen.setBackgroundColor(surface);
    FlowEffects.configureWindow(a, w, FlowEffects.blurRequested(a));
    w.setStatusBarColor(a.bg);
    w.setNavigationBarColor(a.bg);
    if (Build.VERSION.SDK_INT >= 30) {
      if (w.getInsetsController() != null)
        w.getInsetsController().setSystemBarsAppearance(a.dark ? 0 : 24, 24);
    } else w.getDecorView().setSystemUiVisibility(a.dark ? 0 : 8208);
  }

  void draw(String page) {
    if (!showing()) return;
    int y = scroll.getScrollY();
    String prev = page.equals(area) ? current.search.getText().toString() : "";
    cache.clear();
    stage.removeAllViews();
    tintWindow();
    showPage(page, 0);
    if (!prev.isEmpty()) {
      current.search.setText(prev);
      current.search.setSelection(prev.length());
    }
    restoreY(current, y);
  }

  void restoreY(Page page, int y) {
    if (y == 0) return;
    page.scroll.post(
        () -> {
          if (current == page) page.scroll.scrollTo(0, y);
        });
  }

  void showPage(String name, int dir) {
    if (!a.ready || a.isFinishing()) return;
    boolean first = dialog == null;
    if (first) initWindow();
    Page previous = current;
    if (previous != null) {
      previous.y = scroll.getScrollY();
      if (previous.search.hasFocus()) {
        a.getSystemService(InputMethodManager.class)
            .hideSoftInputFromWindow(previous.search.getWindowToken(), 0);
        previous.screen.requestFocus();
      }
      if (pageTransition != null) pageTransition.cancel();
      pageTransition = null;
    }
    area = name;
    Page page = cache.get(name);
    if (page == null) {
      page = new Page();
      bind(page);
      buildPage(page);
      cache.put(name, page);
    } else bind(page);
    final View in = page.screen;
    if (previous != null && previous != page) previous.screen.setVisibility(View.GONE);
    if (pageTransition != null) pageTransition.cancel();
    pageTransition = null;
    in.setBackgroundColor(FlowEffects.surfaceColor(a, a.bg));
    in.setAlpha(1);
    in.setTranslationX(0);
    in.setScaleX(1);
    in.setScaleY(1);
    if (in.getParent() == null) stage.addView(in, F, F);
    else in.setVisibility(View.VISIBLE);
    in.requestFocus();
    restoreY(page, page.y);
    if (first) {
      dialog.show();
      dialog.getWindow().setLayout(F, F);
      tintWindow();
    }
    int kind = a.n("screenMotion");
    int duration = dir > 0 ? 184 : 152;
    if (dir != 0 && a.ms(duration) > 0 && kind != 3) {
      in.setAlpha(.56f);
      float startX = kind == 0 ? a.dp(22) * dir : 0f;
      float startScale = kind == 2 ? (dir > 0 ? .925f : 1.045f) : 1f;
      in.setTranslationX(startX);
      in.setScaleX(startScale);
      in.setScaleY(startScale);
      pageTransition = a.fme.spring(
          0f,
          1f,
          0f,
          a.performance.springStiffness(),
          a.performance.springDamping(),
          value -> {
            in.setTranslationX(startX * (1f - value));
            float scale = startScale + (1f - startScale) * value;
            in.setScaleX(scale);
            in.setScaleY(scale);
            in.setAlpha(.56f + .44f * value);
          },
          () -> {
            pageTransition = null;
            in.setTranslationX(0f);
            in.setScaleX(1f);
            in.setScaleY(1f);
            in.setAlpha(1f);
          });
    }
  }

  void buildPage(Page holder) {
    boolean root = top();
    LinearLayout screen = holder.screen = a.line(true);
    screen.setBackgroundColor(FlowEffects.surfaceColor(a, a.bg));
    screen.setFocusableInTouchMode(true);
    LinearLayout titleBar = a.line(false);
    if (!root)
      titleBar.addView(
          u.tool(R.drawable.ic_arrow_back_black_24, "Back", a.ink, this::back), a.dp(48), a.dp(48));
    boolean small = a.height() < a.dp(600);
    TextView title = a.text(root ? "Flow Launcher" : area, root && !small ? 31 : 23, a.ink);
    title.setTypeface(Typeface.create("sans-serif-medium", 0));
    title.setSingleLine();
    title.setEllipsize(TextUtils.TruncateAt.END);
    a.weight(titleBar, title);
    screen.addView(
        titleBar,
        u.lp(
            F,
            a.dp(root && !small ? 64 : 52),
            root ? 22 : 5,
            root && !small ? 17 : 6,
            12,
            root && !small ? 15 : 6));
    EditText search =
        u.search(
            screen,
            "Search",
            a.card,
            q -> {
              if (current != holder) return;
              holder.q = query = q;
              fill();
              scroll.scrollTo(0, 0);
            });
    if (root)
      search.setOnFocusChangeListener(
          (v, focus) -> {
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) titleBar.getLayoutParams();
            lp.topMargin = a.dp(focus || small ? 5 : 17);
            titleBar.setLayoutParams(lp);
          });
    scroll = new ScrollView(a);
    scroll.setVerticalScrollBarEnabled(false);
    rows = a.line(true);
    rows.setGravity(Gravity.TOP);
    rows.setPadding(0, 0, 0, a.dp(22));
    scroll.addView(rows, F, W);
    a.weight(screen, scroll);
    fill();
    if (root) {
      LinearLayout nav = a.line(false);
      nav.setBackground(a.shape(blend(a.bg, a.ink, .065f), 18));
      for (int i = 0; i < 2; i++) {
        boolean appearance = i == 1, selected = appearance == style;
        LinearLayout button = a.line(true);
        button.setGravity(17);
        u.ripple(button, 24);
        ImageView glyph =
            u.icon(
                appearance ? R.drawable.ic_brush : R.drawable.ic_materialicon_settings_24dp,
                selected ? a.ink : a.muted);
        glyph.setPadding(a.dp(10), a.dp(5), a.dp(10), a.dp(5));
        if (selected) glyph.setBackground(a.shape(u.selection, 24));
        button.addView(glyph, a.dp(64), a.dp(33));
        TextView label =
            u.center(appearance ? "Style" : "Settings", 13, selected ? a.ink : a.muted);
        label.setTypeface(Typeface.create("sans-serif-medium", 0));
        button.addView(label, u.lp(W, W, 0, 5, 0, 0));
        button.setOnClickListener(
            v -> {
              if (style == appearance) return;
              parents.clear();
              style = appearance;

              showPage(style ? "Style" : "", style ? 1 : -1);
            });
        a.weight(nav, button);
      }
      screen.addView(nav, u.lp(F, a.dp(small ? 58 : 65), 12, 2, 12, 6));
    }
    holder.scroll = scroll;
    holder.rows = rows;
    holder.search = search;
  }

  static int blend(int left, int right, float f) {
    return Color.rgb(
        Math.round(Color.red(left) * (1 - f) + Color.red(right) * f),
        Math.round(Color.green(left) * (1 - f) + Color.green(right) * f),
        Math.round(Color.blue(left) * (1 - f) + Color.blue(right) * f));
  }

  void invalidateOtherPages() {
    for (Page page : cache.values()) if (page != current) stage.removeView(page.screen);
    cache.clear();
    cache.put(area, current);
  }

  void refreshSurface() {
    if (!showing()) return;
    tintWindow();
  }

  void refresh() {
    if (!showing()) return;
    invalidateOtherPages();
    int old = scroll.getScrollY();
    fill();
    restoreY(current, old);
  }

  void row(String title, String sub, Runnable task) {
    row(title, sub, task, null);
  }

  void row(String name, String sub, Runnable task, View suffix) {
    if (!query.isEmpty() && !(name + " " + sub).toLowerCase(Locale.ROOT).contains(query)) return;
    LinearLayout content = a.line(false);
    content.setMinimumHeight(a.dp(top() ? 74 : 66));
    content.setPadding(a.dp(23), a.dp(10), a.dp(22), a.dp(10));
    GradientDrawable rowBackground = a.shape(blend(a.bg, a.ink, .047f), 17);
    content.setBackground(
        new RippleDrawable(ColorStateList.valueOf(alpha(a.accent, 18)), rowBackground, null));
    if (top() && (!style || !query.isEmpty())) {
      content.addView(u.icon(u.iconFor(name), a.accent), u.lp(a.dp(24), a.dp(24), 10, 0, 20, 0));
    }
    LinearLayout text = a.line(true);
    TextView label = a.text(name, 18, a.ink);
    text.addView(label, F, W);
    if (suffix instanceof Switch) {
      content.setContentDescription(name + (((Switch) suffix).isChecked() ? ", on" : ", off"));
    }
    if (!sub.isEmpty()) {
      TextView desc = a.text(sub, 14, a.muted);
      desc.setIncludeFontPadding(false);
      text.addView(desc, u.lp(F, W, 0, 2, 0, 0));
    }
    content.addView(text, new LinearLayout.LayoutParams(0, W, 1));
    if (suffix != null) content.addView(suffix);
    content.setOnClickListener(v -> task.run());
    rows.addView(content, u.lp(F, W, 12, 3, 12, 3));
  }

  void fill() {
    rows.removeAllViews();
    if (top() && area.equals("Style") && query.isEmpty()) {
      stylePage();
      return;
    }
    if (top()) {
      for (int i = 0; i < pages.length; i++) {
        String page = pages[i];
        row(page, details[i], () -> go(page));
      }
      row(
          "Select default launcher",
          "Choose the Android home app",
          () -> a.launch(new Intent(Settings.ACTION_HOME_SETTINGS)));
      row(
          "Flow Rust",
          "Version 0.7.0",
          () ->
              panels.show(
                  panels
                      .dialog("Flow Rust")
                      .setMessage(
                          "Swipe up for apps. Long-press blank space to edit your desktop. Drag"
                              + " icons together to create a folder. Tap the home symbol in the"
                              + " editor to choose your default page.")
                      .setPositiveButton("Done", null)));
      if (query.isEmpty()) return;
    }
    if (area.equals("Themes")) {
      presets();
      return;
    }
    extras();
    if (area.equals("Home screen"))
      row(
          "Manage widgets",
          "View and edit widgets on all pages",
          () -> {
            close();
            a.studio.manage();
          });
    if (area.equals("Home screen"))
      row("Dock", "Background, pages and icon count", () -> go("Dock"));
    if (area.equals("Search")) row("Cards", "Customize quick results", () -> go("Cards"));
    JSONArray defs = a.schema.optJSONArray("settings");
    for (int i = 0; i < defs.length(); i++) {
      JSONObject d = defs.optJSONObject(i);
      if (!top() && !area.equals(d.optString("section"))) continue;
      String key = d.optString("key");
      if (key.equals("folderRows") || key.equals("folderCols") || key.equals("feedback")) continue;
      if (key.equals("drawerCols") && a.on("adaptiveDrawer")) continue;
      int val = a.n(key);
      JSONArray choices = d.optJSONArray("options");
      boolean flag = choices.length() == 2 && choices.optString(0).equals("Off");
      String sub = top() ? d.optString("section") + "   ·   " : "";
      if (!flag) sub += choices.length() > 0 ? choices.optString(val) : Integer.toString(val);
      else if (top()) sub = d.optString("section");
      if (!query.isEmpty()
          && !(d.optString("label") + " " + sub).toLowerCase(Locale.ROOT).contains(query)) continue;
      Switch toggle = null;
      if (flag) {
        toggle = new Switch(a);
        toggle.setChecked(val != 0);
        toggle.setThumbTintList(ColorStateList.valueOf(val == 1 ? a.accent : a.muted));
        toggle.setTrackTintList(ColorStateList.valueOf(alpha(val == 1 ? a.accent : a.muted, 40)));
        toggle.setFocusable(false);
        toggle.setClickable(false);
        toggle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      }
      String name = d.optString("label");
      if (key.equals("preview")) {
        ImageView icon = new ImageView(a);
        icon.setImageBitmap(a.art.folder(a.folders.sample()));
        icon.setLayoutParams(new LinearLayout.LayoutParams(a.dp(44), a.dp(44)));
        row(name, sub, () -> edit(d), icon);
      } else if (flag && !key.equals("followAccent") && !key.equals("adaptiveDrawer")) {
        final Switch control = toggle;
        row(
            name,
            sub,
            () -> {
              int next = 1 - a.n(key);
              if (!a.apply("op", "set", "key", key, "value", next)) return;
              pendingRender = true;
              invalidateOtherPages();
              control.setChecked(next == 1);
              control.setThumbTintList(ColorStateList.valueOf(next == 1 ? a.accent : a.muted));
              control.setTrackTintList(
                  ColorStateList.valueOf(alpha(next == 1 ? a.accent : a.muted, 40)));
              ((View) control.getParent())
                  .setContentDescription(name + (next == 1 ? ", on" : ", off"));
            },
            toggle);
      } else row(name, sub, () -> edit(d), toggle);
    }
    if (rows.getChildCount() == 0)
      rows.addView(u.center("No matching settings", 16, a.muted), F, a.dp(80));
  }

  JSONObject def(String key) {
    JSONArray ds = a.schema.optJSONArray("settings");
    for (int i = 0; i < ds.length(); i++)
      if (ds.optJSONObject(i).optString("key").equals(key)) return ds.optJSONObject(i);
    throw new IllegalArgumentException(key);
  }

  void edit(JSONObject d) {
    String k = d.optString("key"), label = d.optString("label");
    int current = a.n(k);
    JSONArray opts = d.optJSONArray("options");
    IntConsumer done =
        i -> {
          if (k.equals("accent")) {
            a.changeBatch(
                new Object[] {"op", "set", "key", "followAccent", "value", 0},
                new Object[] {"op", "set", "key", k, "value", i});
          } else a.change("op", "set", "key", k, "value", i);
        };
    if (k.equals("preview")) {
      a.folders.pickPreview(a.folders.sample(), false, done, null);
      return;
    }
    if (opts.length() == 0) panels.number(label, current, d.optInt("min"), d.optInt("max"), done);
    else if (opts.length() == 2 && opts.optString(0).equals("Off")) done.accept(1 - current);
    else u.options(label, strings(opts), current, done);
  }

  void stylePage() {
    row("Themes", "Try full looks with matching colors and icons", () -> go("Themes"));
    for (String key : new String[] {"palette", "theme"}) {
      JSONObject d = def(key);
      LinearLayout control = a.line(false);
      GradientDrawable border = a.shape(0, 15);
      border.setStroke(a.dp(1.6f), a.accent);
      control.setBackground(border);
      control.setPadding(a.dp(14), 0, a.dp(8), 0);
      TextView value = a.text(d.optJSONArray("options").optString(a.n(key)), 16, a.ink);
      value.setSingleLine();
      value.setAutoSizeTextTypeUniformWithConfiguration(10, 16, 1, 2);
      a.weight(control, value);
      if (key.equals("palette")) {
        View pie =
            new View(a) {
              protected void onDraw(Canvas c) {
                Paint p = new Paint(3);
                int[] colors = {u.selection, a.accent, u.deep, blend(a.accent, Color.WHITE, .6f)};
                for (int i = 0; i < 4; i++) {
                  p.setColor(colors[i]);
                  c.drawArc(1, 1, getWidth() - 1, getHeight() - 1, i * 90, 88, true, p);
                }
              }
            };
        control.addView(pie, a.dp(28), a.dp(28));
      } else control.addView(u.icon(R.drawable.ic_expand_more, a.ink), a.dp(22), a.dp(22));
      control.setLayoutParams(
          new LinearLayout.LayoutParams(Math.min(a.dp(178), a.width() / 2), a.dp(48)));
      row(key.equals("palette") ? "Palette" : "Mode", "", () -> edit(d), control);
    }
    rows.addView(new View(a), F, a.dp(18));
    for (String k :
        new String[] {
          "palette",
          "homeTone",
          "drawerTone",
          "font",
          "shape",
          "barStyle",
          "folderShape",
          "badgeTone"
        }) {
      String label =
          k.equals("palette")
              ? "Flow Settings"
              : k.equals("homeTone")
                  ? "Home screen"
                  : k.equals("drawerTone") ? "App drawer" : def(k).optString("label");
      int tint = k.equals("drawerTone") ? u.drawerAccent : k.equals("homeTone") ? u.home : a.accent;
      FrameLayout mark = new FrameLayout(a);
      TextView sample = u.center("Tt", 15, a.ink);
      sample.setTypeface(Typeface.DEFAULT_BOLD);
      GradientDrawable ring = a.shape(0, 20);
      ring.setStroke(a.dp(1), a.muted);
      sample.setBackground(ring);
      mark.addView(sample, new FrameLayout.LayoutParams(a.dp(32), a.dp(32)));
      View dot = new View(a);
      dot.setBackground(a.shape(tint, 5));
      mark.addView(
          dot, new FrameLayout.LayoutParams(a.dp(15), a.dp(15), Gravity.BOTTOM | Gravity.RIGHT));
      mark.setLayoutParams(new LinearLayout.LayoutParams(a.dp(37), a.dp(37)));
      row(label, "", () -> edit(def(k)), mark);
    }
  }

  void presets() {
    String[] labels = {"System", "Midnight", "Apricot", "Jade", "Iris", "Graphite"};
    String[] notes = {
      "Device palette and system icons",
      "Blue tones, dark mode and circles",
      "Warm light surfaces and rounded squares",
      "Mint highlights and soft squares",
      "Violet tones and teardrop icons",
      "Black surfaces and monochrome icons"
    };
    int[] colors = {a.accent, 0xff568ef3, 0xfff08b63, 0xff43b698, 0xff9873dd, 0xff676c7a};
    for (int i = 0; i < labels.length; i++) {
      int n = i;
      View swatch = new View(a);
      swatch.setBackground(a.shape(colors[i], 22));
      swatch.setLayoutParams(new LinearLayout.LayoutParams(a.dp(38), a.dp(38)));
      row(
          labels[i],
          notes[i],
          () ->
              panels.confirm(
                  "Apply " + labels[n] + "?",
                  notes[n] + ". Your layout and wallpaper will stay in place.",
                  () -> {
                    if (a.change("op", "preset", "value", n)) {
                      parents.clear();
                      style = true;

                      showPage("Style", -1);
                    }
                  }),
          swatch);
    }
    row("Wallpaper", "Open Android’s wallpaper picker", () -> a.action("!wallpaper"));
  }

  void extras() {
    if (area.equals("Folders")) {
      row(
          "New folder",
          "Choose apps to group on your home screen",
          () -> {
            close();
            panels.newFolder();
          });
      row(
          "Manage folders",
          "Open, rename or organize your folders",
          () -> {
            close();
            panels.manageFolders();
          });
    }
    if (area.equals("App drawer")) {
      row("Drawer groups", "Manage custom tabs", panels::groups);
      row(
          "Create category tabs",
          "Use Android categories for ungrouped apps",
          () ->
              panels.confirm(
                  "Organize drawer?",
                  "Create editable tabs for recognized categories. Existing tabs and hidden"
                      + " apps stay unchanged.",
                  () -> {
                    if (a.change("op", "categories")) {
                      close();
                      a.drawer.show(false);
                    }
                  }));
      row(
          "Hide apps",
          a.state.optJSONArray("hidden").length() + " hidden",
          () ->
              panels.select(
                  "Hide apps",
                  strings(a.state.optJSONArray("hidden")),
                  keys -> a.change("op", "hidden", "keys", new JSONArray(keys))));
      row(
          "Clear app history",
          "Reset local launch counts and recents",
          () ->
              panels.confirm(
                  "Clear app history?",
                  "This will reset suggestions.",
                  () -> a.change("op", "clearUsage")));
    }
    if (area.equals("Look & feel"))
      row(
          "Icon theme",
          a.state.optString("pack").isEmpty() ? "System" : a.state.optString("pack"),
          panels::packs);
    if (area.equals("Home screen"))
      row(
          "Desktop pages",
          a.pages() + " pages",
          () -> {
            close();
            panels.pages();
          });
    if (area.equals("Notification badges"))
      row(
          "Notification access",
          "Optional Android permission for dots and counts",
          () -> a.launch(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
    if (area.equals("Gestures & inputs")) {
      JSONArray g = a.schema.optJSONArray("gestures");
      for (int i = 0; i < g.length(); i++) {
        JSONArray item = g.optJSONArray(i);
        String key = item.optString(0), target = a.state.optJSONObject("gestures").optString(key);
        row(item.optString(1), a.title(target), () -> panels.assign(key));
      }
    }
    if (area.equals("Backup & restore")) {
      row("Backup", "Save a Flow JSON file", () -> panels.document(30));
      row("Restore", "Choose a Flow JSON backup", () -> panels.document(31));
      if (!a.lastBackup.isEmpty())
        row(
            "Undo last restore or reset",
            "Return to the earlier layout",
            () -> {
              if (a.change("op", "restore", "data", a.lastBackup)) a.lastBackup = "";
            });
      row(
          "Reset layout",
          "Restore initial settings and shortcuts",
          () ->
              panels.confirm(
                  "Reset Flow?",
                  "This clears your layout, folders and preferences.",
                  () -> panels.replace(null)));
    }
  }
}
