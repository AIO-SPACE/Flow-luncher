package dev.flowrust;

import static dev.flowrust.Home.*;

import android.app.*;
import android.appwidget.AppWidgetProviderInfo;
import android.content.*;
import android.content.pm.*;
import android.content.pm.LauncherApps.ShortcutQuery;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.*;
import org.json.*;

final class Panels {
  final Home a;
  Dialog active;

  Panels(Home h) {
    a = h;
  }

  boolean showing() {
    return active != null && active.isShowing();
  }

  void close() {
    if (active != null) active.dismiss();
    active = null;
  }

  int theme() {
    return a.dark
        ? android.R.style.Theme_Material_Dialog_Alert
        : android.R.style.Theme_Material_Light_Dialog_Alert;
  }

  AlertDialog.Builder dialog(String title) {
    close();
    return new AlertDialog.Builder(a, theme()).setTitle(title);
  }

  void show(AlertDialog.Builder builder) {
    active = builder.show();
    if (active.getWindow() != null) active.getWindow().setBackgroundDrawable(a.shape(a.bg, 26));
    if (active instanceof AlertDialog) {
      AlertDialog alert = (AlertDialog) active;
      for (int which : new int[] {-1, -2, -3}) {
        Button button = alert.getButton(which);
        if (button != null) {
          button.setAllCaps(false);
          button.setTextColor(a.accent);
        }
      }
    }
  }

  void choose(String title, List<String> labels, IntConsumer pick) {
    a.ui.options(title, labels, -1, pick);
  }

  void confirm(String title, String body, Runnable ok) {
    show(
        dialog(title)
            .setMessage(body)
            .setPositiveButton("Continue", (d, i) -> ok.run())
            .setNegativeButton("Cancel", null));
  }

  void editText(String title, String initial, Consumer<String> done) {
    EditText input = new EditText(new ContextThemeWrapper(a, theme()));
    input.setSingleLine(true);
    input.setText(initial);
    input.setSelectAllOnFocus(true);
    input.setFilters(new InputFilter[] {new InputFilter.LengthFilter(60)});
    input.setPadding(a.dp(22), a.dp(16), a.dp(22), a.dp(14));
    show(
        dialog(title)
            .setView(input)
            .setPositiveButton("Save", (d, i) -> done.accept(input.getText().toString().trim()))
            .setNegativeButton("Cancel", null));
  }

  void number(String title, int value, int low, int high, IntConsumer done) {
    NumberPicker slider = new NumberPicker(new ContextThemeWrapper(a, theme()));
    slider.setMinValue(low);
    slider.setMaxValue(high);
    slider.setValue(value);
    slider.setWrapSelectorWheel(false);
    show(
        dialog(title)
            .setView(slider)
            .setPositiveButton(
                "Apply",
                (d, i) -> {
                  slider.clearFocus();
                  done.accept(slider.getValue());
                })
            .setNegativeButton("Cancel", null));
  }

