package dev.flowrust;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.json.*;

/** Only for a disposable emulator. Exercises the actual window and UI callbacks. */
public class InteractionProbe extends Instrumentation {
  Home a;
  Bundle getArgumentsForRun;
  String original;
  long start;
  int folder, widget;
  float px, py, cx, cy;

  @Override
  public void onCreate(Bundle opts) {
    super.onCreate(opts);
    getArgumentsForRun = opts;
    start();
  }

  void check(boolean b, String message) {
    if (!b) throw new AssertionError(message);
  }

  void ui(Runnable command) {
    Throwable[] err = {null};
    runOnMainSync(
        () -> {
          try {
            command.run();
          } catch (Throwable t) {
            err[0] = t;
          }
        });
    if (err[0] != null) throw new RuntimeException(err[0]);
  }

  void settle() {
    waitForIdleSync();
    SystemClock.sleep(480);
    waitForIdleSync();
  }

  void capture(String key) throws Exception {
    settle();
    Bitmap[] bmp = new Bitmap[1];
    ui(
        () -> {
          View v = a.root;
          bmp[0] = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
          Canvas c = new Canvas(bmp[0]);
          c.drawColor(0xff203754);
          v.draw(c);
        });
    try (FileOutputStream out =
        new FileOutputStream(new File(a.getExternalFilesDir(null), key + ".png"))) {
      bmp[0].compress(Bitmap.CompressFormat.PNG, 95, out);
    }
    bmp[0].recycle();
    android.util.Log.i("FlowProbe", "Captured " + key);
  }

  int last() {
    JSONArray items = a.state.optJSONArray("items");
    return items.optJSONObject(items.length() - 1).optInt("id");
  }

  void event(int type, float x, float y) {
    long t = SystemClock.uptimeMillis();
    if (type == 0) start = t;
    MotionEvent e = MotionEvent.obtain(start, t, type, x, y, 0);
    e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
    a.dispatchTouchEvent(e);
    e.recycle();
  }

  void fixture() {
    original = a.state.toString();
    check(!a.store.contains("recovery"), "Layout recovery unexpectedly used");
    check(a.performance != null, "Adaptive performance policy was not initialized");
    check(!a.studio.scanning, "Widget provider discovery should be lazy at launcher startup");
    long beforeBatch = a.state.optLong("revision", 0);
    check(
        a.changeBatch(
            new Object[] {"op", "set", "key", "gestureSensitivity", "value", 110},
            new Object[] {"op", "set", "key", "overscrollIntensity", "value", 115}),
        "Atomic settings batch");
    check(a.state.optLong("revision", 0) == beforeBatch + 1, "Batch must publish one revision");
    ArrayList<String> names = new ArrayList<>(a.apps.keySet());
    check(names.size() > 4, "Install more launcher activities");
    check(a.apply("op", "reset", "seed", a.seed()), "Seed");
    check(a.apply("op", "set", "key", "palette", "value", 3), "Mint");
    check(a.apply("op", "set", "key", "theme", "value", 2), "Dark");
    check(
        a.apply(
            "op",
            "newFolder",
            "title",
            "Tools",
            "keys",
            new JSONArray(names.subList(0, 3)),
            "page",
            0),
        "Folder");
    folder = last();
    check(
        a.apply(
            "op", "add", "key", "!bar", "title", "Search", "page", 0, "x", 0, "y", 4, "w", 3, "h",
            1),
        "Widget");
    widget = last();
    a.page = 0;
    a.render();
    View retainedWidget = a.itemView(widget);
    check(retainedWidget instanceof WidgetFrame, "Widget frame mounted");
    check(a.change("op", "rename", "id", folder, "title", "Tools 0.7"), "Incremental rename");
    check(a.itemView(widget) == retainedWidget, "Unchanged widget wrapper must remain attached");
    typedMove();
  }

  void typedMove() {
    JSONArray items = a.state.optJSONArray("items");
    for (int i = 0; items != null && i < items.length(); i++) {
      JSONObject item = items.optJSONObject(i);
      if (item == null || item.optInt("page") != a.page
          || "!folder".equals(item.optString("key"))
          || item.optString("key").startsWith("!widget:")
          || item.optString("key").startsWith("!")) continue;
      int id = item.optInt("id"), page = item.optInt("page");
      int width = item.optInt("w", 1), height = item.optInt("h", 1);
      int cols = a.grid.c, rows = a.grid.r;
      for (int row = 0; row <= rows - height; row++) {
        for (int col = 0; col <= cols - width; col++) {
          JSONObject preview = a.call(
              "op", "preview", "id", id, "page", page,
              "col", col + width * .5, "row", row + height * .5,
              "w", width, "h", height);
          int x = preview.optInt("x"), y = preview.optInt("y");
          if (!"free".equals(preview.optString("kind"))
              || (x == item.optInt("x") && y == item.optInt("y"))) continue;
          long revision = a.state.optLong("revision", 0);
          check(a.moveDelta(id, page, x, y), "Typed workspace move");
          check(a.state.optLong("revision", 0) == revision + 1, "Typed move revision");
          check(a.item(id).optInt("x") == x && a.item(id).optInt("y") == y,
              "Typed move committed coordinates");
          return;
        }
      }
    }
    throw new AssertionError("No free cell found for typed move probe");
  }

