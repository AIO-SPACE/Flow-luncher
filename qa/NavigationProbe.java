package dev.flowrust.qa;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;

/**
 * On-device QA only. Exercises settings with the actual activity and choreographer. Results are
 * main-thread CPU time and time to first pre-draw, not presented frame rates.
 */
public final class NavigationProbe extends Instrumentation {
  private Activity home;
  private Object prefs;
  private final Set<Window> windows = Collections.newSetFromMap(new IdentityHashMap<>());
  private final Set<View> lists = Collections.newSetFromMap(new IdentityHashMap<>());
  private final ArrayList<Long> costs = new ArrayList<>(), wall = new ArrayList<>();

  @Override
  public void onCreate(Bundle bundle) {
    super.onCreate(bundle);
    start();
  }

  private static Object read(Object obj, String name) throws Exception {
    Field f = obj.getClass().getDeclaredField(name);
    f.setAccessible(true);
    return f.get(obj);
  }

  private static void call(Object obj, String name, String arg) throws Exception {
    Method m =
        arg == null
            ? obj.getClass().getDeclaredMethod(name)
            : obj.getClass().getDeclaredMethod(name, String.class);
    m.setAccessible(true);
    if (arg == null) m.invoke(obj);
    else m.invoke(obj, arg);
  }

  void visit(String method, String page, boolean measure) throws Exception {
    CountDownLatch done = new CountDownLatch(1);
    Throwable[] fail = {null};
    runOnMainSync(
        () -> {
          try {
            long start = SystemClock.elapsedRealtimeNanos(), cpu = Debug.threadCpuTimeNanos();
            call(prefs, method, page);
            long cost = Debug.threadCpuTimeNanos() - cpu;
            if (!measure) {
              done.countDown();
              return;
            }
            String dest = (String) read(prefs, "area");
            if (!dest.equals(page == null ? "" : page))
              throw new IllegalStateException("Landed on " + dest);
            Window win = ((Dialog) read(prefs, "dialog")).getWindow();
            windows.add(win);
            lists.add((View) read(prefs, "rows"));
            View decor = win.getDecorView();
            decor
                .getViewTreeObserver()
                .addOnPreDrawListener(
                    new ViewTreeObserver.OnPreDrawListener() {
                      public boolean onPreDraw() {
                        decor.getViewTreeObserver().removeOnPreDrawListener(this);
                        costs.add(cost);
                        wall.add(SystemClock.elapsedRealtimeNanos() - start);
                        done.countDown();
                        return true;
                      }
                    });
            decor.invalidate();
          } catch (Throwable t) {
            fail[0] = t;
            done.countDown();
          }
        });
    if (!done.await(18, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out on " + page);
    if (fail[0] != null) throw new RuntimeException(fail[0]);
    SystemClock.sleep(335);
  }

  String millis(List<Long> numbers) {
    ArrayList<Long> copy = new ArrayList<>(numbers);
    Collections.sort(copy);
    int n = copy.size();
    return String.format(Locale.ROOT, "%.2f", (copy.get((n - 1) / 2) + copy.get(n / 2)) / 2e6);
  }

  @Override
  public void onStart() {
    Bundle result = new Bundle();
    try {
      String pkg = getTargetContext().getPackageName();
      Intent i =
          new Intent(Intent.ACTION_MAIN)
              .setClassName(pkg, "dev.flowrust.Home")
              .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      home = startActivitySync(i);
      waitForIdleSync();
      SystemClock.sleep(750);
      prefs = read(home, "preferences");
      visit("open", "", false);
      for (int pass = 0; pass < 3; pass++) {
        for (String name : new String[] {"Home screen", "Folders", "App drawer"}) {
          visit("go", name, true);
          visit("back", null, true);
        }
      }
      result.putString(
          "result",
          "visits="
              + costs.size()
              + " windows="
              + windows.size()
              + " lists="
              + lists.size()
              + " median_cpu_ms="
              + millis(costs)
              + " median_predraw_ms="
              + millis(wall)
              + " warm_cpu_ms="
              + millis(costs.subList(6, costs.size()))
              + " warm_predraw_ms="
              + millis(wall.subList(6, wall.size())));
      visit("close", null, false);
      finish(Activity.RESULT_OK, result);
    } catch (Throwable failure) {
      result.putString("failure", android.util.Log.getStackTraceString(failure));
      finish(Activity.RESULT_CANCELED, result);
    }
  }
}
