package dev.flowrust;

import static dev.flowrust.Home.*;

import android.app.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.SystemClock;
import android.text.*;
import android.view.*;
import android.view.animation.*;
import android.widget.*;
import java.text.Collator;
import java.util.*;
import java.util.function.*;
import org.json.*;

/**
 * The folder window lives in the home hierarchy, so the opening origin is always the actual icon.
 */
final class Folders {
  final Home a;
  FrameLayout layer;
  LinearLayout window;
  JSONObject item;
  GridView grid;
  TextView number;
  int page, cols, rows, pitch, ink, capacity, offset, id;
  float dx, dy, transitionProgress = 1f;
  FlowMotion.Spring transition;
  boolean horizontal, closing;
  ArrayList<String> keys;
  final Map<Integer, Integer> positions = new HashMap<>();

  Folders(Home host) {
    a = host;
  }

  boolean showing() {
    return layer != null;
  }

  int opt(String key) {
    return a.folderOpt(item, key);
  }

  String label(JSONObject it) {
    String name = it.optString("title");
    return name.isEmpty() ? "Folder" : name;
  }

  int pages() {
    return (keys.size() + capacity - 1) / capacity;
  }

  void create() {
    create(Collections.emptyList());
  }

  void addFrom(String key) {
    if (a.on("locked")) {
      a.say("Unlock the home layout first");
      return;
    }
    ArrayList<JSONObject> targets = list(0);
    targets.removeIf(t -> strings(t.optJSONArray("members")).contains(key));
    if (targets.isEmpty()) {
      create(Collections.singletonList(key));
      return;
    }
    ArrayList<String> names = descriptions(targets);
    names.add("New folder");
    a.panels.choose(
        "Add " + a.title(key) + " to",
        names,
        i -> {
          if (i == targets.size()) {
            create(Collections.singletonList(key));
            return;
          }
          JSONObject t = targets.get(i);
          int n = t.optInt("id");
          JSONObject latest = a.item(n);
          if (latest == null) return;
          ArrayList<String> members = strings(latest.optJSONArray("members"));
          members.add(key);
          if (a.apply("op", "members", "id", n, "keys", new JSONArray(members))) {
            int p = latest.optInt("page");
            if (p < 0) {
              a.dockPage = -1 - p;
              a.dockSuppressed = false;
            } else a.page = p;
            a.render();
            a.grid.post(() -> open(a.item(n)));
          }
        });
  }

  void create(List<String> initial) {
    if (a.on("locked")) {
      a.say("Unlock the home layout first");
      return;
    }
    a.panels.select(
        "New folder",
        initial,
        list -> {
          if (list.isEmpty()) {
            a.say("Select at least one app");
            return;
          }
          a.panels.editText(
              "Folder name",
              "Folder",
              name -> {
                if (!a.apply(
                    "op", "newFolder", "keys", new JSONArray(list), "title", name, "page", a.page))
                  return;
                JSONArray all = a.state.optJSONArray("items");
                JSONObject it = all.optJSONObject(all.length() - 1);
                a.page = it.optInt("page");
                a.render();
                a.grid.post(() -> open(it));
              });
        });
  }

  void manage() {
    ArrayList<JSONObject> folders = list(0);
    ArrayList<String> names = descriptions(folders);
    names.add("New folder");
    a.panels.choose(
        "Manage folders",
        names,
        i -> {
          if (i == folders.size()) {
            create();
            return;
          }
          JSONObject chosen = folders.get(i);
          int where = chosen.optInt("page");
          if (where < 0) {
            a.dockPage = -1 - where;
            a.dockSuppressed = false;
          } else a.page = where;
          a.render();
          a.grid.post(() -> open(chosen));
        });
  }

  ArrayList<JSONObject> list(int except) {
    ArrayList<JSONObject> result = new ArrayList<>();
    JSONArray items = a.state.optJSONArray("items");
    for (int i = 0; i < items.length(); i++) {
      JSONObject it = items.optJSONObject(i);
      if (it.optString("key").equals("!folder") && it.optInt("id") != except) result.add(it);
    }
    return result;
  }

  ArrayList<String> descriptions(List<JSONObject> data) {
    ArrayList<String> result = new ArrayList<>();
    for (JSONObject it : data) {
      int at = it.optInt("page");
      result.add(
          label(it)
              + "   ·   "
              + it.optJSONArray("members").length()
              + " apps   ·   "
              + (at < 0 ? "Dock " + (-at) : "Page " + (at + 1)));
    }
    return result;
  }

