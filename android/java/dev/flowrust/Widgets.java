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
import java.io.*;
import java.util.*;
import java.util.function.*;
import org.json.*;

final class Widgets {
  Home a;
  AppWidgetHost host;
  AppWidgetManager wm;
  int id = -1, rebind, dropPage, dropX, dropY;
  Map<Integer, AppWidgetHostView> views = new HashMap<>();

  Widgets(Home a) {
    this.a = a;
    wm = AppWidgetManager.getInstance(a);
    host =
        new AppWidgetHost(a, 403) {
          @Override
          public void onAppWidgetRemoved(int widgetId) {
            if (Build.VERSION.SDK_INT >= 30) super.onAppWidgetRemoved(widgetId);
            if (views.remove(widgetId) != null) {
              a.dirtyLayout = true;
              a.main.removeCallbacks(a.debounce);
              a.main.postDelayed(a.debounce, 180);
            }
          }

          @Override
          protected void onProvidersChanged() {
            super.onProvidersChanged();
            if (a.ready && a.studio != null) a.studio.invalidateCatalog();
          }
        };
    id = a.store.getInt("pendingId", -1);
    rebind = a.store.getInt("rebind", 0);
    dropPage = a.store.getInt("widgetPage", a.page);
    dropX = a.store.getInt("widgetX", -1);
    dropY = a.store.getInt("widgetY", -1);
  }

  void start() {
    try {
      host.startListening();
    } catch (Exception ignored) {
    }
  }

  void stop() {
    try {
      host.stopListening();
    } catch (Exception ignored) {
    }
  }

  void packageRemoved(String pkg, UserHandle user) {
    // The views map contains only widgets mounted on the currently rendered pages. Query the
    // host's complete ID set so widgets on other pages are released as well.
    for (int widgetId : host.getAppWidgetIds()) {
      AppWidgetProviderInfo info;
      try {
        info = wm.getAppWidgetInfo(widgetId);
      } catch (RuntimeException ex) {
        continue;
      }
      boolean matches =
          info != null
              && info.provider != null
              && info.provider.getPackageName().equals(pkg)
              && user.equals(info.getProfile());
      // Some Android builds clear provider metadata before delivering the package callback.
      // In that case, the persisted item/provider pair is the remaining ownership record.
      if (info == null && !matches) {
        JSONArray items = a.state == null ? null : a.state.optJSONArray("items");
        for (int i = 0; items != null && i < items.length(); i++) {
          JSONObject item = items.optJSONObject(i);
          if (item != null
              && item.optString("key").equals("!widget:" + widgetId)
              && item.optString("provider").startsWith(pkg + "/")) {
            matches = true;
            break;
          }
        }
      }
      if (matches) release(widgetId);
    }
  }

  void release(int id) {
    if (id <= 0) return;
    views.remove(id);
    try {
      host.deleteAppWidgetId(id);
    } catch (Exception ignored) {
    }
  }

  void remember() {
    a.store
        .edit()
        .putInt("pendingId", id)
        .putInt("rebind", rebind)
        .putInt("widgetPage", dropPage)
        .putInt("widgetX", dropX)
        .putInt("widgetY", dropY)
        .apply();
  }

  void cancel() {
    release(id);
    id = -1;
    remember();
  }

  static boolean isWidget(JSONObject item) {
    String key = item.optString("key");
    return key.startsWith("!widget:")
        || Arrays.asList("!date", "!clock", "!battery", "!bar", "!pending").contains(key);
  }

  AppWidgetProviderInfo info(JSONObject item) {
    try {
      if (item.optString("key").startsWith("!widget:")) {
        int id = Integer.parseInt(item.optString("key").substring(8));
        AppWidgetHostView view = views.get(id);
        return view != null ? view.getAppWidgetInfo() : wm.getAppWidgetInfo(id);
      }
    } catch (RuntimeException ignored) {
    }
    return null;
  }

  boolean canConfigure(JSONObject item) {
    AppWidgetProviderInfo p = info(item);
    return p != null
        && p.configure != null
        && (Build.VERSION.SDK_INT < 28
            || (p.widgetFeatures & AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE) != 0);
  }

  void reconfigure(JSONObject item) {
    try {
      host.startAppWidgetConfigureActivityForResult(
          a, Integer.parseInt(item.optString("key").substring(8)), 0, 12, null);
    } catch (RuntimeException ex) {
      a.say("Widget setup unavailable");
    }
  }