  void select(String title, List<String> checked, Consumer<List<String>> save) {
    ArrayList<String> keys =
        strings(a.call("op", "query", "sort", 0, "all", true).optJSONArray("keys"));

    final LinkedHashSet<String> chosen = new LinkedHashSet<>(checked);
    for (String k : checked) if (!keys.contains(k)) keys.add(k);
    ArrayList<String> visible = new ArrayList<>(keys);
    close();
    Dialog dialog = new Dialog(a, theme());
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
    LinearLayout panel = a.line(true);
    panel.setBackground(a.ui.corners(a.bg, 28, 0));
    panel.setFocusableInTouchMode(true);
    panel.addView(a.ui.handle(), F, a.dp(22));
    LinearLayout heading = a.line(false);
    heading.setPadding(a.dp(20), 0, a.dp(20), 0);
    TextView name = a.text(title, 21, a.ink);
    name.setSingleLine();
    name.setEllipsize(TextUtils.TruncateAt.END);
    a.weight(heading, name);
    TextView count = a.text(chosen.size() + " selected", 14, a.accent);
    heading.addView(count, W, F);
    panel.addView(heading, F, a.dp(54));
    ListView apps = new ListView(a);
    apps.setDivider(null);
    apps.setFastScrollEnabled(true);
    BaseAdapter adapter =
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
            String k = visible.get(i);
            LinearLayout row;
            if (old != null) row = (LinearLayout) old;
            else {
              row = a.line(false);
              row.setPadding(a.dp(22), a.dp(9), a.dp(16), a.dp(9));
              row.addView(new ImageView(a), a.dp(36), a.dp(36));
              TextView label = a.text("", 16, a.ink);
              label.setMaxLines(2);
              label.setEllipsize(TextUtils.TruncateAt.END);
              label.setPadding(a.dp(16), 0, a.dp(9), 0);
              row.addView(label, new LinearLayout.LayoutParams(0, W, 1));
              CheckBox box = new CheckBox(a);
              box.setFocusable(false);
              box.setClickable(false);
              box.setButtonTintList(ColorStateList.valueOf(a.accent));
              row.addView(box, a.dp(38), a.dp(38));
            }
            ((ImageView) row.getChildAt(0)).setImageBitmap(a.art.image(k));
            ((TextView) row.getChildAt(1)).setText(a.title(k));
            ((CheckBox) row.getChildAt(2)).setChecked(chosen.contains(k));
            return row;
          }
        };
    apps.setAdapter(adapter);
    apps.setOnItemClickListener(
        (list, v, i, id) -> {
          String k = visible.get(i);
          if (!chosen.remove(k)) chosen.add(k);
          count.setText(chosen.size() + " selected");
          adapter.notifyDataSetChanged();
        });
    a.ui.search(
        panel,
        "Search apps",
        a.card,
        q -> {
          visible.clear();
          for (String k : keys)
            if (a.title(k).toLowerCase(Locale.ROOT).contains(q)
                || k.toLowerCase(Locale.ROOT).contains(q)) visible.add(k);
          adapter.notifyDataSetChanged();
          apps.setSelection(0);
        });
    a.weight(panel, apps);
    LinearLayout actions = a.line(false);
    actions.addView(a.button("Cancel", a.muted, this::close), W, F);
    a.weight(actions, new View(a));
    TextView apply =
        a.button(
            "Apply",
            a.bg,
            () -> {
              close();
              save.accept(new ArrayList<>(chosen));
            });
    apply.setBackground(a.shape(a.accent, 24));
    actions.addView(apply, a.dp(106), F);
    panel.addView(actions, a.ui.lp(F, a.dp(46), 14, 8, 18, 18));
    dialog.setContentView(panel);
    Window win = dialog.getWindow();
    win.setBackgroundDrawable(new ColorDrawable(0));
    win.setGravity(Gravity.BOTTOM);
    win.setSoftInputMode(
        WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    dialog.setCanceledOnTouchOutside(true);
    active = dialog;
    panel.requestFocus();
    dialog.show();
    win.setLayout(F, (int) (a.height() * .88));
  }

  void edit() {
    a.studio.show(false, 0);
  }

  void pages() {
    ArrayList<String> labels = new ArrayList<>();
    for (int j = 0; j < a.pages(); j++) {
      int count = 0;
      JSONArray items = a.state.optJSONArray("items");
      for (int i = 0; i < items.length(); i++)
        if (items.optJSONObject(i).optInt("page") == j) count++;
      labels.add(
          "Page "
              + (j + 1)
              + (j == a.def() ? "   ·   Default" : "")
              + "   ·   "
              + count
              + " items");
    }

    LinearLayout entries = a.line(true);
    entries.setPadding(a.dp(14), a.dp(12), a.dp(14), a.dp(12));
    for (int j = 0; j < a.pages(); j++) {
      final int i = j;
      LinearLayout cell = a.line(false);
      cell.setPadding(a.dp(12), a.dp(8), a.dp(10), a.dp(8));
      cell.setBackground(a.shape(i == a.page ? alpha(a.accent, 14) : alpha(a.ink, 4), 18));
      ImageView preview = new ImageView(a);
      preview.setImageBitmap(a.art.preview(i));
      cell.addView(preview, a.dp(62), a.dp(88));
      TextView label = a.text(labels.get(i), 15, a.ink);
      label.setPadding(a.dp(14), 0, 0, 0);
      a.weight(cell, label);
      cell.setOnClickListener(
          v -> {
            close();
            a.go(i, false);
          });
      Runnable options =
          () ->
              choose(
                  labels.get(i),
                  Arrays.asList(
                      "Go to page",
                      "Set as default",
                      "Move left",
                      "Move right",
                      "Delete empty page"),
                  j2 -> {
                    if (j2 == 0) a.go(i, false);
                    else if (j2 == 1) a.change("op", "default", "page", i);
                    else if (j2 == 4) a.change("op", "deletePage", "page", i);
                    else {
                      int dest = i + (j2 == 2 ? -1 : 1);
                      if (a.apply("op", "reorder", "page", i, "value", dest)) a.go(dest, false);
                    }
                  });
      cell.setOnLongClickListener(
          v -> {
            options.run();
            return true;
          });
      TextView more = a.button("⋮", a.accent, options);
      more.setTextSize(24);
      more.setContentDescription("Page options");
      cell.addView(more, a.dp(42), a.dp(56));
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(F, a.dp(108));
      lp.bottomMargin = a.dp(8);
      entries.addView(cell, lp);
    }
    entries.addView(
        a.button(
            "＋  New page",
            a.accent,
            () -> {
              close();
              if (a.apply("op", "addPage")) a.go(a.pages() - 1, false);
            }),
        F,
        a.dp(48));
    ScrollView scroll = new ScrollView(a);
    scroll.addView(entries);
    show(dialog("Desktop pages").setView(scroll));
  }

  void item(JSONObject it) {
    int id = it.optInt("id");
    View anchor = a.itemView(id);
    if (showing()) close();
    if (!Widgets.isWidget(it)) {
      itemMore(it, anchor);
      return;
    }
    String k = it.optString("key");
    ArrayList<String> labels = new ArrayList<>();
    ArrayList<Runnable> tasks = new ArrayList<>();
    BiConsumer<String, Runnable> add =
        (label, task) -> {
          labels.add(label);
          tasks.add(task);
        };
    if (!a.on("locked")) add.accept("Custom color", () -> color(it));
    if (a.widgets.canConfigure(it)) add.accept("Configure", () -> a.widgets.reconfigure(it));
    if ((k.equals("!pending") || k.startsWith("!widget:")) && a.widgets.info(it) == null)
      add.accept("Reconnect", () -> a.widgets.pick(id));
    add.accept(
        "App info",
        () -> {
          AppWidgetProviderInfo info = a.widgets.info(it);
          if (info != null)
            try {
              a.launcher.startAppDetailsActivity(info.provider, info.getProfile(), null, null);
              return;
            } catch (Exception ignored) {
            }
          String app = info == null ? SELF : info.provider.getPackageName();
          a.launch(
              new Intent(
                  Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + app)));
        });
    if (!a.on("locked")) {
      add.accept("Remove", () -> remove(it));
      add.accept(
          "Padding",
          () ->
              a.quick.show(
                  anchor,
                  Arrays.asList("Default", "No padding", "Comfortable", "Spacious"),
                  it.optInt("inset"),
                  v -> a.change("op", "widgetStyle", "id", id, "inset", v)));
      add.accept("Resize", () -> a.beginResize(id));
      add.accept("More options", () -> itemMore(it, anchor));
    } else add.accept("Home screen", () -> section("Home screen"));
    a.quick.show(anchor, labels, -1, i -> tasks.get(i).run());
  }

  void color(JSONObject it) {
    int id = it.optInt("id"), current = it.optInt("tint");
    AlertDialog.Builder dlg = dialog("Custom color");
    LinearLayout panel = a.line(true);
    panel.setPadding(a.dp(18), a.dp(14), a.dp(18), a.dp(6));
    int[] colors = {
      0xff196add,
      0xff5644d5,
      0xffa340dd,
      0xffcd3268,
      0xffd73a36,
      0xffe27624,
      0xfff3b526,
      0xff668c39,
      0xff007a61,
      0xff008797,
      0xff3a5170,
      0xff17192a
    };
    String[] names = {
      "Blue", "Indigo", "Violet", "Berry", "Red", "Orange", "Gold", "Leaf", "Jade", "Teal", "Slate",
      "Ink"
    };
    for (int i = 0; i < 3; i++) {
      LinearLayout row = a.line(false);
      for (int j = 0; j < 4; j++) {
        int pos = i * 4 + j, shade = colors[pos];
        FrameLayout button = new FrameLayout(a);
        button.setContentDescription(names[pos]);
        button.setSelected(shade == current);
        View chip = shade == current ? a.ui.icon(R.drawable.ic_tick, Color.WHITE) : new View(a);
        GradientDrawable fill = a.shape(shade, 36);
        fill.setStroke(a.dp(1), alpha(a.ink, 24));
        chip.setPadding(a.dp(9), a.dp(9), a.dp(9), a.dp(9));
        chip.setBackground(fill);
        button.addView(chip, new FrameLayout.LayoutParams(a.dp(41), a.dp(41), 17));
        button.setOnClickListener(
            v -> {
              close();
              a.change("op", "widgetStyle", "id", id, "tint", shade);
            });
        a.weight(row, button);
      }
      panel.addView(row, F, a.dp(54));
    }
    EditText hex = new EditText(new ContextThemeWrapper(a, theme()));
    hex.setHint("#RRGGBB");
    hex.setTextColor(a.ink);
    hex.setSingleLine();
    hex.setFilters(new InputFilter[] {new InputFilter.LengthFilter(7)});
    if (current != 0) hex.setText(String.format(Locale.ROOT, "#%06X", current & 0xffffff));
    panel.addView(hex, a.ui.lp(F, W, 8, 10, 8, 2));
    show(
        dlg.setView(panel)
            .setNegativeButton("Cancel", null)
            .setNeutralButton("Reset", (d, i) -> a.change("op", "widgetStyle", "id", id, "tint", 0))
            .setPositiveButton("Apply", null));
    ((AlertDialog) active)
        .getButton(-1)
        .setOnClickListener(
            v -> {
              String raw = hex.getText().toString().trim().replaceFirst("^#", "");
              if (!raw.matches("[a-fA-F0-9]{6}")) {
                hex.setError("Enter six hex digits");
                return;
              }
              close();
              a.change("op", "widgetStyle", "id", id, "tint", Color.parseColor("#" + raw));
            });
  }

  void remove(JSONObject it) {
    String k = it.optString("key");
    int id = it.optInt("id");
    Runnable remove =
        () -> {
          if (a.change("op", "remove", "id", id) && k.startsWith("!widget:"))
            a.widgets.release(Integer.parseInt(k.substring(8)));
        };
    if (k.equals("!folder"))
      confirm("Remove this folder?", "All shortcuts in it will leave the home screen.", remove);
    else remove.run();
  }

  void itemMore(JSONObject it, View anchor) {
    String k = it.optString("key");
    int id = it.optInt("id");
    ArrayList<String> menu = new ArrayList<>();
    ArrayList<Runnable> tasks = new ArrayList<>();
    BiConsumer<String, Runnable> add =
        (l, t) -> {
          menu.add(l);
          tasks.add(t);
        };
    if (k.equals("!folder")) {
      add.accept("Open folder", () -> folder(it));
      if (!a.on("locked")) {
        add.accept("Select apps", () -> members(it));
        add.accept("Folder style", () -> a.folders.style(it));
        add.accept("Organize", () -> a.folders.organize(it));
      }
    }
    if (a.apps.containsKey(k)) add.accept("App options & shortcuts", () -> app(k, anchor));
    add.accept(
        "Rename",
        () ->
            editText(
                Widgets.isWidget(it) ? "Widget name" : "Icon label",
                it.optString("title").isEmpty() ? a.title(k) : it.optString("title"),
                v -> a.change("op", "rename", "id", id, "title", v)));
    if (Widgets.isWidget(it)) {
      add.accept("Bring to front", () -> a.change("op", "front", "id", id));
      add.accept("Manage widgets", a.studio::manage);
    }
    add.accept(
        "Move to page",
        () -> {
          ArrayList<String> pages = new ArrayList<>();
          for (int j = 0; j < a.pages(); j++) pages.add("Page " + (j + 1));
          choose(
              "Move to page",
              pages,
              j -> {
                if (a.apply("op", "move", "id", id, "page", j, "auto", true)) a.go(j, false);
              });
        });
    if (it.optInt("page") < 0 && a.n("docks") > 1)
      add.accept(
          "Move to next dock",
          () ->
              a.change(
                  "op",
                  "move",
                  "id",
                  id,
                  "page",
                  -1 - ((a.dockPage + 1) % a.n("docks")),
                  "x",
                  it.optInt("x")));
    if (!Widgets.isWidget(it)) add.accept("Remove", () -> remove(it));
    a.quick.show(anchor, menu, -1, i -> tasks.get(i).run());
  }

  void members(JSONObject it) {
    a.folders.select(it);
  }

  void folder(JSONObject item) {
    a.folders.open(item);
  }

  void newFolder() {
    a.folders.create();
  }

  void manageFolders() {
    a.folders.manage();
  }

  void app(String k) {
    app(k, null);
  }

  void app(String k, View anchor) {
    ArrayList<String> labels = new ArrayList<>();
    ArrayList<Runnable> actions = new ArrayList<>();
    BiConsumer<String, Runnable> add =
        (label, task) -> {
          labels.add(label);
          actions.add(task);
        };
    try {
      if (a.on("shortcutMenu") && a.launcher.hasShortcutHostPermission()) {
        ShortcutQuery q =
            new ShortcutQuery()
                .setPackage(pkg(k))
                .setQueryFlags(
                    ShortcutQuery.FLAG_MATCH_DYNAMIC
                        | ShortcutQuery.FLAG_MATCH_MANIFEST
                        | ShortcutQuery.FLAG_MATCH_PINNED);
        List<ShortcutInfo> shortcuts =
            a.launcher.getShortcuts(q, android.os.Process.myUserHandle());
        if (shortcuts != null)
          for (ShortcutInfo s : shortcuts)
            if (s.isEnabled())
              add.accept(
                  String.valueOf(s.getShortLabel()),
                  () -> {
                    try {
                      a.launcher.startShortcut(s, null, null);
                      a.finder.hide();
                      if (a.on("close")) a.drawer.hide();
                    } catch (Exception e) {
                      a.say("Shortcut unavailable");
                    }
                  });
      }
    } catch (Exception ignored) {
    }
    int shortcuts = labels.size();
    add.accept(
        "Add to home screen", () -> a.change("op", "add", "key", k, "page", a.page, "auto", true));
    add.accept(
        "Edit label",
        () -> editText("App label", a.title(k), v -> a.change("op", "name", "key", k, "title", v)));
    add.accept(
        "Change icon",
        () -> pickApp("Use icon from", true, v -> a.change("op", "icon", "key", k, "title", v)));
    add.accept("Swipe up action", () -> assign("up@" + k));
    add.accept("Swipe down action", () -> assign("down@" + k));
    boolean hidden = strings(a.state.optJSONArray("hidden")).contains(k);
    add.accept(
        hidden ? "Show in drawer" : "Hide in drawer",
        () -> {
          List<String> keys = strings(a.state.optJSONArray("hidden"));
          if (hidden) keys.remove(k);
          else keys.add(k);
          a.change("op", "hidden", "keys", new JSONArray(keys));
        });
    add.accept("Widgets", () -> a.studio.forApp(pkg(k)));
    add.accept(
        "App info",
        () ->
            a.launch(
                new Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg(k)))));
    add.accept("Add to folder", () -> a.folders.addFrom(k));
    add.accept(
        "Uninstall",
        () -> a.launch(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg(k)))));
    if (anchor != null && anchor.isAttachedToWindow() && a.n("popupStyle") != 1) {
      boolean icons = a.n("popupStyle") == 2;
      ArrayList<String> primary = new ArrayList<>();
      ArrayList<Runnable> tasks = new ArrayList<>();
      if (!icons)
        for (int n = 0; n < Math.min(2, shortcuts); n++) {
          primary.add(labels.get(n));
          tasks.add(actions.get(n));
        }
      String quick =
          a.preferences.def("quickAction").optJSONArray("options").optString(a.n("quickAction"));
      for (String action : new String[] {"Add to home screen", "Edit label", quick, "App info"}) {
        int j = labels.subList(shortcuts, labels.size()).indexOf(action);
        if (j < 0) continue;
        primary.add(labels.get(shortcuts + j));
        tasks.add(actions.get(shortcuts + j));
      }
      primary.add("More options");
      tasks.add(() -> a.quick.show(anchor, labels, -1, i -> actions.get(i).run()));
      a.quick.show(anchor, primary, -1, i -> tasks.get(i).run(), icons);
    } else if (anchor != null && anchor.isAttachedToWindow())
      a.quick.show(anchor, labels, -1, i -> actions.get(i).run());
    else choose(a.title(k), labels, i -> actions.get(i).run());
  }

  void pickApp(String title, boolean reset, Consumer<String> done) {
    ArrayList<String>
        keys = strings(a.call("op", "query", "sort", 0, "all", true).optJSONArray("keys")),
        names = new ArrayList<>();
    if (reset) {
      names.add("Use default");
      keys.add(0, "");
    }
    for (String k : keys) if (!k.isEmpty()) names.add(a.title(k));
    choose(title, names, i -> done.accept(keys.get(i)));
  }

  void actionPicker(Consumer<String> done) {
    ArrayList<String> keys = new ArrayList<>(), labels = new ArrayList<>();
    JSONArray acts = a.schema.optJSONArray("actions");
    for (int i = 0; i < acts.length(); i++) {
      JSONArray pair = acts.optJSONArray(i);
      keys.add(pair.optString(0));
      labels.add(pair.optString(1));
    }
    for (int j = 0; j < a.pages(); j++) {
      keys.add("!page:" + j);
      labels.add("Page " + (j + 1));
    }
    labels.add("Launch an app…");
    choose(
        "Choose action",
        labels,
        i -> {
          if (i == keys.size()) pickApp("Choose app", false, done);
          else done.accept(keys.get(i));
        });
  }

  void assign(String key) {
    actionPicker(k -> a.change("op", "gesture", "key", key, "title", k));
  }

  void groups() {
    ArrayList<String> names = new ArrayList<>();
    a.state.optJSONObject("groups").keys().forEachRemaining(names::add);
    names.add("＋  New tab");
    choose(
        "Drawer groups",
        names,
        i -> {
          if (i == names.size() - 1) editText("Tab name", "", name -> group("", name));
          else {
            String key = names.get(i);
            choose(
                key,
                Arrays.asList("Choose apps", "Rename", "Delete tab"),
                j -> {
                  if (j == 0) group(key, key);
                  if (j == 1) editText("Tab name", key, name -> group(key, name));
                  if (j == 2) a.change("op", "ungroup", "key", key);
                });
          }
        });
  }

  void group(String old, String name) {
    if (!old.equals(name) && a.state.optJSONObject("groups").has(name)) {
      a.say("That tab already exists");
      return;
    }
    select(
        name,
        strings(a.state.optJSONObject("groups").optJSONArray(old)),
        keys -> a.change("op", "group", "key", old, "title", name, "keys", new JSONArray(keys)));
  }

  void packs() {
    LinkedHashMap<String, String> map = new LinkedHashMap<>();
    map.put("", "System icons");
    for (String intent :
        new String[] {
          "org.adw.launcher.THEMES", "com.novalauncher.THEME", "com.gau.go.launcherex.theme"
        })
      for (ResolveInfo i : a.pm.queryIntentActivities(new Intent(intent), 0))
        map.put(i.activityInfo.packageName, i.loadLabel(a.pm).toString());
    ArrayList<String> keys = new ArrayList<>(map.keySet());
    choose(
        "Icon theme",
        new ArrayList<>(map.values()),
        i -> a.change("op", "pack", "key", keys.get(i)));
  }

  void settings() {
    section("");
  }

  void section(String area) {
    a.preferences.open(area);
  }

  void document(int code) {
    Intent i =
        new Intent(code == 30 ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(code == 30 ? "application/json" : "*/*");
    if (code == 30) i.putExtra(Intent.EXTRA_TITLE, "FlowRust-backup.json");
    try {
      a.startActivityForResult(i, code);
    } catch (Exception ex) {
      a.say("No document picker available");
    }
  }

  void replace(String data) {
    String old = a.call("op", "backup").optString("data");
    JSONArray items = a.state.optJSONArray("items");
    if (data == null
        ? a.change("op", "reset", "seed", a.seed())
        : a.change("op", "restore", "data", data)) {
      a.lastBackup = old;
      for (int j = 0; j < items.length(); j++) {
        String k = items.optJSONObject(j).optString("key");
        if (k.startsWith("!widget:")) a.widgets.release(Integer.parseInt(k.substring(8)));
      }
      a.go(a.def(), false);
      a.say(data == null ? "Layout reset" : "Restored. Tap external widgets to reconnect them.");
    }
  }

  void result(int request, int code, Intent intent) {
    if (code != Activity.RESULT_OK || intent == null || intent.getData() == null) return;
    Uri uri = intent.getData();
    if (!"content".equals(uri.getScheme())) {
      a.say("Choose a document provider");
      return;
    }
    String backup = request == 30 ? a.call("op", "backup").optString("data") : null;
    new Thread(
            () -> {
              try {
                if (request == 30) {
                  try (OutputStream out = a.getContentResolver().openOutputStream(uri, "wt")) {
                    out.write(backup.getBytes(StandardCharsets.UTF_8));
                  }
                  a.runOnUiThread(() -> a.say("Backup saved"));
                  return;
                }
                try (InputStream in = a.getContentResolver().openInputStream(uri);
                    ByteArrayOutputStream buf = new ByteArrayOutputStream()) {
                  byte[] b = new byte[8192];
                  int n;
                  while ((n = in.read(b)) != -1) {
                    if (buf.size() + n > 4000000) throw new IOException();
                    buf.write(b, 0, n);
                  }
                  String data = buf.toString("UTF-8");
                  a.runOnUiThread(
                      () -> {
                        if (!a.isFinishing() && !a.isDestroyed())
                          confirm(
                              "Restore this layout?",
                              "This replaces your current Flow home screen. External widgets will"
                                  + " need to be reconnected.",
                              () -> replace(data));
                      });
                }
              } catch (Exception e) {
                a.runOnUiThread(() -> a.say("Unable to read or write that file"));
              }
            },
            "Flow documents")
        .start();
  }
}