  void select(JSONObject it) {
    a.panels.select(
        "Folder apps",
        strings(it.optJSONArray("members")),
        chosen -> {
          if (chosen.isEmpty())
            a.panels.confirm(
                "Remove folder?", "Its apps will stay installed.", () -> save(it, chosen));
          else save(it, chosen);
        });
  }

  void save(JSONObject it, List<String> chosen) {
    update(it, "op", "members", "id", it.optInt("id"), "keys", new JSONArray(chosen));
  }

  void update(JSONObject it, Object... args) {
    int index = it.optInt("id");
    boolean reopen = showing() && id == index;
    int old = position();
    if (!a.apply(args)) return;
    JSONObject changed = a.item(index);
    if (changed != null
        && changed.optString("key").equals("!folder")
        && (a.grid.refreshFolder(changed) || (a.dock != null && a.dock.refreshFolder(changed)))) {
      a.motion.clearSpare();
      a.dirtyLayout = false;
    } else a.render();
    if (reopen && changed != null && changed.optString("key").equals("!folder"))
      open(changed, old, false);
  }

  int position() {
    return grid == null ? 0 : horizontal ? page * capacity : grid.getFirstVisiblePosition();
  }

  void organize(JSONObject it) {
    int f = it.optInt("id");
    ArrayList<String> apps = strings(it.optJSONArray("members"));
    ArrayList<JSONObject> others = list(f);
    ArrayList<String> actions =
        new ArrayList<>(
            Arrays.asList("Sort by name", "Reverse order", "Choose first app", "Unpack folder"));
    if (!others.isEmpty()) actions.add("Merge folders");
    a.panels.choose(
        "Organize " + label(it),
        actions,
        i -> {
          switch (i) {
            case 0:
              Collator collator = Collator.getInstance();
              apps.sort((l, r) -> collator.compare(a.title(l), a.title(r)));
              save(it, apps);
              break;
            case 1:
              Collections.reverse(apps);
              save(it, apps);
              break;
            case 2:
              ArrayList<String> labels = new ArrayList<>();
              for (String k : apps) labels.add(a.title(k));
              a.panels.choose("Choose first app", labels, j -> move(it, apps.get(j), 0));
              break;
            case 3:
              a.panels.confirm(
                  "Unpack folder?",
                  "Keep the first app here and place the others in free home screen spaces.",
                  () -> a.change("op", "unpack", "id", f, "page", a.page));
              break;
            case 4:
              a.panels.choose(
                  "Merge into",
                  descriptions(others),
                  j -> {
                    JSONObject other = others.get(j);
                    a.panels.confirm(
                        "Merge into " + label(other) + "?",
                        "Combine the apps and keep the destination folder’s style. Duplicate apps"
                            + " appear once.",
                        () -> {
                          if (a.apply(
                              "op", "mergeFolders", "id", f, "target", other.optInt("id"))) {
                            int p = other.optInt("page");
                            if (p >= 0) a.page = p;
                            else a.dockPage = -1 - p;
                            a.render();
                            a.grid.post(() -> open(a.item(other.optInt("id"))));
                          }
                        });
                  });
          }
        });
  }

  void move(JSONObject it, String key, int destination) {
    update(it, "op", "reorderMember", "id", it.optInt("id"), "key", key, "to", destination);
    if (showing() && horizontal && destination / capacity != page) {
      page = destination / capacity;
      bind(true);
    }
  }

  JSONObject sample() {
    JSONArray icons = new JSONArray();
    for (String k : a.apps.keySet()) {
      if (icons.length() == 9) break;
      icons.put(k);
    }
    return obj("key", "!folder", "members", icons);
  }

