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
import java.util.function.*;
import org.json.*;

final class Ui {
  final Home a;
  int home, drawerDeep, drawer, drawerCard, drawerAccent, drawerInk, drawerMuted, selection, deep, scrim;

  Ui(Home host) {
    a = host;
  }

  int argb(JSONObject o, String key) {
    return o.optInt(key) | 0xff000000;
  }

  JSONObject palette(String area) {
    if (Build.VERSION.SDK_INT < 31)
      return a.call(
          "op", "palette", "area", area, "dark", a.dark,
          "palette", a.n("palette"), "homeTone", a.n("homeTone"),
          "drawerTone", a.n("drawerTone"), "theme", a.n("theme"));
    boolean d = a.dark;
    return a.call(
        "op",
        "palette",
        "area",
        area,
        "dark",
        d,
        "palette", a.n("palette"),
        "homeTone", a.n("homeTone"),
        "drawerTone", a.n("drawerTone"),
        "theme", a.n("theme"),
        "dynamic",
        true,
        "base",
        a.getColor(d ? android.R.color.system_neutral2_900 : android.R.color.system_neutral2_10),
        "raised",
        a.getColor(d ? android.R.color.system_accent2_800 : android.R.color.system_accent2_100),
        "accent",
        a.getColor(d ? android.R.color.system_accent1_300 : android.R.color.system_accent1_700),
        "deep",
        a.getColor(android.R.color.system_accent1_800),
        "selected",
        a.getColor(d ? android.R.color.system_accent1_700 : android.R.color.system_accent1_200));
  }

  void refresh() {
    JSONObject s = palette("settings"), h = palette("home"), d = palette("drawer");
    a.bg = argb(s, "base");
    a.card = argb(s, "surface");
    selection = argb(s, "selection");
    if (a.on("followAccent")) a.accent = argb(s, "accent");
    a.ink = a.dark ? 0xfff9f9ff : 0xff161b28;
    a.muted = a.dark ? 0xffc4c7da : 0xff505769;
    // Semantic scrim token: retain a neutral dark veil in both themes while
    // allowing light surfaces to avoid the blue-black tint used by the old overlay.
    scrim = a.dark ? Color.BLACK : 0xff182033;
    deep = argb(h, "deep");
    home = argb(h, "accent");
    drawerDeep = argb(d, "deep");
    drawer = argb(d, "base");
    drawerCard = argb(d, "surface");
    drawerAccent = argb(d, "accent");
    drawerInk = Color.luminance(drawerDeep) > .40f ? 0xff151a26 : 0xfff8f9ff;
    drawerMuted = alpha(drawerInk, 74);
  }

  ImageView icon(int res, int color) {
    ImageView i = new ImageView(a);
    i.setImageResource(res);
    if (color != 0) i.setImageTintList(ColorStateList.valueOf(color));
    i.setScaleType(ImageView.ScaleType.FIT_CENTER);
    return i;
  }

  ImageView tool(int res, String name, int tint, Runnable act) {
    ImageView i = icon(res, tint);
    i.setContentDescription(name);
    int p = a.dp(11);
    i.setPadding(p, p, p, p);
    ripple(i, 28);
    i.setOnClickListener(v -> act.run());
    return i;
  }

