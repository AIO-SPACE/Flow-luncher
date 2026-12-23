package dev.flowrust;

import static dev.flowrust.Home.*;

import android.app.*;
import android.content.*;
import android.content.pm.*;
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
import java.util.*;
import java.util.function.*;
import org.json.*;

public class Home extends Activity {
  static {
    System.loadLibrary("flowrust");
  }

  static native String dispatch(String request);
  static native String dispatchDelta(
      int code, int id, int page, int x, int y, int w, int h, long expectedRevision);

  static final int F = -1, W = -2;
  static final String SELF = "dev.flowrust.home";

  static JSONObject obj(Object... a) {
    JSONObject o = new JSONObject();
    try {
      for (int i = 0; i < a.length; i += 2) o.put((String) a[i], a[i + 1]);
    } catch (JSONException ex) {
      throw new IllegalArgumentException(ex);
    }
    return o;
  }

  static ArrayList<String> strings(JSONArray arr) {
    ArrayList<String> a = new ArrayList<>();
    if (arr != null) for (int i = 0; i < arr.length(); i++) a.add(arr.optString(i));
    return a;
  }

  static String pkg(String k) {
    return k.split("/", 2)[0];
  }

  static int alpha(int color, int percent) {
    return (color & 0xffffff) | (255 * percent / 100) << 24;
  }

  JSONObject state, schema, p;
  SharedPreferences store;
  int page, dockPage, bg, card, ink, muted, accent, homeInk;
  boolean dark, ready, visible, dockSuppressed;
  LinearLayout desktop;
  FrameLayout root;
  Cells grid, dock;
  FrameLayout pageSlot, dockSlot;
  PageMarker marker;
  final Folders folders = new Folders(this);
  final FlowMotion fme = new FlowMotion(this);
  FlowPerformance performance;
  final PageMotion motion = new PageMotion(this);
  boolean dirtyLayout, intercepted, resumedOnce, launcherCallbackRegistered, seedPending;
  boolean catalogScanning, catalogLoaded;
  // Catalog work runs off the UI thread. The generation is volatile for cheap loop checks;
  // catalogLock also serializes the final Rust publish against starting/cancelling a scan.
  volatile int catalogRequest;
  final Object catalogLock = new Object();
  HandlerThread catalogThread;
  Handler catalogHandler;
  long seedRevision;
  View origin;
  Panels panels;
  Drawer drawer;
  Finder finder;
  Widgets widgets;
  QuickMenu quick;
  WidgetResize resize;
  int resizeOnLayout;
  Art art;
  Touch touch;
  Ui ui;
  Studio studio;
  Preferences preferences;
  LinkedHashMap<String, LauncherActivityInfo> apps = new LinkedHashMap<>();
  Map<String, String> names = new HashMap<>();
  LauncherApps launcher;
  PackageManager pm;
  String lastBackup = "";
  final Handler main = new Handler(Looper.getMainLooper());
  final Runnable debounce =
      () -> {
        if (ready
            && visible
            && resize == null
            && !quick.showing()
            && !touch.dragging
            && !drawer.open
            && !studio.open
            && !finder.showing()
            && !preferences.showing()
            && !folders.showing()) render();
      };

  JSONObject call(Object... args) {
    try {
      JSONObject o = new JSONObject(dispatch(obj(args).toString()));
      if (o.has("error")) say(o.optString("error"));
      return o;
    } catch (Exception e) {
      android.util.Log.e("Flow", "Engine error", e);
      say("Unable to read layout");
      return obj("error", "invalid");
    }
  }

  boolean apply(Object... args) {
    JSONObject result = call(args).optJSONObject("state");
    if (result == null) return false;
    if (args.length > 1 && !"used".equals(args[1])) dirtyLayout = true;
    state = result;
    p = state.optJSONObject("prefs");
    store.edit().putString("layout", state.toString()).apply();
    page = Math.max(0, Math.min(page, pages() - 1));
    dockPage = Math.min(dockPage, n("docks") - 1);
    return true;
  }

  boolean change(Object... args) {
    if (!apply(args)) return false;
    String op = args.length > 1 ? String.valueOf(args[1]) : "";
    finishChange(op);
    return true;
  }

  /** Apply a compact, revision-checked delta without building a JSON request in Java. */
  boolean applyDelta(int code, int id, int targetPage, int x, int y, int w, int h) {
    try {
      JSONObject result =
          new JSONObject(
              dispatchDelta(
                  code, id, targetPage, x, y, w, h,
                  state == null ? 0 : state.optLong("revision", 0)));
      if (result.has("error")) {
        say(result.optString("error"));
        return false;
      }
      JSONObject committed = result.optJSONObject("state");
      if (committed == null) return false;
      state = committed;
      p = state.optJSONObject("prefs");
      store.edit().putString("layout", state.toString()).apply();
      dirtyLayout = true;
      return true;
    } catch (Exception ex) {
      android.util.Log.e("Flow", "Could not apply engine delta", ex);
      say("Unable to apply this change");
      return false;
    }
  }

  boolean moveDelta(int id, int targetPage, int x, int y) {
    if (!applyDelta(1, id, targetPage, x, y, 0, 0)) return false;
    finishChange("move");
    return true;
  }

  boolean resizeDelta(int id, int x, int y, int w, int h) {
    if (!applyDelta(2, id, 0, x, y, w, h)) return false;
    finishChange("resize");
    return true;
  }

  /** Commit related State mutations through one JNI call and one Rust transaction. */
  boolean changeBatch(Object[]... commands) {
    if (commands == null || commands.length == 0 || commands.length > 64) return false;
    try {
      JSONArray operations = new JSONArray();
      for (Object[] command : commands) operations.put(obj(command));
      JSONObject result = call(
          "op", "batch", "operations", operations,
          "expectedRevision", state == null ? 0 : state.optLong("revision", 0));
      JSONObject committed = result.optJSONObject("state");
      if (committed == null) return false;
      state = committed;
      p = state.optJSONObject("prefs");
      store.edit().putString("layout", state.toString()).apply();
      dirtyLayout = true;
      finishChange("batch");
      return true;
    } catch (Exception ex) {
      android.util.Log.e("Flow", "Could not create batch transaction", ex);
      say("Unable to apply these settings");
      return false;
    }
  }