  void pickPreview(JSONObject src, boolean local, IntConsumer done, Runnable inherit) {
    JSONArray modes = a.preferences.def("preview").optJSONArray("options");
    JSONArray members = src.optJSONArray("members");
    // Use actual folder members and fill empty sample slots to make each pattern legible.
    LinkedHashSet<String> all = new LinkedHashSet<>(strings(members));
    for (String app : a.apps.keySet()) {
      if (all.size() >= 9) break;
      all.add(app);
    }
    JSONObject init = src.optJSONObject("folder");
    int current = a.folderOpt(src, "preview");
    LinearLayout body = a.line(true);
    body.setPadding(a.dp(13), a.dp(10), a.dp(13), a.dp(12));
    LinearLayout row = null;
    for (int i = 0; i < modes.length(); i++) {
      int n = i;
      if (i % 2 == 0) {
        row = a.line(false);
        body.addView(row, F, a.dp(103));
      }
      LinearLayout option = a.line(true);
      option.setGravity(Gravity.CENTER);
      boolean chosen = current == i;
      GradientDrawable box = a.shape(chosen ? a.ui.selection : alpha(a.ink, 6), 17);
      if (chosen) box.setStroke(a.dp(1.5f), a.accent);
      option.setBackground(box);
      option.setSelected(chosen);
      option.setOnClickListener(
          v -> {
            a.panels.close();
            done.accept(n);
          });
      ImageView icon = new ImageView(a);
      JSONObject custom = obj("preview", n);
      if (init != null)
        for (Iterator<String> e = init.keys(); e.hasNext(); ) {
          String k = e.next();
          if (!k.equals("preview"))
            try {
              custom.put(k, init.optInt(k));
            } catch (JSONException ignored) {
            }
        }
      icon.setImageBitmap(
          a.art.folder(obj("key", "!folder", "members", new JSONArray(all), "folder", custom)));
      option.addView(icon, a.dp(58), a.dp(58));
      TextView label = a.ui.center(modes.optString(i), 14, chosen ? a.accent : a.ink);
      label.setSingleLine();
      label.setAutoSizeTextTypeUniformWithConfiguration(
          10, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
      option.addView(label, F, a.dp(24));
      LinearLayout.LayoutParams params = a.ui.lp(0, F, 4, 4, 4, 4);
      params.weight = 1;
      row.addView(option, params);
    }
    if (local)
      body.addView(
          a.button(
              "Use global setting",
              a.accent,
              () -> {
                a.panels.close();
                inherit.run();
              }),
          F,
          a.dp(48));
    ScrollView scroll = new ScrollView(a);
    scroll.addView(body, F, W);
    a.panels.show(
        a.panels.dialog("Folder preview").setView(scroll).setNegativeButton("Cancel", null));
  }

  void style(JSONObject it) {
    int f = it.optInt("id");
    JSONArray defs = a.schema.optJSONArray("settings");
    ArrayList<JSONObject> settings = new ArrayList<>();
    ArrayList<String> rows = new ArrayList<>();
    JSONObject custom = it.optJSONObject("folder");
    for (int i = 0; i < defs.length(); i++) {
      JSONObject d = defs.optJSONObject(i);
      if (!"Folders".equals(d.optString("section"))) continue;
      String k = d.optString("key");
      if (k.equals("folderRows") || k.equals("folderCols")) continue;
      int v = a.folderOpt(it, k);
      JSONArray options = d.optJSONArray("options");
      String value = options.length() == 0 ? "" + v : options.optString(v);
      rows.add(
          d.optString("label")
              + "  ·  "
              + value
              + ((custom != null && custom.has(k)) ? "  ✓" : ""));
      settings.add(d);
    }
    rows.add("Use global folder settings");
    a.panels.choose(
        "Style for " + label(it),
        rows,
        which -> {
          if (which == settings.size()) {
            update(it, "op", "folderStyle", "id", f, "reset", true);
            return;
          }
          JSONObject d = settings.get(which);
          String key = d.optString("key"), name = d.optString("label");
          int current = a.folderOpt(it, key);
          IntConsumer done = v -> update(it, "op", "folderStyle", "id", f, "key", key, "value", v);
          Runnable inherit =
              () -> update(it, "op", "folderStyle", "id", f, "key", key, "inherit", true);
          ArrayList<String> options = strings(d.optJSONArray("options"));
          boolean own = custom != null && custom.has(key);
          if (key.equals("preview")) {
            pickPreview(it, true, done, inherit);
            return;
          }
          if (options.isEmpty()) {
            Runnable adjust =
                () -> a.panels.number(name, current, d.optInt("min"), d.optInt("max"), done);
            if (!own) adjust.run();
            else
              a.panels.choose(
                  name,
                  Arrays.asList("Change value", "Use global setting"),
                  i -> {
                    if (i == 0) adjust.run();
                    else inherit.run();
                  });
          } else {
            options.add("Use global setting");
            a.ui.options(
                name,
                options,
                own ? current : options.size() - 1,
                i -> {
                  if (i == options.size() - 1) inherit.run();
                  else done.accept(i);
                });
          }
        });
  }

  void menu(View anchor) {
    ArrayList<String> items =
        new ArrayList<>(
            Arrays.asList("Rename", "Select apps", "Organize", "Folder style", "Folder settings"));
    if (a.on("locked")) items.subList(0, 4).clear();
    a.quick.show(
        anchor,
        items,
        -1,
        i -> {
          JSONObject current = item;
          switch (items.get(i)) {
            case "Rename":
              rename();
              break;
            case "Select apps":
              select(current);
              break;
            case "Organize":
              organize(current);
              break;
            case "Folder style":
              style(current);
              break;
            default:
              hide();
              a.panels.section("Folders");
          }
        });
  }

  void rename() {
    if (a.on("locked")) return;
    JSONObject src = item;
    a.panels.editText(
        "Folder name",
        label(src),
        value ->
            update(
                src,
                "op",
                "rename",
                "id",
                src.optInt("id"),
                "title",
                value.isEmpty() ? "Folder" : value));
  }

  void open(JSONObject it) {
    if (it == null) return;
    int start =
        a.folderOpt(it, "folderRemember") == 1 ? positions.getOrDefault(it.optInt("id"), 0) : 0;
    open(it, start, true);
  }

  void open(JSONObject it, int start, boolean animate) {
    if (!a.ready || it == null || !"!folder".equals(it.optString("key"))) return;
    a.panels.close();
    a.quick.hide();
    hide();
    a.motion.finish();
    item = it;
    id = it.optInt("id");
    keys = strings(it.optJSONArray("members"));
    if (keys.isEmpty()) return;
    boolean expanded = opt("folderWindow") == 1;
    int w = a.root.getWidth() - a.root.getPaddingLeft() - a.root.getPaddingRight();
    int h = a.root.getHeight() - a.root.getPaddingTop() - a.root.getPaddingBottom();
    if (w <= 0 || h <= 0) return;
    int margin = a.dp(expanded ? 7 : 15);
    horizontal = opt("folderScroll") == 1;
    float unit = a.getResources().getDisplayMetrics().density;
    float font = a.getResources().getConfiguration().fontScale;
    int label =
        opt("folderLabels") == 0
            ? 0
            : Math.round(a.n("textSize") * font * (a.on("wrap") ? 3.1f : 1.75f));
    JSONObject spec =
        a.call(
            "op",
            "folderLayout",
            "width",
            (int) ((w - 2 * margin) / unit),
            "height",
            (int) ((h - 2 * margin) / unit),
            "icon",
            opt("folderSize"),
            "label",
            label,
            "count",
            keys.size(),
            "expanded",
            expanded,
            "horizontal",
            horizontal);
    int width = Math.min(w - 2 * margin, a.dp(spec.optInt("width", 280)));
    int height = Math.min(h - 2 * margin, a.dp(spec.optInt("height", 180)));
    cols = spec.optInt("cols", 3);
    rows = spec.optInt("rows", 1);
    boolean footer = spec.optBoolean("footer");
    pitch =
        Math.max(
            1,
            Math.min(
                a.dp(spec.optInt("pitch", 90)), (height - a.dp(70 + (footer ? 43 : 0))) / rows));
    capacity = cols * rows;
    page = Math.min(pages() - 1, Math.max(0, start / capacity));
    View anchor = a.itemView(id);
    int cx = w / 2, cy = h / 2;
    if (anchor != null && anchor.getWidth() > 0) {
      int[] loc = new int[2], origin = new int[2];
      anchor.getLocationInWindow(loc);
      a.root.getLocationInWindow(origin);
      cx = loc[0] - origin[0] - a.root.getPaddingLeft() + anchor.getWidth() / 2;
      cy = loc[1] - origin[1] - a.root.getPaddingTop() + anchor.getHeight() / 2 - a.dp(5);
    }
    int left = Math.max(margin, Math.min(cx - width / 2, w - width - margin));
    int top =
        opt("folderBottom") == 1
            ? h - margin - height
            : Math.max(margin, Math.min(cy - height / 2, h - height - margin));
    dx = cx - left - width * .5f;
    dy = cy - top - height * .5f;
    layer = new FrameLayout(a);
    FlowEffects.panel(a, layer, a.ui.scrim, "folder", opt("folderDim"));
    layer.setOnClickListener(v -> dismiss());
    layer.setFocusableInTouchMode(true);
    a.desktop.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    window = a.line(true);
    window.setGravity(Gravity.TOP);
    window.setClickable(true);
    int panel = a.art.folderColor(item);
    ink = Color.luminance(panel) > .4f ? 0xff171a25 : 0xfff8f9ff;
    window.setBackground(a.shape(alpha(panel, opt("folderPanel")), opt("folderRadius")));
    window.setClipToOutline(true);
    window.setElevation(a.dp(12));
    window.setPadding(a.dp(9), a.dp(5), a.dp(9), a.dp(11));
    FrameLayout.LayoutParams bounds =
        new FrameLayout.LayoutParams(width, height, Gravity.TOP | Gravity.LEFT);
    bounds.leftMargin = left;
    bounds.topMargin = top;
    layer.addView(window, bounds);
    LinearLayout bar = a.line(false);
    TextView title = a.text(opt("folderTitle") == 1 ? label(item) : "", 20, ink);
    title.setSingleLine();
    title.setEllipsize(TextUtils.TruncateAt.END);
    title.setTypeface(Typeface.create("sans-serif-medium", 0));
    title.setPadding(a.dp(9), 0, a.dp(3), 0);
    title.setOnClickListener(v -> rename());
    a.weight(bar, title);
    if (!a.on("locked"))
      bar.addView(
          a.ui.tool(R.drawable.ic_plus, "Add apps", ink, () -> select(item)), a.dp(43), a.dp(46));
    ImageView more = a.ui.tool(R.drawable.ic_more_vert_24dp, "Folder options", ink, () -> {});
    more.setOnClickListener(this::menu);
    bar.addView(more, a.dp(42), a.dp(46));
    if (expanded)
      bar.addView(
          a.ui.tool(R.drawable.ic_gm_close_24, "Close folder", ink, this::dismiss),
          a.dp(42),
          a.dp(46));
    window.addView(bar, F, a.dp(54));
    grid = new MemberGrid();
    grid.setNumColumns(cols);
    grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
    grid.setSelector(new ColorDrawable(0));
    grid.setVerticalScrollBarEnabled(!horizontal);
    grid.setOverScrollMode(
        horizontal ? View.OVER_SCROLL_NEVER : View.OVER_SCROLL_IF_CONTENT_SCROLLS);
    a.weight(window, grid);
    number = null;
    if (footer) {
      LinearLayout nav = a.line(false);
      nav.setGravity(17);
      nav.addView(a.button("‹", ink, () -> step(-1)), a.dp(57), F);
      number = a.ui.center("", 14, ink);
      nav.addView(number, a.dp(78), F);
      nav.addView(a.button("›", ink, () -> step(1)), a.dp(57), F);
      window.addView(nav, F, a.dp(43));
    }
    a.root.addView(layer, F, F);
    layer.requestFocus();
    bind(false);
    if (!horizontal && start > 0) grid.setSelection(Math.min(start, keys.size() - 1));
    int mode = opt("folderMotion");
    transitionProgress = 0f;
    applyFolderMotion(0f, mode);
    if (animate && mode != 3 && a.ms(200) > 0) animateFolder(1f, 200, mode, null);
    else {
      transitionProgress = 1f;
      applyFolderMotion(1f, mode);
    }
  }

  void applyFolderMotion(float value, int mode) {
    float t = Math.max(0f, Math.min(1f, value));
    transitionProgress = t;
    if (layer != null) layer.setAlpha(t);
    if (window == null) return;
    if (mode == 0) {
      window.setTranslationX(dx * (1f - t));
      window.setTranslationY(dy * (1f - t));
      float scale = .27f + .73f * t;
      window.setScaleX(scale);
      window.setScaleY(scale);
    } else if (mode == 2) {
      window.setTranslationX(0f);
      window.setTranslationY(a.dp(42) * (1f - t));
      window.setScaleX(1f);
      window.setScaleY(1f);
    } else {
      window.setTranslationX(0f);
      window.setTranslationY(0f);
      window.setScaleX(1f);
      window.setScaleY(1f);
    }
  }

  void animateFolder(float destination, int duration, int mode, Runnable end) {
    float from = transition != null && transition.isRunning() ? transition.value() : transitionProgress;
    float velocity = transition != null && transition.isRunning() ? transition.velocity() : 0f;
    if (transition != null) transition.cancel();
    transition = null;
    if (a.ms(duration) == 0 || mode == 3) {
      applyFolderMotion(destination, mode);
      if (end != null) end.run();
      return;
    }
    transition = a.fme.spring(
        from,
        destination,
        velocity,
        a.performance.springStiffness(),
        a.performance.springDamping(),
        value -> applyFolderMotion(value, mode),
        () -> {
          transition = null;
          applyFolderMotion(destination, mode);
          if (end != null) end.run();
        });
  }

  void step(int direction) {
    if (!horizontal || page + direction < 0 || page + direction >= pages()) return;
    page += direction;
    bind(false);
    grid.setTranslationX(a.dp(direction * 32));
    grid.setAlpha(.4f);
    a.fme.to(grid, 1f, 0f, grid.getTranslationY(), 1f, 1f);
  }

  final class MemberGrid extends GridView {
    float x, y;
    boolean swipe;

    MemberGrid() {
      super(a);
    }

    public boolean onInterceptTouchEvent(MotionEvent e) {
      if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
        x = e.getX();
        y = e.getY();
        swipe = false;
      }
      if (horizontal
          && e.getActionMasked() == MotionEvent.ACTION_MOVE
          && Math.abs(e.getX() - x) > a.dp(13)
          && Math.abs(e.getX() - x) > Math.abs(e.getY() - y) * 1.2) {
        swipe = true;
        return true;
      }
      return super.onInterceptTouchEvent(e);
    }

    public boolean onTouchEvent(MotionEvent e) {
      if (!swipe) return super.onTouchEvent(e);
      if (e.getActionMasked() == MotionEvent.ACTION_UP && Math.abs(e.getX() - x) > a.dp(32))
        step(e.getX() < x ? 1 : -1);
      return true;
    }
  }

