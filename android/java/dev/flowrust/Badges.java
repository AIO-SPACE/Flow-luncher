package dev.flowrust;

import android.app.Notification;
import android.service.notification.*;
import java.util.*;

// Keep only aggregate counts in memory. Never persist the notifications themselves.
public class Badges extends NotificationListenerService {
  static volatile Map<String, Integer> counts = Collections.emptyMap();
  static Runnable refresh;

  @Override
  public void onListenerConnected() {
    update();
  }

  @Override
  public void onListenerDisconnected() {
    counts = Collections.emptyMap();
    if (refresh != null) refresh.run();
  }

  @Override
  public void onNotificationPosted(StatusBarNotification n) {
    update();
  }

  @Override
  public void onNotificationRemoved(StatusBarNotification n) {
    update();
  }

  void update() {
    Map<String, Integer> m = new HashMap<>();
    try {
      for (StatusBarNotification n : getActiveNotifications()) {
        if (n.isOngoing() || (n.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) != 0)
          continue;
        String p = n.getPackageName();
        m.put(p, 1 + m.getOrDefault(p, 0));
      }
    } catch (Exception ignored) {
    }
    counts = m;
    if (refresh != null) refresh.run();
  }
}
