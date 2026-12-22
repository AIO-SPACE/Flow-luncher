package dev.flowrust;

import static dev.flowrust.Home.*;

import android.app.*;
import android.appwidget.*;
import android.content.*;
import android.content.pm.*;
import android.content.pm.LauncherApps.PinItemRequest;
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

// The system issues single-use pin requests. Always show a confirmation in Flow.
final class Pins {
  static void request(Home a, Intent intent) {
    String action = intent.getAction();
    if (!LauncherApps.ACTION_CONFIRM_PIN_APPWIDGET.equals(action)
        && !LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT.equals(action)) return;
    try {
      PinItemRequest request = a.launcher.getPinItemRequest(intent);
      if (request == null || !request.isValid()) return;
      if (a.on("locked")) {
        a.say("Unlock the home layout to pin items");
        return;
      }
      if (request.getRequestType() == PinItemRequest.REQUEST_TYPE_SHORTCUT) {
        ShortcutInfo s = request.getShortcutInfo();
        if (s == null || !android.os.Process.myUserHandle().equals(s.getUserHandle())) return;
        a.panels.confirm(
            "Add shortcut?",
            s.getShortLabel() + "\n" + s.getPackage(),
            () -> {
              try {
                if (!request.isValid() || !request.accept()) {
                  a.say("Shortcut request expired");
                  return;
                }
                a.art.cache.evictAll();
                a.change(
                    "op",
                    "add",
                    "page",
                    a.page,
                    "auto",
                    true,
                    "key",
                    "!pin:" + s.getPackage() + ":" + s.getId(),
                    "title",
                    s.getShortLabel().toString());
              } catch (Exception ex) {
                a.say("Shortcut unavailable");
              }
            });
      } else if (request.getRequestType() == PinItemRequest.REQUEST_TYPE_APPWIDGET) {
        AppWidgetProviderInfo provider = request.getAppWidgetProviderInfo(a);
        if (provider == null) return;
        a.panels.confirm(
            "Add widget?",
            provider.loadLabel(a.pm) + "\n" + provider.provider.getPackageName(),
            () -> {
              Widgets w = a.widgets;
              try {
                if (w.id != -1) {
                  a.say("Finish adding the first widget");
                  return;
                }
                w.rebind = 0;
                w.dropPage = a.page;
                w.dropX = w.dropY = -1;
                w.id = w.host.allocateAppWidgetId();
                w.remember();
                Bundle bundle = new Bundle();
                bundle.putInt(AppWidgetManager.EXTRA_APPWIDGET_ID, w.id);
                if (!request.isValid() || !request.accept(bundle)) {
                  w.cancel();
                  a.say("Widget request expired");
                  return;
                }
                w.configure();
              } catch (Exception ex) {
                w.cancel();
                a.say("Could not add this widget");
              }
            });
      }
    } catch (Exception ex) {
      a.say("Unsupported pin request");
    }
  }

  static Drawable drawable(Home a, String key) {
    try {
      String[] parts = key.split(":", 3);
      LauncherApps.ShortcutQuery query =
          new LauncherApps.ShortcutQuery()
              .setPackage(parts[1])
              .setShortcutIds(Collections.singletonList(parts[2]))
              .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED);
      List<ShortcutInfo> result = a.launcher.getShortcuts(query, android.os.Process.myUserHandle());
      if (result != null && !result.isEmpty()) {
        Drawable d = a.launcher.getShortcutIconDrawable(result.get(0), 0);
        if (d != null) return d;
      }
      return a.pm.getApplicationIcon(parts[1]);
    } catch (Exception ex) {
      return a.getDrawable(R.drawable.ic_flow);
    }
  }

  static void launch(Home a, String key) {
    try {
      String[] parts = key.split(":", 3);
      a.launcher.startShortcut(parts[1], parts[2], null, null, android.os.Process.myUserHandle());
    } catch (Exception ex) {
      a.say("Shortcut unavailable. Pin it again from its app.");
    }
  }
}