  private void finishChange(String op) {
    if (preferences != null && preferences.showing()) {
      preferences.pendingRender = true;
      int oldBg = bg, oldAccent = accent, oldCard = card;
      int oldDrawer = ui.drawer, oldDrawerDeep = ui.drawerDeep, oldDrawerAccent = ui.drawerAccent;
      colors();
      if (bg != oldBg || accent != oldAccent || card != oldCard
          || ui.drawer != oldDrawer || ui.drawerDeep != oldDrawerDeep
          || ui.drawerAccent != oldDrawerAccent) preferences.draw(preferences.area);
      else preferences.refresh();
      refreshPerformanceSurface();
    } else if (isIncrementalWorkspaceOperation(op) && reconcileWorkspace()) {
      // The Rust state was committed atomically. Retain views and widget hosts by stable ID.
      dirtyLayout = false;
    } else render();
  }

  boolean isIncrementalWorkspaceOperation(String op) {
    return op.equals("add") || op.equals("move") || op.equals("remove")
        || op.equals("front") || op.equals("bulk") || op.equals("reorder")
        || op.equals("rename") || op.equals("widgetStyle") || op.equals("resize")
        || op.equals("prunePackage");
  }

  boolean reconcileWorkspace() {
    if (!ready || grid == null || desktop == null || !grid.isAttachedToWindow()
        || drawer.open || studio.open || finder.showing() || folders.showing()
        || preferences.showing() || quick.showing() || resize != null) return false;
    java.util.HashMap<Integer, CellEntry> reuse = new java.util.HashMap<>();
    grid.cacheViews(reuse);
    if (dock != null) dock.cacheViews(reuse);
    grid.reconcile(reuse);
    if (dock != null) dock.reconcile(reuse);
    // Items removed from the committed Rust snapshot are the only views left in this map.
    // Remove them after both surfaces reconcile so cross-surface moves can reuse their views.
    for (CellEntry stale : reuse.values()) {
      if (stale.view.getParent() instanceof ViewGroup)
        ((ViewGroup) stale.view.getParent()).removeView(stale.view);
      if (stale.view instanceof WidgetFrame) ((WidgetFrame) stale.view).detachContent();
    }
    motion.clearSpare();
    grid.requestLayout();
    if (dock != null) dock.requestLayout();
    desktop.invalidate();
    return true;
  }

  static final class CellEntry {
    final JSONObject spec;
    final View view;
    CellEntry(JSONObject item, View child) {
      spec = item;
      view = child;
    }
  }

  int ms(int base) {
    if (on("reduce") || !android.animation.ValueAnimator.areAnimatorsEnabled()) return 0;
    float profileScale = performance == null ? 1f : performance.motionScale();
    float intensity = Math.max(0f, Math.min(1.5f, n("animationIntensity") / 100f));
    if (profileScale == 0f || intensity == 0f) return 0;
    float speed = new float[] {1.35f, 1f, .67f, 0f}[Math.max(0, Math.min(3, n("speed")))];
    return Math.max(0, Math.round(base * speed * profileScale * intensity));
  }

  void refreshPerformanceSurface() {
    if (!ready || performance == null) return;
    if (drawer != null && drawer.open) drawer.refreshSurface();
    if (folders != null && folders.showing()) folders.refreshSurface();
    if (preferences != null && preferences.showing()) preferences.refreshSurface();
    performance.syncFrameMetrics();
    FlowEffects.refresh(this);
  }

  int folderOpt(JSONObject item, String key) {
    JSONObject opts = item.optJSONObject("folder");
    return opts == null ? n(key) : opts.optInt(key, n(key));
  }

  int n(String k) {
    return p.optInt(k);
  }

  boolean on(String k) {
    return n(k) != 0;
  }

  String gestureAction(String key, String app) {
    JSONObject gestures = state.optJSONObject("gestures");
    String specific = gestures == null ? "" : gestures.optString(key + "@" + app, "");
    String generic = gestures == null ? "" : gestures.optString(key, "");
    return call("op", "action", "key", key, "specific", specific, "generic", generic)
        .optString("action", "!none");
  }

  JSONObject pageTarget(int current, int delta, boolean hot) {
    // Page navigation is a pure calculation. Pass the committed settings so Rust can handle
    // the hot gesture path without acquiring the persistent-state mutex.
    return call(
        "op", "page", "page", current, "delta", delta, "dock", hot,
        "pages", pages(), "docks", n("docks"), "loop", n("loop"), "dockLoop", n("dockLoop"));
  }

  int pages() {
    return state.optInt("pages");
  }

  int def() {
    return state.optInt("default_page");
  }

  void say(String s) {
    Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
  }

  static final int TICK = 0, HOLD = 1, ACCEPT = 2, BLOCK = 3;
  long lastPulse;

  void pulse(int kind) {
    if (!ready || !on("vibrate") || n("hapticMode") == 0 || root == null) return;
    long now = SystemClock.uptimeMillis();
    int style = Math.max(0, n("hapticMode") - 1);
    if (now - lastPulse < (kind == TICK ? (style == 0 ? 94 : 48) : 30)) return;
    int h = HapticFeedbackConstants.CLOCK_TICK;
    if (kind == HOLD)
      h = style == 0 ? HapticFeedbackConstants.CONTEXT_CLICK : HapticFeedbackConstants.LONG_PRESS;
    else if (kind == TICK && style == 2) h = HapticFeedbackConstants.CONTEXT_CLICK;
    else if (kind == TICK && style == 0 && Build.VERSION.SDK_INT >= 27)
      h = HapticFeedbackConstants.TEXT_HANDLE_MOVE;
    else if (kind == ACCEPT || kind == BLOCK) {
      h =
          Build.VERSION.SDK_INT >= 30
              ? (kind == ACCEPT ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.REJECT)
              : (kind == ACCEPT
                  ? HapticFeedbackConstants.CONTEXT_CLICK
                  : HapticFeedbackConstants.LONG_PRESS);
      if (style == 0) h = HapticFeedbackConstants.CLOCK_TICK;
    }
    lastPulse = now;
    root.performHapticFeedback(h);
  }

  int dp(float f) {
    return Math.round(getResources().getDisplayMetrics().density * f);
  }

  int width() {
    return root.getWidth() > 0 ? root.getWidth() : getResources().getDisplayMetrics().widthPixels;
  }

  int height() {
    return root.getHeight() > 0
        ? root.getHeight()
        : getResources().getDisplayMetrics().heightPixels;
  }