  void bind(boolean restore) {
    offset = horizontal ? page * capacity : 0;
    if (number != null) number.setText((page + 1) + "  /  " + pages());
    grid.setAdapter(
        new BaseAdapter() {
          public int getCount() {
            return horizontal ? Math.min(capacity, keys.size() - offset) : keys.size();
          }

          public Object getItem(int i) {
            return keys.get(offset + i);
          }

          public long getItemId(int i) {
            return offset + i;
          }

          public View getView(int i, View old, ViewGroup parent) {
            int at = offset + i;
            String key = keys.get(at);
            LinearLayout tile = (LinearLayout) a.art.reuse(key, old, item, "folder");
            tile.setForeground(null);
            tile.setHapticFeedbackEnabled(false);
            tile.setAlpha(at == moving && ghost != null ? .18f : 1f);
            int size =
                Math.min(
                    a.dp(opt("folderSize")),
                    Math.max(1, (window.getLayoutParams().width - a.dp(22)) / cols - a.dp(5)));
            ViewGroup.LayoutParams image = tile.getChildAt(0).getLayoutParams();
            image.width = size;
            image.height = size;
            if (tile.getChildCount() > 1) ((TextView) tile.getChildAt(1)).setTextColor(ink);
            // GridView marks its measurement scrap for attachment in the layout
            // parameters. Replacing them on reuse loses that flag on older Android.
            if (tile.getLayoutParams() == null)
              tile.setLayoutParams(new AbsListView.LayoutParams(F, pitch));
            else tile.getLayoutParams().height = pitch;
            tile.setOnClickListener(
                v -> {
                  boolean close = opt("folderClose") == 1 || key.startsWith("!");
                  if (key.startsWith("!")) hide();
                  a.openFrom(key, v);
                  if (close && showing()) hide();
                });
            tile.setOnLongClickListener(
                v -> {
                  showMember(v, at);
                  return true;
                });

            return tile;
          }
        });
    if (restore) grid.setSelection(0);
  }