  int[] limits(AppWidgetProviderInfo p, JSONObject it) {
    int w = it.optInt("w"), h = it.optInt("h");
    int minW = w, maxW = w, minH = h, maxH = h;
    float x = Math.max(1, a.grid.cellW(a.grid.getWidth())),
        y = Math.max(1, a.grid.getHeight() / (float) a.grid.r);
    if ((p.resizeMode & AppWidgetProviderInfo.RESIZE_HORIZONTAL) != 0) {
      minW =
          Math.min(
              w,
              Math.max(
                  1, (int) Math.ceil((p.minResizeWidth > 0 ? p.minResizeWidth : p.minWidth) / x)));
      maxW =
          Build.VERSION.SDK_INT >= 31 && p.maxResizeWidth > 0
              ? Math.max(w, (int) (p.maxResizeWidth / x))
              : a.grid.c;
    }
    if ((p.resizeMode & AppWidgetProviderInfo.RESIZE_VERTICAL) != 0) {
      minH =
          Math.min(
              h,
              Math.max(
                  1,
                  (int) Math.ceil((p.minResizeHeight > 0 ? p.minResizeHeight : p.minHeight) / y)));
      maxH =
          Build.VERSION.SDK_INT >= 31 && p.maxResizeHeight > 0
              ? Math.max(h, (int) (p.maxResizeHeight / y))
              : a.grid.r;
    }
    return new int[] {minW, minH, maxW, maxH};
  }

  void reveal(int itemId) {
    JSONArray items = a.state.optJSONArray("items");
    if (itemId == 0) itemId = items.optJSONObject(items.length() - 1).optInt("id");
    JSONObject placed = a.item(itemId);
    if (placed == null) return;
    a.page = placed.optInt("page");
    if (isWidget(placed) && !placed.optString("key").equals("!pending")) a.resizeOnLayout = itemId;
    a.render();
  }

  void pick(int existing) {
    a.studio.show(true, existing);
  }

  int[] span(AppWidgetProviderInfo p) {
    int width =
        Math.max(1, (int) a.grid.cellW(a.grid.getWidth() > 0 ? a.grid.getWidth() : a.width()));
    int height = Math.max(a.dp(64), a.grid.getHeight() / a.n("rows"));
    int w =
        Build.VERSION.SDK_INT >= 31 && p.targetCellWidth > 0
            ? p.targetCellWidth
            : (int) Math.ceil((p.minWidth + a.dp(8)) / (double) width);
    int h =
        Build.VERSION.SDK_INT >= 31 && p.targetCellHeight > 0
            ? p.targetCellHeight
            : (int) Math.ceil((p.minHeight + a.dp(8)) / (double) height);
    return new int[] {Math.min(a.n("cols"), Math.max(1, w)), Math.min(a.n("rows"), Math.max(1, h))};
  }