  GradientDrawable shape(int c, int r) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(c);
    d.setCornerRadius(dp(r));
    return d;
  }

  LinearLayout line(boolean vertical) {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(vertical ? 1 : 0);
    l.setGravity(Gravity.CENTER_VERTICAL);
    return l;
  }

  TextView text(String s, int size, int c) {
    TextView t = new TextView(this);
    t.setText(s);
    t.setTextSize(size);
    t.setTextColor(c);
    t.setGravity(Gravity.CENTER_VERTICAL);
    return t;
  }

  TextView button(String s, int c, Runnable a) {
    TextView t = text(s, 15, c);
    t.setGravity(17);
    t.setTypeface(Typeface.create("sans-serif-medium", 0));
    t.setBackground(
        new RippleDrawable(ColorStateList.valueOf(alpha(c, 15)), null, shape(Color.WHITE, 22)));
    t.setOnClickListener(v -> a.run());
    t.setPadding(dp(13), 0, dp(13), 0);
    t.setMinHeight(dp(48));
    return t;
  }

  void weight(LinearLayout l, View v) {
    l.addView(
        v,
        l.getOrientation() == 1
            ? new LinearLayout.LayoutParams(F, 0, 1)
            : new LinearLayout.LayoutParams(0, F, 1));
  }

  void keyboard(View v, boolean show) {
    InputMethodManager im = getSystemService(InputMethodManager.class);
    if (show) {
      v.requestFocus();
      v.postDelayed(() -> im.showSoftInput(v, 0), 120);
    } else im.hideSoftInputFromWindow(root.getWindowToken(), 0);
  }

  String title(String k) {
    String base = names.getOrDefault(k, k);
    if (k.equals("!settings")) return "Flow";
    if (k.startsWith("!")) {
      JSONArray a = schema.optJSONArray("actions");
      for (int i = 0; i < a.length(); i++) {
        JSONArray t = a.optJSONArray(i);
        if (t.optString(0).equals(k)) return t.optString(1);
      }
      if (k.startsWith("!page:")) {
        try {
          return "Page " + (1 + Integer.parseInt(k.substring(6)));
        } catch (Exception ignored) {
          return "Page";
        }
      }
      return "Shortcut";
    }
    return state.optJSONObject("names").optString(k, base);
  }

  /** Discover installed launch activities away from the UI thread. The workspace is already
   * rendered from the persisted snapshot before this work starts. Older scans are discarded. */
  void scanAsync(String packageName, boolean add) {
    if (launcher == null || isFinishing()) return;
    if (catalogThread == null) {
      catalogThread = new HandlerThread("FlowAppCatalog");
      catalogThread.start();
      catalogHandler = new Handler(catalogThread.getLooper());
    }
    final int request;
    synchronized (catalogLock) {
      request = ++catalogRequest;
      catalogScanning = true;
    }
    catalogHandler.post(() -> {
      LinkedHashMap<String, LauncherActivityInfo> found = new LinkedHashMap<>();
      HashMap<String, String> labels = new HashMap<>();
      JSONArray catalog = new JSONArray();
      boolean catalogComplete = true;
      try {
        for (LauncherActivityInfo info :
            launcher.getActivityList(null, android.os.Process.myUserHandle())) {
          if (request != catalogRequest) return;
          String key = info.getComponentName().flattenToString();
          if (pkg(key).equals(SELF)) continue;
          String label;
          try {
            label = info.getLabel().toString().trim();
          } catch (RuntimeException ex) {
            label = info.getComponentName().getClassName();
          }
          found.put(key, info);
          labels.put(key, label);
          long update = info.getFirstInstallTime();
          try {
            update = pm.getPackageInfo(pkg(key), 0).lastUpdateTime;
          } catch (Exception ignored) {
          }
          catalog.put(obj(
              "key", key,
              "name", label,
              "updated", update,
              "category", info.getApplicationInfo().category));
        }
      } catch (RuntimeException ex) {
        catalogComplete = false;
        android.util.Log.w("Flow", "App catalog scan failed", ex);
      }
      if (!catalogComplete || request != catalogRequest) {
        if (request == catalogRequest) main.post(() -> {
          if (request == catalogRequest) catalogScanning = false;
        });
        return;
      }
      String engineError = "";
      synchronized (catalogLock) {
        // Do not let an older scan publish after a newer scan has been requested.
        if (request != catalogRequest) return;
        try {
          JSONObject response =
              new JSONObject(dispatch(obj("op", "apps", "apps", catalog).toString()));
          engineError = response.optString("error", "");
        } catch (Exception ex) {
          android.util.Log.e("Flow", "Could not update Rust app catalog", ex);
          engineError = "App catalog update failed";
        }
      }
      final String appError = engineError;
      main.post(() -> {
        if (!ready || request != catalogRequest || isFinishing()) return;
        catalogScanning = false;
        if (!appError.isEmpty()) {
          say(appError);
          return;
        }
        catalogLoaded = true;
        apps.clear();
        apps.putAll(found);
        names.clear();
        names.putAll(labels);
        art.clear();
        studio.invalidateCatalog();
        if (seedPending) {
          if (state.optLong("revision", 0) == seedRevision)
            apply("op", "seed", "seed", seed());
          seedPending = false;
        }
        if (add && on("autoadd") && !on("locked") && !packageName.isEmpty()) {
          for (String key : apps.keySet()) {
            if (pkg(key).equals(packageName)) {
              if (!workspaceContains(key))
                apply("op", "add", "key", key, "page", page, "auto", true);
              break;
            }
          }
        }
        if (drawer.open) drawer.reload();
        if (finder.showing()) finder.reload();
        else if (!drawer.open) render();
      });
    });
  }

  boolean workspaceContains(String key) {
    JSONArray items = state == null ? null : state.optJSONArray("items");
    if (items == null) return false;
    for (int i = 0; i < items.length(); i++) {
      JSONObject item = items.optJSONObject(i);
      if (item == null) continue;
      if (key.equals(item.optString("key"))) return true;
      JSONArray members = item.optJSONArray("members");
      if (members != null)
        for (int j = 0; j < members.length(); j++)
          if (key.equals(members.optString(j))) return true;
    }
    return false;
  }

  String find(Intent intent, String... words) {
    try {
      ResolveInfo ri = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
      if (ri != null)
        for (String k : apps.keySet()) if (pkg(k).equals(ri.activityInfo.packageName)) return k;
    } catch (Exception ignored) {
    }
    for (String w : words)
      for (String k : apps.keySet())
        if ((pkg(k) + " " + names.get(k)).toLowerCase(Locale.ROOT).contains(w)) return k;
    return "";
  }

  JSONObject seed() {
    JSONArray d = new JSONArray();
    d.put(find(new Intent(Intent.ACTION_DIAL), "dialer", "phone"));
    d.put(
        find(
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING),
            "messag",
            "mms"));
    String maps =
        find(
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MAPS),
            "maps",
            "music");
    d.put(maps.isEmpty() ? "!drawer" : maps);
    d.put(
        find(
            new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.org")),
            "chrome",
            "browser",
            "firefox"));
    d.put(find(new Intent("android.media.action.STILL_IMAGE_CAMERA"), "camera"));
    return obj(
        "dock",
        d,
        "email",
        find(new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")), "gmail", "email"),
        "gallery",
        find(new Intent(Intent.ACTION_VIEW).setType("image/*"), "gallery", "photos"),
        "market",
        find(
            new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=dev.flowrust")),
            "vending",
            "store"));
  }

  final LauncherApps.Callback updates =
      new LauncherApps.Callback() {
        void changed(String packageName, boolean add) {
          if (!ready) return;
          scanAsync(packageName == null ? "" : packageName, add);
        }

        public void onPackageAdded(String s, UserHandle u) {
          changed(s, true);
        }

        public void onPackageRemoved(String s, UserHandle u) {
          if (ready) {
            widgets.packageRemoved(s, u);
            change("op", "prunePackage", "package", s);
          }
          changed(s, false);
        }

        public void onPackageChanged(String s, UserHandle u) {
          changed(s, false);
        }

        public void onPackagesAvailable(String[] s, UserHandle u, boolean b) {
          changed("", false);
        }

        public void onPackagesUnavailable(String[] s, UserHandle u, boolean b) {
          changed("", false);
        }
      };

  @Override
  public void onCreate(Bundle b) {
    super.onCreate(b);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER);
    if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
    root = new FrameLayout(this);
    root.setClipToPadding(false);
    root.setOnApplyWindowInsetsListener(
        (v, i) -> {
          if (Build.VERSION.SDK_INT >= 30) {
            Insets bars =
                i.getInsets(
                    WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout()
                        | WindowInsets.Type.ime());
            root.setPadding(bars.left, bars.top, bars.right, bars.bottom);
          } else
            root.setPadding(
                i.getSystemWindowInsetLeft(),
                i.getSystemWindowInsetTop(),
                i.getSystemWindowInsetRight(),
                i.getSystemWindowInsetBottom());
          if (drawer != null && drawer.open) drawer.fit();
          return i;
        });
    setContentView(root);
    pm = getPackageManager();
    launcher = getSystemService(LauncherApps.class);
    store = getSharedPreferences("flow", 0);
    schema = call("op", "schema");
    String savedLayout = store.getString("layout", "");
    boolean seedAfterCatalog = savedLayout.isEmpty();
    JSONObject emptySeed = obj(
        "dock", new JSONArray(), "email", "", "gallery", "", "market", "");
    if (!apply("op", "boot", "data", savedLayout, "seed", emptySeed)) {
      store.edit().putString("recovery", savedLayout).apply();
      apply("op", "reset", "seed", emptySeed);
      seedAfterCatalog = true;
    }
    page = def();
    ui = new Ui(this);
    studio = new Studio(this);
    touch = new Touch(this);
    art = new Art(this);
    drawer = new Drawer(this);
    finder = new Finder(this);
    panels = new Panels(this);
    preferences = new Preferences(this, panels);
    quick = new QuickMenu(this);
    widgets = new Widgets(this);
    // Start device-aware quality policy only after Activity/window and surface owners exist.
    performance = new FlowPerformance(this);
    Badges.refresh =
        () -> {
          main.removeCallbacks(debounce);
          main.postDelayed(debounce, 400);
        };
    ready = true;
    render();
    special(getIntent());
    seedPending = seedAfterCatalog;
    seedRevision = state.optLong("revision", 0);
    scanAsync("", false);
  }

  void special(Intent i) {
    Pins.request(this, i);
    if ("dev.flowrust.SETTINGS".equals(i.getAction())) panels.settings();
    if ("dev.flowrust.DEFAULT".equals(i.getAction()))
      launch(new Intent(Settings.ACTION_HOME_SETTINGS));
  }

  @Override
  public void onNewIntent(Intent i) {
    super.onNewIntent(i);
    boolean editing = folders.showing() || quick.showing() || resize != null;
    folders.hide();
    quick.hide();
    if (resize != null) resize.finish(true);
    boolean home =
        !editing
            && !studio.open
            && !drawer.open
            && !finder.showing()
            && page == def()
            && !panels.showing()
            && !preferences.showing();
    finder.hide();
    studio.hide();
    panels.close();
    preferences.close();
    drawer.hide();
    if (i.hasCategory(Intent.CATEGORY_HOME)) {
      if (dockSuppressed) {
        dockSuppressed = false;
        render();
      }
      if (home) gesture("home", "");
      else action("!default");
    }
    special(i);
  }

  @Override
  public void onStart() {
    super.onStart();
    if (launcher != null && !launcherCallbackRegistered) {
      try {
        launcher.registerCallback(updates, main);
        launcherCallbackRegistered = true;
      } catch (RuntimeException ex) {
        android.util.Log.w("Flow", "Package updates unavailable", ex);
      }
    }
    widgets.start();
    if (ready && !catalogLoaded && !catalogScanning) scanAsync("", false);
  }

  @Override
  public void onStop() {
    synchronized (catalogLock) {
      if (catalogScanning) {
        catalogRequest++;
        if (catalogHandler != null) catalogHandler.removeCallbacksAndMessages(null);
        catalogScanning = false;
      }
    }
    if (launcherCallbackRegistered && launcher != null) {
      try {
        launcher.unregisterCallback(updates);
      } catch (RuntimeException ex) {
        android.util.Log.w("Flow", "Could not unregister package updates", ex);
      } finally {
        launcherCallbackRegistered = false;
      }
    }
    widgets.stop();
    super.onStop();
  }

  @Override
  public void onResume() {
    super.onResume();
    visible = true;
    if (performance != null) performance.onResume();
    if (ready
        && !drawer.open
        && !studio.open
        && !finder.showing()
        && !preferences.showing()
        && !folders.showing()) {
      if (!resumedOnce) {
        resumedOnce = true;
        return;
      }
      if (dirtyLayout
          || dockSuppressed
          || !on("dockRemember")
          || n("theme") == 4
          || n("badges") > 0) render();
    }
  }

  @Override
  public void onPause() {
    visible = false;
    if (performance != null) performance.onPause();
    motion.finish();
    if (folders.showing()) folders.clearDrag();
    quick.hide();
    if (resize != null) resize.finish(true);
    super.onPause();
  }

  @Override
  public void onDestroy() {
    quick.hide();
    if (resize != null) resize.finish(false);
    if (performance != null) performance.destroy();
    FlowEffects.clearAll(this);
    ready = false;
    folders.hide();
    motion.clear();
    fme.clear();
    finder.hide();
    art.destroy();
    studio.destroy();
    panels.close();
    preferences.close();
    Badges.refresh = null;
    if (launcherCallbackRegistered && launcher != null) {
      try {
        launcher.unregisterCallback(updates);
      } catch (RuntimeException ex) {
        android.util.Log.w("Flow", "Could not unregister package updates", ex);
      } finally {
        launcherCallbackRegistered = false;
      }
    }
    synchronized (catalogLock) {
      catalogRequest++;
      if (catalogHandler != null) catalogHandler.removeCallbacksAndMessages(null);
    }
    if (catalogThread != null) {
      catalogThread.quitSafely();
      catalogThread = null;
      catalogHandler = null;
    }
    main.removeCallbacksAndMessages(null);
    super.onDestroy();
  }

  @Override
  public void onTrimMemory(int level) {
    super.onTrimMemory(level);
    if (performance != null) performance.onTrimMemory(level);
  }

  @Override
  public void onLowMemory() {
    super.onLowMemory();
    if (performance != null)
      performance.onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE);
  }

  @Override
  public void onConfigurationChanged(Configuration c) {
    super.onConfigurationChanged(c);
    if (performance != null) performance.onConfigurationChanged();
    if (ready) {
      studio.invalidateCatalog();
      art.clear();
      drawer.hide();
      render();
      if (preferences.showing() && !panels.showing()) preferences.draw(preferences.area);
    }
  }

  @Override
  public void onBackPressed() {
    if (quick.showing()) {
      quick.hide();
      return;
    }
    if (folders.showing()) {
      folders.dismiss();
      return;
    }
    if (resize != null) {
      resize.finish(false);
      return;
    }
    if (studio.open) {
      studio.back();
      return;
    }
    if (finder.showing()) finder.hide();
    else if (drawer.open) {
      drawer.dismiss();
      if (dockSuppressed || !on("dockRemember")) render();
    } else if (page != def()) go(def(), false);
  }

  @Override
  protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    if (request >= 30) panels.result(request, result, data);
    else widgets.result(request, result, data);
  }

  @Override
  public boolean dispatchTouchEvent(MotionEvent e) {
    if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
      intercepted = false;
      motion.finish();
    }
    if (ready && folders.showing() && folders.pointer(e)) return true;
    if (ready
        && !quick.showing()
        && resize == null
        && !studio.open
        && !drawer.open
        && !finder.showing()
        && !folders.showing()
        && touch.event(e)) {
      if (intercepted) return true;
      intercepted = true;
      MotionEvent cancel = MotionEvent.obtain(e);
      cancel.setAction(MotionEvent.ACTION_CANCEL);
      super.dispatchTouchEvent(cancel);
      cancel.recycle();
      return true;
    }
    return super.dispatchTouchEvent(e);
  }

  void colors() {
    boolean system =
        (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
            == Configuration.UI_MODE_NIGHT_YES;
    dark =
        call(
                "op",
                "night",
                "system",
                system,
                "hour",
                Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
                "theme", n("theme"),
                "start", n("start"),
                "end", n("end"))
            .optBoolean("dark");
    bg = n("theme") == 3 ? 0xff000000 : dark ? 0xff171719 : 0xfff8f7f6;
    card = dark ? 0xff28282d : 0xffffffff;
    ink = dark ? 0xfff5f4f3 : 0xff202124;
    muted = dark ? 0xffb6b5bc : 0xff64666e;
    accent =
        (dark
                ? new int[] {0xffff8c72, 0xff85bcff, 0xffc3adff, 0xff57d7ac, 0xffffc45a, 0xffff9db5}
                : new int[] {
                  0xffc43a17, 0xff1469b8, 0xff6843c4, 0xff007556, 0xff995300, 0xffbd2852
                })
            [n("accent")];
    ui.refresh();
    homeInk = on("darkText") ? 0xff18181a : Color.WHITE;
  }

  void systemIcons(boolean darkIcons) {
    Window w = getWindow();
    if (Build.VERSION.SDK_INT < 30)
      w.getDecorView().setSystemUiVisibility(1792 | (darkIcons ? 8208 : 0));
    else if (w.getInsetsController() != null)
      w.getInsetsController().setSystemBarsAppearance(darkIcons ? 24 : 0, 24);
  }

  final Runnable warmIcons = () -> art.warm();

  void render() {
    if (!ready) return;
    motion.clear();
    dirtyLayout = false;
    folders.hide();
    quick.hide();
    if (resize != null) resize.finish(true);
    if (studio.open) studio.hide();
    finder.hide();
    drawer.hide();
    colors();
    art.sync();
    main.removeCallbacks(warmIcons);
    main.postDelayed(warmIcons, 180);
    int orientation = new int[] {1, 4, 0}[n("orientation")];
    if (getRequestedOrientation() != orientation) setRequestedOrientation(orientation);
    Window w = getWindow();
    int mask = WindowManager.LayoutParams.FLAG_FULLSCREEN;
    if (on("status")) w.clearFlags(mask);
    else w.addFlags(mask);
    systemIcons(on("darkText"));
    root.setBackgroundColor(alpha(Color.BLACK, n("dim")));
    root.removeAllViews();
    desktop = line(true);
    root.addView(desktop, F, F);
    boolean shortScreen = height() < dp(520);
    desktop.setPadding(0, dp(shortScreen ? 0 : n("vertical")), 0, dp(shortScreen ? 0 : 13));
    if (n("bar") == 1) bar();
    grid = new Cells(page);
    pageSlot = new FrameLayout(this);
    pageSlot.addView(grid, F, F);
    weight(desktop, pageSlot);
    marker = null;
    if (n("indicator") > 0 || on("arrow")) {
      marker = new PageMarker(this);
      desktop.addView(marker, F, dp(shortScreen ? 20 : 24));
    }
    dockSlot = null;
    if (n("bar") == 3) bar();
    dock = null;
    if (on("dock") && !dockSuppressed) {
      dock = new Cells(-1 - dockPage);
      dockSlot = new FrameLayout(this);
      dockSlot.addView(dock, F, F);
      int h = shortScreen ? 48 : n("dockSize") + 16 + (on("dockLabels") ? 22 : 0);
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(F, dp(h));
      lp.setMargins(dp(n("padding") / 2), dp(2), dp(n("padding") / 2), dp(12));
      if (n("dockBg") > 0)
        dockSlot.setBackground(
            shape(alpha(card, n("dockAlpha")), new int[] {0, 18, 99, 0}[n("dockBg")]));
      desktop.addView(dockSlot, lp);
    }
    if (n("bar") == 2) bar();
    desktop.setHapticFeedbackEnabled(false);
    desktop.setOnLongClickListener(
        v -> {
          panels.edit();
          return true;
        });
    desktop.setOnClickListener(v -> {});
    if (resizeOnLayout > 0) {
      final Cells target = grid;
      grid.addOnLayoutChangeListener(
          new View.OnLayoutChangeListener() {
            public void onLayoutChange(
                View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
              if (b <= t) return;
              v.removeOnLayoutChangeListener(this);
              v.post(
                  () -> {
                    if (target == grid
                        && ready
                        && resizeOnLayout > 0
                        && visible
                        && !drawer.open
                        && !studio.open
                        && !finder.showing()) beginResize(resizeOnLayout);
                  });
            }
          });
    }
    desktop.post(this::wallOffset);
  }

  void wallOffset() {
    if (!ready || !root.isAttachedToWindow()) return;
    try {
      WallpaperManager wm = WallpaperManager.getInstance(this);
      float step = pages() > 1 ? 1f / (pages() - 1) : 1f;
      wm.setWallpaperOffsetSteps(step, 1);
      wm.setWallpaperOffsets(root.getWindowToken(), on("wallScroll") ? step * page : .5f, .5f);
    } catch (Exception ignored) {
    }
  }

  void bar() {
    LinearLayout.LayoutParams lp =
        new LinearLayout.LayoutParams(F, dp(height() < dp(520) ? 36 : 44));
    lp.setMargins(dp(10), dp(5), dp(10), dp(8));
    desktop.addView(searchBar(), lp);
  }

  LinearLayout searchBar() {
    LinearLayout bar = line(false);
    int tone = n("barTone");
    boolean compact = n("barStyle") == 0;
    int base = new int[] {compact ? ui.deep : card, Color.WHITE, 0xff252529, ui.deep}[tone];
    int fg = tone == 1 ? 0xff202332 : tone == 0 && !compact ? ink : Color.WHITE;
    bar.setBackground(shape(alpha(base, n("barAlpha")), new int[] {50, 14, 0}[n("barShape")]));
    bar.setPadding(dp(12), 0, dp(7), 0);
    if (compact) {
      ImageView find = ui.icon(R.drawable.ic_find, tone == 1 ? ui.deep : 0);
      find.setContentDescription("Open app drawer");
      find.setOnClickListener(v -> action("!drawer"));
      find.setPadding(dp(2), dp(7), dp(2), dp(7));
      bar.addView(find, dp(36), F);
      weight(bar, new View(this));
    } else {
      bar.addView(art.symbol("search", fg), dp(22), dp(22));
      TextView hint = text("Search apps or web", 16, alpha(fg, 75));
      hint.setSingleLine();
      hint.setEllipsize(TextUtils.TruncateAt.END);
      hint.setPadding(dp(12), 0, 0, 0);
      weight(bar, hint);
    }
    if (on("voice") && n("barStyle") != 2) {
      int right = compact ? n("barEnd") : 1;
      String key = new String[] {"!assist", "!voice", "!camera", "!drawer"}[right];
      ImageView mic =
          right == 0
              ? ui.icon(R.drawable.ic_qsb_google_assist, 0)
              : right == 1
                  ? art.symbol("mic", fg)
                  : ui.icon(
                      right == 2 ? android.R.drawable.ic_menu_camera : R.drawable.ic_pref_drawer,
                      fg);
      mic.setPadding(dp(9), dp(9), dp(9), dp(9));
      mic.setOnClickListener(v -> action(key));
      mic.setContentDescription(title(key));
      bar.addView(mic, dp(44), F);
    }
    bar.setOnClickListener(v -> action("!search"));
    bar.setOnLongClickListener(
        v -> {
          panels.section("Search");
          return true;
        });
    return bar;
  }

  View itemView(int id) {
    for (Cells c : new Cells[] {grid, dock})
      if (c != null)
        for (int i = 0; i < c.specs.size(); i++)
          if (c.specs.get(i).optInt("id") == id) return c.getChildAt(i);
    return null;
  }

  JSONObject item(int id) {
    JSONArray items = state.optJSONArray("items");
    for (int i = 0; i < items.length(); i++)
      if (items.optJSONObject(i).optInt("id") == id) return items.optJSONObject(i);
    return null;
  }

  void beginResize(int id) {
    resizeOnLayout = 0;
    if (on("locked")) {
      say("Unlock the home layout first");
      return;
    }
    JSONObject entry = item(id);
    if (entry == null || !Widgets.isWidget(entry)) return;
    if (page != entry.optInt("page") || grid.getHeight() <= 0) {
      resizeOnLayout = id;
      page = entry.optInt("page");
      render();
      return;
    }
    quick.hide();
    if (resize != null) resize.finish(true);
    resize = new WidgetResize(this, entry);
    resize.open();
  }

  class Cells extends ViewGroup {
    JSONObject rects;
    int editedId;
    JSONArray preview;

    JSONArray bounds(int idx) {
      JSONObject it = specs.get(idx);
      if (preview != null && it.optInt("id") == editedId) return preview;
      return rects.optJSONArray(it.optString("id"));
    }

    void preview(int id, JSONArray box) {
      editedId = id;
      preview = box;
      requestLayout();
    }

    void sync(int id) {
      for (int j = 0; j < specs.size(); j++)
        if (specs.get(j).optInt("id") == id) {
          JSONObject entry = item(id);
          if (entry != null) {
            specs.set(j, entry);
            View v = getChildAt(j);
            v.setTag(entry);
          }
          break;
        }
      oldWidth = -1;
      preview(0, null);
    }

    int oldWidth = -1, oldHeight = -1;
    int which, c, r;
    ArrayList<JSONObject> specs = new ArrayList<>();

    Cells(int which) {
      super(Home.this);
      this.which = which;
      boolean hot = which < 0;
      c = n(hot ? "slots" : "cols");
      r = hot ? 1 : n("rows");
      int pad = hot ? 0 : dp(n("padding"));
      setPadding(pad, 0, pad, 0);
      setHapticFeedbackEnabled(false);
      setOnLongClickListener(
          v -> {
            panels.edit();
            return true;
          });
      setOnClickListener(v -> {});
      JSONArray items = state.optJSONArray("items");
      for (int i = 0; i < items.length(); i++) {
        JSONObject it = items.optJSONObject(i);
        if (it.optInt("page") != which) continue;
        View v = makeTile(it, hot);
        specs.add(it);
        addView(v);
      }
      setOnDragListener((v, e) -> touch.drop(this, e));
    }

    void dispose() {
      for (int i = 0; i < getChildCount(); i++) {
        View child = getChildAt(i);
        if (child instanceof WidgetFrame) ((WidgetFrame) child).detachContent();
      }
      removeAllViews();
      specs.clear();
    }

    void cacheViews(java.util.Map<Integer, CellEntry> reuse) {
      // Keep existing children attached while the new Rust snapshot is reconciled. This avoids
      // detach/attach churn for unchanged icons and, especially, live AppWidgetHostViews.
      for (int i = 0; i < specs.size() && i < getChildCount(); i++) {
        JSONObject spec = specs.get(i);
        reuse.put(spec.optInt("id"), new CellEntry(spec, getChildAt(i)));
      }
    }

    boolean sameAppearance(JSONObject old, JSONObject next) {
      String[] fields = {"key", "title", "members", "folder", "provider", "inset", "tint"};
      for (String key : fields) {
        Object a = old.opt(key), b = next.opt(key);
        if (a == null ? b != null : !a.equals(b)) {
          String left = a == null ? "" : a.toString();
          String right = b == null ? "" : b.toString();
          if (!left.equals(right)) return false;
        }
      }
      return true;
    }

    void reconcile(java.util.Map<Integer, CellEntry> reuse) {
      JSONArray items = state.optJSONArray("items");
      boolean hot = which < 0;
      ArrayList<JSONObject> nextSpecs = new ArrayList<>();
      for (int i = 0; i < items.length(); i++) {
        JSONObject next = items.optJSONObject(i);
        if (next.optInt("page") != which) continue;
        int id = next.optInt("id");
        CellEntry previous = reuse.remove(id);
        View tile;
        if (previous != null && sameAppearance(previous.spec, next)) {
          tile = previous.view;
          tile.setTag(next);
        } else {
          if (previous != null) {
            if (previous.view instanceof WidgetFrame)
              ((WidgetFrame) previous.view).detachContent();
            if (previous.view.getParent() instanceof ViewGroup)
              ((ViewGroup) previous.view.getParent()).removeView(previous.view);
          }
          tile = makeTile(next, hot);
        }
        ViewParent parent = tile.getParent();
        if (parent instanceof ViewGroup && parent != this)
          ((ViewGroup) parent).removeView(tile);
        int current = indexOfChild(tile);
        if (current != i) {
          if (current >= 0) removeViewAt(current);
          addView(tile, Math.min(i, getChildCount()));
        }
        nextSpecs.add(next);
      }
      // Remove children no longer present on this page (normally already in the shared map).
      while (getChildCount() > nextSpecs.size()) removeViewAt(getChildCount() - 1);
      specs.clear();
      specs.addAll(nextSpecs);
      oldWidth = oldHeight = -1;
      preview(0, null);
      requestLayout();
    }

    View makeTile(JSONObject it, boolean hot) {
      String k = it.optString("key");
      View v = widgets.view(it);
      if (v == null) {
        v = art.tile(k, it, hot ? "dock" : "home");
        v.setOnClickListener(
            view -> {
              if (k.equals("!folder")) {
                if (folderOpt(it, "first") == 1)
                  openFrom(it.optJSONArray("members").optString(0), view);
                else panels.folder(it);
              } else openFrom(k, view);
            });
      }
      v.setTag(it);
      if (!(v instanceof WidgetFrame)) touch.iconHold(v, k, it);
      return v;
    }

    // Keep the surrounding workspace and live widget hosts mounted on a membership edit.
    boolean refreshFolder(JSONObject it) {
      for (int index = 0; index < specs.size(); index++) {
        if (specs.get(index).optInt("id") != it.optInt("id")) continue;
        View old = getChildAt(index);
        int x = old.getLeft(), y = old.getTop(), w = old.getWidth(), h = old.getHeight();
        View tile = makeTile(it, which < 0);
        specs.set(index, it);
        removeViewAt(index);
        addView(tile, index);
        if (w > 0 && h > 0) {
          tile.measure(
              MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
              MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
          tile.layout(x, y, x + w, y + h);
        }
        return true;
      }
      return false;
    }

    float cellW(int w) {
      return (w - getPaddingLeft() - getPaddingRight()) / (float) c;
    }

    // Rectangles are a rendering projection of the Rust-owned half-cell layout.
    // Compute and cache them in Java so Android measurement never crosses JNI.
    JSONObject calculateRects(int width, int height) {
      JSONObject result = new JSONObject();
      for (JSONObject item : specs) {
        int x = item.optInt("x"), y = item.optInt("y");
        int right = x + item.optInt("w") * 2;
        int bottom = y + item.optInt("h") * 2;
        try {
          result.put(
              Integer.toString(item.optInt("id")),
              new JSONArray()
                  .put(edge(x, width, c))
                  .put(edge(y, height, r))
                  .put(edge(right, width, c))
                  .put(edge(bottom, height, r)));
        } catch (JSONException ex) {
          throw new IllegalStateException("Could not cache workspace geometry", ex);
        }
      }
      return result;
    }

    int edge(int units, int extent, int cells) {
      return (int) (((long) units * extent + cells) / (2L * cells));
    }

    @Override
    protected void onMeasure(int ws, int hs) {
      int w = MeasureSpec.getSize(ws), h = MeasureSpec.getSize(hs);
      setMeasuredDimension(w, h);
      if (oldWidth != w || oldHeight != h) {
        oldWidth = w;
        oldHeight = h;
        rects = calculateRects(w - getPaddingLeft() - getPaddingRight(), h);
      }
      for (int j = 0; j < getChildCount(); j++) {
        JSONArray box = bounds(j);
        if (box == null) continue;
        View child = getChildAt(j);
        int height = box.optInt(3) - box.optInt(1);
        if (child instanceof LinearLayout
            && ((LinearLayout) child).getChildCount() >= 1
            && ((LinearLayout) child).getChildAt(0) instanceof FrameLayout) {
          LinearLayout tile = (LinearLayout) child;
          View icon = tile.getChildAt(0);
          int reserve =
              tile.getChildCount() > 1
                  ? Math.min(height / 2, dp((n("textSize") + 5) * (on("wrap") ? 2 : 1) + 3))
                  : 0;
          int limit =
              Math.max(
                  1,
                  Math.min(
                      height - reserve,
                      Math.min(
                          box.optInt(2) - box.optInt(0),
                          dp(n(which < 0 ? "dockSize" : "homeSize")))));
          icon.getLayoutParams().width = limit;
          icon.getLayoutParams().height = limit;
          if (tile.getChildCount() > 1)
            tile.getChildAt(1).setVisibility(height < dp(44) ? View.GONE : View.VISIBLE);
        }
        getChildAt(j)
            .measure(
                MeasureSpec.makeMeasureSpec(box.optInt(2) - box.optInt(0), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(box.optInt(3) - box.optInt(1), MeasureSpec.EXACTLY));
      }
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int right, int b) {
      for (int j = 0; j < getChildCount(); j++) {
        JSONArray box = bounds(j);
        if (box == null) continue;
        int left = getPaddingLeft();
        getChildAt(j)
            .layout(left + box.optInt(0), box.optInt(1), left + box.optInt(2), box.optInt(3));
      }
    }

    JSONObject hit(float x, float y) {
      int[] xy = new int[2];
      getLocationOnScreen(xy);
      for (int i = getChildCount() - 1; i >= 0; i--) {
        View v = getChildAt(i);
        if (x - xy[0] >= v.getLeft()
            && x - xy[0] < v.getRight()
            && y - xy[1] >= v.getTop()
            && y - xy[1] < v.getBottom()) return specs.get(i);
      }
      return null;
    }
  }

  void go(int target, boolean hot) {
    go(target, hot, Integer.compare(target, hot ? dockPage : page));
  }

  private void go(int target, boolean hot, int direction) {
    if (target < 0 || target >= (hot ? n("docks") : pages())) return;
    if (dirtyLayout || drawer.open || finder.showing() || studio.open) {
      if (hot) dockPage = target;
      else page = target;
      render();
      return;
    }
    motion.go(target, hot, direction);
  }

  void step(int delta, boolean hot) {
    int target = pageTarget(hot ? dockPage : page, delta, hot).optInt("page");
    go(target, hot, Integer.signum(delta));
  }

  void gesture(String key, String app) {
    action(gestureAction(key, app));
  }

  boolean launch(Intent i) {
    try {
      startActivity(i);
      return true;
    } catch (Exception ex) {
      say("No app available for that action");
      return false;
    }
  }

  void openFrom(String k, View v) {
    origin = v;
    try {
      action(k);
    } finally {
      origin = null;
    }
  }

  void action(String k) {
    if (k.startsWith("!pin:")) {
      Pins.launch(this, k);
      return;
    }
    switch (k) {
      case "!settings":
        panels.settings();
        break;
      case "!drawer":
        drawer.show(false);
        break;
      case "!search":
        finder.show();
        break;
      case "!voice":
        launch(new Intent("android.speech.action.WEB_SEARCH"));
        break;
      case "!assist":
        try {
          startActivity(new Intent(Intent.ACTION_ASSIST));
        } catch (Exception ex) {
          action("!voice");
        }
        break;
      case "!next":
        step(1, false);
        break;
      case "!prev":
        step(-1, false);
        break;
      case "!default":
        go(def(), false);
        break;
      case "!edit":
        studio.show(false, 0);
        break;
      case "!style":
        panels.section("Style");
        break;
      case "!camera":
        launch(new Intent("android.media.action.STILL_IMAGE_CAMERA"));
        break;
      case "!pages":
        panels.pages();
        break;
      case "!widgets":
        widgets.pick(0);
        break;
      case "!wallpaper":
        launch(new Intent(Intent.ACTION_SET_WALLPAPER));
        break;
      case "!system":
        launch(new Intent(Settings.ACTION_SETTINGS));
        break;
      case "!dock":
        if (dockSuppressed) {
          dockSuppressed = false;
          render();
          break;
        }
        change("op", "set", "key", "dock", "value", 1 - n("dock"));
        break;
      case "!status":
        String name = k.substring(1);
        change("op", "set", "key", name, "value", 1 - n(name));
        break;
      case "!none":
      case "":
        break;
      default:
        if (k.startsWith("!page:")) {
          try {
            go(Integer.parseInt(k.substring(6)), false);
          } catch (Exception ignored) {
          }
          return;
        }
        if (!apps.containsKey(k)) {
          say("App unavailable. Long-press to edit.");
          return;
        }
        try {
          ActivityOptions o = null;
          switch (ms(1) == 0 ? 3 : n("launch")) {
            case 1:
              o =
                  ActivityOptions.makeCustomAnimation(
                      this, android.R.anim.fade_in, android.R.anim.fade_out);
              break;
            case 2:
              if (origin != null && origin.isAttachedToWindow()) {
                int side = Math.max(1, Math.min(origin.getWidth(), origin.getHeight()));
                o =
                    ActivityOptions.makeScaleUpAnimation(
                        origin, (origin.getWidth() - side) / 2, 0, side, side);
              } else
                o = ActivityOptions.makeScaleUpAnimation(root, width() / 2, height() / 2, 1, 1);
              break;
            case 3:
              o = ActivityOptions.makeCustomAnimation(this, 0, 0);
              break;
          }
          launcher.startMainActivity(
              apps.get(k).getComponentName(),
              android.os.Process.myUserHandle(),
              null,
              o == null ? null : o.toBundle());
          apply("op", "used", "key", k, "time", System.currentTimeMillis());
          finder.hide();
          if (!on("dockRemember")) dockPage = 0;
          if (on("dockAuto")) dockSuppressed = true;
          if (on("close")) drawer.hide();
        } catch (Exception ex) {
          say("Android could not launch this app");
        }
    }
  }
}