  void memberMenu(View anchor, int at) {
    String k = keys.get(at);
    JSONObject it = item;
    ArrayList<String> options = new ArrayList<>();
    ArrayList<Runnable> tasks = new ArrayList<>();
    BiConsumer<String, Runnable> add =
        (text, task) -> {
          options.add(text);
          tasks.add(task);
        };
    if (!a.on("locked")) {
      if (at > 0) add.accept("Make first", () -> move(it, k, 0));
      if (at > 1) add.accept("Bring forward", () -> move(it, k, at - 1));
      if (at < keys.size() - 1) add.accept("Move back", () -> move(it, k, at + 1));
      add.accept(
          "Move to home screen",
          () -> a.change("op", "extract", "id", id, "key", k, "page", a.page));
    }
    if (a.apps.containsKey(k)) add.accept("App options & shortcuts", () -> a.panels.app(k, anchor));
    if (!a.on("locked"))
      add.accept(
          "Remove from folder",
          () -> {
            ArrayList<String> list = new ArrayList<>(keys);
            list.remove(at);
            if (list.isEmpty())
              a.panels.confirm(
                  "Remove this folder?", "The app will stay installed.", () -> save(it, list));
            else save(it, list);
          });
    if (!options.isEmpty()) a.quick.show(anchor, options, -1, i -> tasks.get(i).run());
  }