  void bind(AppWidgetProviderInfo p, int existing, int page, int x, int y) {
    try {
      if (id >= 0) cancel();
      rebind = existing;
      dropPage = page;
      dropX = x;
      dropY = y;
      id = host.allocateAppWidgetId();
      remember();
      if (wm.bindAppWidgetIdIfAllowed(id, p.getProfile(), p.provider, null)) configure();
      else
        a.startActivityForResult(
            new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, p.provider)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, p.getProfile()),
            10);
    } catch (Exception e) {
      cancel();
      a.say("Widget binding unavailable");
    }
  }

  void configure() {
    AppWidgetProviderInfo p = wm.getAppWidgetInfo(id);
    if (p == null) {
      cancel();
      return;
    }
    boolean optional =
        Build.VERSION.SDK_INT >= 31
            && (p.widgetFeatures & AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL) != 0
            && (p.widgetFeatures & AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE) != 0;
    if (p.configure != null && !optional)
      try {
        host.startAppWidgetConfigureActivityForResult(a, id, 0, 11, null);
        return;
      } catch (Exception ignored) {
        cancel();
        a.say("The provider could not open widget setup");
        return;
      }
    finish();
  }

  void result(int request, int result, Intent data) {
    if (request == 12 || id < 0) return;
    if (result != Activity.RESULT_OK) {
      cancel();
      return;
    }
    if (request == 10) configure();
    else if (request == 11) finish();
  }

  void finish() {
    AppWidgetProviderInfo p = wm.getAppWidgetInfo(id);
    if (p == null) {
      cancel();
      return;
    }
    int[] size = span(p);
    int w = size[0], h = size[1];
    String k = "!widget:" + id;
    JSONObject before = a.item(rebind);
    boolean ok =
        rebind > 0
            ? a.apply(
                "op",
                "bind",
                "id",
                rebind,
                "key",
                k,
                "provider",
                p.provider.flattenToString(),
                "title",
                p.loadLabel(a.pm))
            : a.apply(
                "op",
                "add",
                "key",
                k,
                "page",
                dropPage,
                "x",
                dropX,
                "y",
                dropY,
                "auto",
                dropX < 0,
                "w",
                w,
                "h",
                h,
                "provider",
                p.provider.flattenToString(),
                "title",
                p.loadLabel(a.pm));
    if (ok && before != null && before.optString("key").startsWith("!widget:")) {
      int old = Integer.parseInt(before.optString("key").substring(8));
      if (old != id) release(old);
    }
    if (!ok) release(id);
    id = -1;
    remember();
    if (ok) reveal(rebind);
  }

  View view(JSONObject it) {
    return isWidget(it) ? new WidgetFrame(a, it, content(it)) : null;
  }

  void updateBattery(TextView view) {
    String charge = view.getTag() == null ? "" : view.getTag().toString();
    String label =
        charge.isEmpty() ? "Battery" : (view.getWidth() < a.dp(104) ? "" : "Battery   ") + charge;
    if (!label.contentEquals(view.getText())) view.setText(label);
  }

  View content(JSONObject it) {
    String k = it.optString("key");
    switch (k) {
      case "!clock":
      case "!date":
        {
          boolean clock = k.equals("!clock");
          TextClock c = new TextClock(a);
          c.setFormat12Hour(clock ? "h:mm" : "EEE, d MMMM");
          c.setFormat24Hour(clock ? "HH:mm" : "EEE, d MMMM");
          c.setGravity(17);
          c.setTextColor(a.homeInk);
          c.setTypeface(Typeface.create("sans-serif-light", 0));
          c.setTextSize(clock ? 46 : 19);
          c.setMaxLines(1);
          if (!clock)
            c.addOnLayoutChangeListener(
                (v, l, t, r, b, ol, ot, or, ob) -> {
                  if (r - l == or - ol) return;
                  String format =
                      r - l < a.dp(110)
                          ? "d MMM"
                          : r - l < a.dp(182) ? "EEE, d MMM" : "EEE, d MMMM";
                  if (!format.contentEquals(c.getFormat12Hour())) {
                    c.setFormat12Hour(format);
                    c.setFormat24Hour(format);
                  }
                });
          c.setAutoSizeTextTypeUniformWithConfiguration(12, clock ? 52 : 23, 1, 2);
          if (a.on("shadow")) c.setShadowLayer(a.dp(3), 0, 1, 0x99000000);
          c.setOnClickListener(
              v ->
                  a.launch(
                      clock
                          ? new Intent("android.intent.action.SHOW_ALARMS")
                          : Intent.makeMainSelectorActivity(
                              Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR)));
          return c;
        }
      case "!battery":
        {
          TextView t = a.text("", 18, a.homeInk);
          t.setGravity(17);
          t.setBackground(
              a.shape(it.optInt("tint") != 0 ? alpha(it.optInt("tint"), 75) : 0x55000000, 22));
          t.setMaxLines(1);
          t.setAutoSizeTextTypeUniformWithConfiguration(
              9, 18, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
          t.post(
              new Runnable() {
                public void run() {
                  if (!t.isAttachedToWindow()) return;
                  int level =
                      a.getSystemService(BatteryManager.class)
                          .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
                  t.setTag((level < 0 || level > 100) ? "" : level + "%");
                  updateBattery(t);
                  t.postDelayed(this, 30000);
                }
              });
          t.addOnLayoutChangeListener(
              (v, l, top, r, b, ol, ot, or, ob) -> {
                if (r - l != or - ol) updateBattery(t);
              });
          t.setOnClickListener(v -> a.launch(new Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)));
          return t;
        }
      case "!bar":
        {
          LinearLayout bar = a.searchBar();
          // A one-cell bar still opens search. The extra action reappears when widened.
          bar.setLongClickable(false);
          bar.setContentDescription("Search");
          bar.addOnLayoutChangeListener(
              (v, l, t, r, b, ol, ot, or, ob) -> {
                int width = r - l;
                if (width == or - ol) return;
                boolean small = width < a.dp(112);
                for (int i = 0; i < bar.getChildCount(); i++) {
                  View part = bar.getChildAt(i);
                  if (i == 0) {
                    part.setVisibility(small ? View.GONE : View.VISIBLE);
                  } else if (i == 1 && part instanceof TextView) {
                    ((TextView) part).setText(width < a.dp(235) ? "Search" : "Search apps or web");
                    part.setPadding(small ? 0 : a.dp(12), 0, 0, 0);
                  } else if (i > 1) part.setVisibility(small ? View.GONE : View.VISIBLE);
                }
                if (a.n("barStyle") == 0) {
                  bar.getChildAt(0).setVisibility(View.VISIBLE);
                  bar.getChildAt(0).setClickable(bar.isClickable() && !small);
                  bar.getChildAt(0).setContentDescription(small ? "Search" : "Open app drawer");
                }
              });
          return bar;
        }
    }
    if (!k.startsWith("!widget:") && !k.equals("!pending")) return null;
    if (k.startsWith("!widget:"))
      try {
        int widgetId = Integer.parseInt(k.substring(8));
        AppWidgetHostView v = views.get(widgetId);
        AppWidgetProviderInfo p = v == null ? wm.getAppWidgetInfo(widgetId) : v.getAppWidgetInfo();
        if (p != null) {
          if (v == null) {
            v = host.createView(a, widgetId, p);
            views.put(widgetId, v);
          }
          if (v.getParent() != null) ((ViewGroup) v.getParent()).removeView(v);
          return v;
        }
      } catch (Exception ignored) {
      }
    return a.button("Reconnect " + it.optString("title"), a.homeInk, () -> pick(it.optInt("id")));
  }
}