  void ripple(View view, int radius) {
    view.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(alpha(a.accent, 18)), null, a.shape(Color.WHITE, radius)));
  }

  GradientDrawable corners(int c, int top, int bot) {
    GradientDrawable g = a.shape(c, 0);
    float u = a.dp(top), b = a.dp(bot);
    g.setCornerRadii(new float[] {u, u, u, u, b, b, b, b});
    return g;
  }

  TextView center(String label, int sp, int color) {
    TextView t = a.text(label, sp, color);
    t.setGravity(17);
    return t;
  }

  LinearLayout.LayoutParams lp(int w, int h, int left, int top, int right, int bottom) {
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
    p.setMargins(a.dp(left), a.dp(top), a.dp(right), a.dp(bottom));
    return p;
  }

  View handle() {
    FrameLayout f = new FrameLayout(a);
    View dash = new View(a);
    dash.setBackground(a.shape(alpha(a.ink, 47), 10));
    f.addView(dash, new FrameLayout.LayoutParams(a.dp(24), a.dp(4), 17));
    return f;
  }

  EditText search(LinearLayout parent, String hint, int bg, Consumer<String> changed) {
    LinearLayout row = a.line(false);
    row.setBackground(a.shape(bg, 36));
    ImageView lens = a.art.symbol("search", a.muted);
    row.addView(lens, lp(a.dp(19), a.dp(19), 19, 0, 14, 0));
    EditText input = new EditText(a);
    input.setSingleLine(true);
    input.setHint(hint);
    input.setHintTextColor(alpha(a.muted, 80));
    input.setTextColor(a.ink);
    input.setTextSize(16);
    input.setBackground(null);
    input.setPadding(0, 0, 0, 0);
    input.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
    a.weight(row, input);
    ImageView cross =
        tool(R.drawable.ic_gm_close_24, "Clear search", a.ink, () -> input.setText(""));
    row.addView(cross, a.dp(46), a.dp(46));
    cross.setVisibility(View.INVISIBLE);
    input.addTextChangedListener(
        new TextWatcher() {
          public void afterTextChanged(Editable s) {
            cross.setVisibility(s.length() == 0 ? View.INVISIBLE : View.VISIBLE);
            changed.accept(s.toString().trim().toLowerCase(Locale.ROOT));
          }

          public void beforeTextChanged(CharSequence s, int p, int n, int m) {}

          public void onTextChanged(CharSequence s, int p, int n, int m) {}
        });
    input.setOnEditorActionListener(
        (v, i, e) -> {
          a.getSystemService(InputMethodManager.class)
              .hideSoftInputFromWindow(input.getWindowToken(), 0);
          return true;
        });
    parent.addView(row, lp(F, a.dp(51), 17, 0, 17, 10));
    return input;
  }

  int iconFor(String s) {
    switch (s) {
      case "Folder style":
        return R.drawable.ic_palette;
      case "Make first":
      case "Bring forward":
        return R.drawable.ic_up;
      case "Move back":
        return R.drawable.ic_down;
      case "Organize":
      case "Sort by name":
        return R.drawable.ic_sort;
      case "Move to home screen":
        return R.drawable.ic_pref_default_home;
      case "Remove from folder":
        return R.drawable.ic_gm_close_24;
      case "Add to folder":
      case "Merge folders":
      case "New folder":
        return R.drawable.ic_pref_folder;
      case "Rename":
        return R.drawable.ic_pen;
      case "Edit label":
        return R.drawable.ic_pen;
      case "Resize":
        return R.drawable.ic_resize;
      case "Padding":
        return R.drawable.ic_inset;
      case "Custom color":
        return R.drawable.ic_palette;
      case "Move to page":
        return R.drawable.ic_move;
      case "Move to next dock":
        return R.drawable.ic_move;
      case "Bring to front":
        return R.drawable.ic_stack;
      case "More options":
        return R.drawable.ic_overflow;
      case "Configure":
        return R.drawable.ic_materialicon_settings_24dp;
      case "Reconnect":
        return R.drawable.ic_widget;
      case "Widgets":
        return R.drawable.ic_widget;
      case "Manage widgets":
        return R.drawable.ic_manage;
      case "App options & shortcuts":
        return R.drawable.ic_pin;
      case "Alphabetical":
        return R.drawable.ic_sort;
      case "Swipe up action":
        return R.drawable.ic_up;
      case "Swipe down action":
        return R.drawable.ic_down;
      case "Frequent":
        return R.drawable.ic_fire;
      case "New & updated":
        return R.drawable.ic_update;
      case "Home screen":
      case "Desktop previews":
      case "Desktop pages":
        return R.drawable.ic_pref_desktop;
      case "App drawer":
      case "App drawer settings":
      case "Drawer groups":
        return R.drawable.ic_pref_drawer;
      case "Folders":
      case "Open folder":
        return R.drawable.ic_pref_folder;
      case "Search":
        return R.drawable.ic_pref_appsearch;
      case "Cards":
        return R.drawable.ic_pref_cards;
      case "Themes":
        return R.drawable.ic_pref_themes;
      case "Look & feel":
      case "Change icon":
        return R.drawable.ic_pref_lookfeel;
      case "Motion & menus":
        return R.drawable.ic_move;
      case "Gestures & inputs":
        return R.drawable.ic_gesture_home;
      case "Notification badges":
        return R.drawable.ic_pref_badges;
      case "Backup & restore":
        return R.drawable.ic_pref_importsave;
      case "Dock":
        return R.drawable.ic_dock;
      case "Select default launcher":
      case "Add to home screen":
        return R.drawable.ic_pref_default_home;
      case "Flow settings":
        return R.drawable.ic_materialicon_settings_24dp;
      case "Recent":
        return R.drawable.ic_clock;
      case "Select apps to add":
      case "Select apps":
        return R.drawable.ic_plus;
      case "Remove":
      case "Uninstall":
        return R.drawable.ic_gm_close_24;
      case "App info":
      case "Flow Rust":
        return R.drawable.ic_pref_info;
      default:
        return R.drawable.ic_list;
    }
  }

  void options(String title, List<String> names, int selected, IntConsumer pick) {
    a.panels.close();
    Dialog dialog = new Dialog(a, a.panels.theme());
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
    LinearLayout body = a.line(true);
    body.setBackground(corners(a.bg, 28, 0));
    body.addView(handle(), F, a.dp(21));
    TextView heading = a.text(title, 22, a.ink);
    heading.setTypeface(Typeface.create("sans-serif-medium", 0));
    heading.setMaxLines(2);
    body.addView(heading, lp(F, W, 24, 4, 20, 14));
    ListView menu = new ListView(a);
    menu.setDivider(null);
    menu.setSelector(new ColorDrawable(Color.TRANSPARENT));
    menu.setFastScrollEnabled(names.size() > 22);
    menu.setAdapter(
        new BaseAdapter() {
          public int getCount() {
            return names.size();
          }

          public Object getItem(int n) {
            return names.get(n);
          }

          public long getItemId(int i) {
            return i;
          }

          public View getView(int n, View old, ViewGroup parent) {
            String name = names.get(n);
            boolean current = n == selected;
            int color =
                current
                    ? a.accent
                    : (name.equals("Remove") || name.equals("Uninstall"))
                        ? (a.dark ? 0xffffa191 : 0xffad2525)
                        : a.ink;
            LinearLayout row = a.line(false);
            row.setPadding(a.dp(14), a.dp(8), a.dp(12), a.dp(8));
            row.setMinimumHeight(a.dp(50));
            if (current) row.setBackground(a.shape(alpha(a.accent, 16), 20));
            else ripple(row, 20);
            if (names.size() <= 15) {
              ImageView icon = icon(iconFor(name), current ? a.accent : a.muted);
              row.addView(icon, lp(a.dp(21), a.dp(21), 0, 0, 17, 0));
            }
            TextView label = a.text(name, 16, color);
            label.setMaxLines(2);
            label.setEllipsize(TextUtils.TruncateAt.END);
            a.weight(row, label);
            if (current) row.addView(icon(R.drawable.ic_tick, a.accent), a.dp(22), a.dp(22));
            return row;
          }
        });
    menu.setOnItemClickListener(
        (list, v, n, id) -> {
          a.panels.close();
          pick.accept(n);
        });
    body.addView(
        menu, lp(F, Math.min((int) (a.height() * .64), a.dp(51) * names.size()), 10, 0, 10, 18));
    dialog.setContentView(body);
    Window win = dialog.getWindow();
    win.setBackgroundDrawable(new ColorDrawable(0));
    win.setGravity(Gravity.BOTTOM);
    win.setDimAmount(.38f);
    win.setWindowAnimations(a.ms(100) == 0 ? 0 : android.R.style.Animation_InputMethod);
    dialog.setCanceledOnTouchOutside(true);
    a.panels.active = dialog;
    dialog.show();
    win.setLayout(F, W);
  }
}