  // Preserve the pointer as the menu opens and the window fades.
  // No changes are made until a successful release.
  int moving = -1, hover = -1;
  float downX, downY;
  View origin, highlight;
  ImageView ghost;
  Guide guide;
  boolean outside;
  final int[] pos = new int[2];
  long nextScroll;

  int candidate = -1;
  final Runnable hold = this::holdMember;

  void cancelHold() {
    if (candidate < 0) return;
    candidate = -1;
    a.main.removeCallbacks(hold);
  }

  int indexUnder(float x, float y) {
    if (!inside(grid, x, y)) return -1;
    int i = grid.pointToPosition((int) x - pos[0], (int) y - pos[1]);
    return i < 0 ? -1 : offset + i;
  }

  void showMember(View v, int at) {
    cancelHold();
    if (closing || !showing() || a.quick.showing() || at < 0 || at >= keys.size()) return;
    if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(true);
    a.pulse(HOLD);
    memberMenu(v, at);
    if (!a.on("locked") && a.quick.showing()) {
      moving = at;
      origin = v;
    }
  }

  // A GridView can recycle the pressed child during icon loading. Keep the
  // press on the folder and verify the same member is still under the finger.
  void holdMember() {
    int at = candidate;
    cancelHold();
    if (at < 0 || !showing() || closing || a.quick.showing() || indexUnder(downX, downY) != at)
      return;
    View anchor = grid.getChildAt(at - offset - grid.getFirstVisiblePosition());
    if (anchor == null || !anchor.isAttachedToWindow()) return;
    long now = SystemClock.uptimeMillis();
    MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, downX, downY, 0);
    a.getWindow().superDispatchTouchEvent(cancel);
    cancel.recycle();
    showMember(anchor, at);
  }

  void clearDrag() {
    cancelHold();
    if (highlight != null) highlight.setForeground(null);
    if (origin != null) origin.setAlpha(1);
    if (guide != null) guide.grid.setForeground(null);
    if (ghost != null && layer != null) {
      layer.removeView(ghost);
      a.fme.cancel(window);
      window.setAlpha(1);
      window.setScaleX(1);
      window.setScaleY(1);
      FlowEffects.panel(a, layer, a.ui.scrim, "folder", opt("folderDim"));
      for (int i = 0; i < grid.getChildCount(); i++) grid.getChildAt(i).setAlpha(1);
    }
    ghost = null;
    highlight = origin = null;
    guide = null;
    outside = false;
    moving = hover = -1;
  }

  boolean inside(View v, float x, float y) {
    if (v == null) return false;
    v.getLocationOnScreen(pos);
    return x >= pos[0] && x < pos[0] + v.getWidth() && y >= pos[1] && y < pos[1] + v.getHeight();
  }

  boolean pointer(MotionEvent e) {
    int type = e.getActionMasked();
    float x = e.getRawX(), y = e.getRawY();
    if (type == MotionEvent.ACTION_DOWN) {
      clearDrag();
      downX = x;
      downY = y;
      if (!a.quick.showing() && !closing) {
        candidate = indexUnder(x, y);
        if (candidate >= 0) a.main.postDelayed(hold, ViewConfiguration.getLongPressTimeout());
      }
      return false;
    }
    if (candidate >= 0
        && (type != MotionEvent.ACTION_MOVE
            || e.getPointerCount() != 1
            || Math.hypot(x - downX, y - downY) > ViewConfiguration.get(a).getScaledTouchSlop()))
      cancelHold();
    if (moving < 0 || moving >= keys.size()) return false;
    if (type == MotionEvent.ACTION_CANCEL || e.getPointerCount() != 1 || a.on("locked")) {
      clearDrag();
      return false;
    }
    int from = moving;
    String key = keys.get(from);
    if (ghost == null) {
      if (type == MotionEvent.ACTION_UP) {
        clearDrag();
        return false;
      }
      if (type != MotionEvent.ACTION_MOVE || Math.hypot(x - downX, y - downY) < a.dp(10))
        return false;
      a.quick.hide();
      ghost = new ImageView(a);
      ghost.setImageBitmap(a.art.image(key));
      int side = a.dp(opt("folderSize") * 1.1f);
      ghost.setElevation(a.dp(20));
      layer.addView(ghost, side, side);
      origin.setAlpha(.18f);
      origin.setPressed(false);
      MotionEvent cancel = MotionEvent.obtain(e);
      cancel.setAction(MotionEvent.ACTION_CANCEL);
      a.getWindow().superDispatchTouchEvent(cancel);
      cancel.recycle();
    }
    layer.getLocationOnScreen(pos);
    int size = ghost.getLayoutParams().width;
    ghost.setX(x - pos[0] - size * .5f);
    ghost.setY(y - pos[1] - size * .55f);
    if (!outside
        && (!inside(window, x, y)
            || x < pos[0] + a.dp(13)
            || x > pos[0] + window.getWidth() - a.dp(13)
            || y < pos[1] + a.dp(14))) {
      outside = true;
      if (highlight != null) highlight.setForeground(null);
      layer.setBackgroundColor(0);
      a.fme.to(window, 0f, window.getTranslationX(), window.getTranslationY(), .86f, .86f);
      a.pulse(HOLD);
    }
    if (outside) {
      Home.Cells dest = inside(a.dock, x, y) ? a.dock : inside(a.grid, x, y) ? a.grid : null;
      if (guide != null && guide.grid != dest) {
        guide.grid.setForeground(null);
        guide = null;
      }
      if (dest != null) {
        if (guide == null) {
          guide = new Guide(a, dest, obj("key", key, "w", 1, "h", 1));
          dest.setForeground(guide);
        }
        int tx = guide.x, ty = guide.y;
        guide.update(x - pos[0], y - pos[1]);
        if (tx != guide.x || ty != guide.y) a.pulse(TICK);
      }
    } else {
      int target = -1;
      if (inside(grid, x, y)) {
        int gx = (int) x - pos[0], gy = (int) y - pos[1];
        long now = SystemClock.uptimeMillis();
        if (!horizontal
            && now >= nextScroll
            && (gy < a.dp(20) || gy > grid.getHeight() - a.dp(20))) {
          grid.scrollListBy(gy < a.dp(20) ? -a.dp(12) : a.dp(12));
          nextScroll = now + 34;
        }
        int hit = grid.pointToPosition(gx, gy);
        if (hit >= 0) target = offset + hit;
      }
      if (target != hover) {
        if (highlight != null) highlight.setForeground(null);
        highlight =
            target < 0 ? null : grid.getChildAt(target - offset - grid.getFirstVisiblePosition());
        if (highlight != null) {
          highlight.setForeground(a.shape(alpha(ink, 15), 18));
          a.pulse(TICK);
        }
        hover = target;
      }
    }
    if (type == MotionEvent.ACTION_UP) {
      Guide g = guide;
      boolean exited = outside;
      int to = hover;
      JSONObject it = item;
      int folder = id;
      clearDrag();
      if (exited && g != null && g.x >= 0 && g.y >= 0) {
        if (a.change(
            "op", "extract", "id", folder, "key", key, "page", g.grid.which, "x", g.x, "y", g.y))
          a.pulse(ACCEPT);
        else a.pulse(BLOCK);
      } else if (!exited && to >= 0 && from != to) {
        move(it, key, to);
        a.pulse(ACCEPT);
      } else if (exited) a.pulse(BLOCK);
    }
    return true;
  }

  void refreshSurface() {
    if (layer != null) FlowEffects.panel(a, layer, a.ui.scrim, "folder", opt("folderDim"));
  }

  void dismiss() {
    if (!showing() || closing) return;
    int mode = opt("folderMotion");
    if (mode == 3 || a.ms(150) == 0) {
      hide();
      return;
    }
    closing = true;
    FrameLayout old = layer;
    animateFolder(0f, 150, mode, () -> {
      if (old == layer) hide();
    });
  }

  void hide() {
    if (layer == null) return;
    if (transition != null) transition.cancel();
    transition = null;
    transitionProgress = 1f;
    clearDrag();
    if (opt("folderRemember") != 0) positions.put(id, position());
    else positions.remove(id);
    FrameLayout old = layer;
    layer = null;
    FlowEffects.setBackdropOwner(a, "folder", false);
    a.fme.cancel(old);
    a.fme.cancel(window);
    a.root.removeView(old);
    a.desktop.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
    closing = false;
    grid = null;
    window = null;
    number = null;
  }
}