  @Override
  public void onStart() {
    Bundle out = new Bundle();
    int status = Activity.RESULT_CANCELED;
    try {
      String pkg = getTargetContext().getPackageName();
      check(
          android.os.Build.FINGERPRINT.contains("generic")
              || android.os.Build.HARDWARE.contains("ranchu"),
          "Emulator only");
      a =
          (Home)
              startActivitySync(
                  new Intent(Intent.ACTION_MAIN)
                      .setClassName(pkg, "dev.flowrust.Home")
                      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      settle();
      ui(this::fixture);
      settle();
      if (getArgumentsForRun == null || !getArgumentsForRun.containsKey("fast")) {
        ui(() -> a.grid.performLongClick());
        capture("edit");
        ui(
            () -> {
              check(a.studio.open && !a.studio.expanded, "Overview");
              a.studio.tool(0);
            });
        settle();
        for (int i = 0; i < 60 && a.studio.loading; i++) SystemClock.sleep(180);
        capture("tray");
        ui(
            () -> {
              check(!a.studio.loading && a.studio.browser.getChildCount() > 0, "Widget tray");
              View first = ((ViewGroup) a.studio.browser.getChildAt(0)).getChildAt(0);
              int[] loc = new int[2];
              first.getLocationOnScreen(loc);
              px = loc[0] + first.getWidth() * .5f;
              py = loc[1] + first.getHeight() * .5f;
              event(0, px, py);
              event(1, px, py);
            });
        capture("choices");
        ui(
            () -> {
              check(
                  ((ViewGroup) a.studio.browser.getChildAt(0)).getChildCount() > 1, "Tap provider");
              a.studio.back();
              check(!a.studio.expanded, "Fold");
              a.studio.hide();
            });
        settle();
        ui(
            () -> {
              View w = a.itemView(widget);
              int[] loc = new int[2];
              w.getLocationOnScreen(loc);
              px = loc[0] + w.getWidth() * .5f;
              py = loc[1] + w.getHeight() * .5f;
              event(0, px, py);
            });
        SystemClock.sleep(1050);
        waitForIdleSync();
        ui(() -> event(1, px, py));
        capture("grip");
        ui(
            () -> {
              check(a.resize != null, "Resize");
              RectF f = a.resize.frame;
              int[] xy = new int[2];
              a.resize.getLocationOnScreen(xy);
              px = f.right + xy[0] - a.dp(4);
              py = f.bottom + xy[1] - a.dp(4);
              cx = px + a.resize.pitchX();
              cy = py + a.resize.pitchY();
              event(0, px, py);
              check(a.resize.active == 5, "Corner hit");
              event(2, cx, cy);
            });
        capture("drag");
        ui(
            () -> {
              event(1, cx, cy);
              check(
                  ((WidgetFrame) a.itemView(widget)).content.getHeight() <= a.dp(48),
                  "Search field stretched");
              check(
                  a.resize.draft.optInt("w") == 4 && a.resize.draft.optInt("h") == 2, "Both axes");
              long revision = a.state.optLong("revision", 0);
              View retainedWidget = a.itemView(widget);
              a.resize.finish(true);
              check(a.item(widget).optInt("w") == 4, "Size commit");
              check(a.state.optLong("revision", 0) == revision + 1, "Typed resize revision");
              check(a.itemView(widget) == retainedWidget, "Resize retains widget host view");
              check(!a.dirtyLayout, "Resize reconciliation clears dirty layout state");
              a.folders.open(a.item(folder));
            });
      } else ui(() -> a.folders.open(a.item(folder)));
      capture("folder");
      ui(
          () -> {
            check(a.folders.cols == 3 && a.folders.rows == 1, "Automatic folder");
            View v = a.folders.grid.getChildAt(0);
            int[] xy = new int[2];
            for (int i = 0; i < a.folders.grid.getChildCount(); i++)
              check(a.folders.grid.getChildAt(i).isAttachedToWindow(), "Detached member " + i);
            v.getLocationOnScreen(xy);
            px = xy[0] + v.getWidth() * .5f;
            py = xy[1] + v.getHeight() * .45f;
            a.grid.getLocationOnScreen(xy);
            cx = xy[0] + a.grid.getPaddingLeft() + 4.5f * a.grid.cellW(a.grid.getWidth());
            cy = xy[1] + 3.5f * a.grid.getHeight() / a.grid.r;
            event(0, px, py);
            check(
                a.folders.candidate == 0,
                "Hold target "
                    + a.folders.candidate
                    + " at "
                    + px
                    + ", "
                    + py
                    + " down "
                    + a.folders.downX
                    + ", "
                    + a.folders.downY
                    + " quick "
                    + a.quick.showing());
          });
      SystemClock.sleep(1150);
      waitForIdleSync();
      ui(
          () -> {
            check(
                a.folders.moving >= 0,
                "Long hold, menu="
                    + a.quick.showing()
                    + " folder="
                    + a.folders.showing()
                    + " focus="
                    + a.hasWindowFocus());
            event(2, cx, cy);
            check(a.folders.outside, "Drag out");
          });
      capture("extract");
      ui(
          () -> {
            event(1, cx, cy);
            check(a.item(folder).optJSONArray("members").length() == 2, "Release");
            check(!a.folders.showing(), "Dismiss after drop");
          });
      capture("home");
      ui(() -> a.drawer.show(false));
      capture("drawer");
      ui(
          () -> {
            check(a.ui.drawer == a.bg, "Palette");
            check(a.drawer.grid.getClipToPadding() == false, "Bottom inset");
            check(a.drawer.grid.getChildCount() > 0, "Drawer entries");
            a.drawer.hide();
            // The emulator has few apps. Populate a temporary synthetic catalog
            // with distinct component keys and the emulator's own app artwork.
            JSONArray sample = new JSONArray();
            List<String> originals = new ArrayList<>(a.apps.keySet());
            for (int i = 0; i < 175; i++) {
              String key = "test.slot" + i + "/Main";
              String label = String.format(Locale.ROOT, "Cell %03d", i);
              a.apps.put(key, a.apps.get(originals.get(i % originals.size())));
              a.names.put(key, label);
              sample.put(Home.obj("key", key, "name", label));
            }
            a.call("op", "apps", "apps", sample);
            a.drawer.show(false);
          });
      settle();
      for (int dy : new int[] {440, 900, -760, 600, -1100, -600}) {
        ui(() -> a.drawer.grid.scrollListBy(dy));
        waitForIdleSync();
      }
      for (int first : new int[] {55, 130, 35, 85, 15, 125, 0}) {
        ui(() -> a.drawer.grid.setSelection(first));
        settle();
      }
      for (int i = 0; i < 50; i++) {
        boolean[] pending = {false};
        ui(() -> pending[0] = !a.art.pending.isEmpty());
        if (!pending[0]) break;
        SystemClock.sleep(200);
      }
      capture("dense");
      ui(
          () -> {
            GridView grid = a.drawer.grid;
            check(grid.getCount() == 175, "Stress catalog");
            check(grid.getFirstVisiblePosition() == 0, "Return to start");
            for (int j = 0; j < grid.getChildCount(); j++) {
              LinearLayout tile = (LinearLayout) grid.getChildAt(j);
              check(tile.isAttachedToWindow(), "Detached drawer icon " + j);
              ImageView icon = (ImageView) ((FrameLayout) tile.getChildAt(0)).getChildAt(0);
              String key = String.valueOf(tile.getTag());
              check(a.art.cacheKey(key).equals(icon.getTag()), "Recycled icon slot");
              check(
                  icon.getDrawable() instanceof android.graphics.drawable.BitmapDrawable,
                  "Loaded icon");
              check(
                  ((android.graphics.drawable.BitmapDrawable) icon.getDrawable()).getBitmap()
                      == a.art.cache.get(a.art.cacheKey(key)),
                  "Stale icon");
              check(a.title(key).contentEquals(tile.getContentDescription()), "Recycled label");
            }
            grid.setSelection(174);
          });
      settle();
      ui(
          () -> {
            GridView grid = a.drawer.grid;
            check(grid.getLastVisiblePosition() == 174, "End of catalog");
            check(
                grid.getChildAt(grid.getChildCount() - 1).getBottom()
                    <= grid.getHeight() - a.root.getPaddingBottom() + 1,
                "Final row obscured");
            a.drawer.hide();
            a.scan();
            a.panels.section("Folders");
          });
      settle();
      out.putString(
          "checks",
          "performance lifecycle, atomic batch, overview, catalog, fold, resize, commit, folder hold,"
              + " extract, drawer, theme, settings, 175-entry scroll reversal");
      status = Activity.RESULT_OK;
    } catch (Throwable t) {
      out.putString("failure", android.util.Log.getStackTraceString(t));
    } finally {
      if (a != null && original != null)
        try {
          ui(
              () -> {
                a.preferences.close();
                if (a.resize != null) a.resize.finish(false);
                a.apply("op", "boot", "data", original);
                a.render();
              });
        } catch (Throwable t) {
          out.putString("cleanup", t.toString());
          status = Activity.RESULT_CANCELED;
        }
      finish(status, out);
    }
  }
}
