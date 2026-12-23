package dev.flowrust;

import static dev.flowrust.Home.*;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.text.*;
import android.util.Xml;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.function.*;
import org.json.*;
import org.xmlpull.v1.XmlPullParser;

final class Art {
  Home a;
  String pack = "";
  Resources packRes;
  HashMap<String, String> map = new HashMap<>();
  android.util.LruCache<String, Bitmap> cache =
      new android.util.LruCache<String, Bitmap>(16 * 1024 * 1024) {
        protected int sizeOf(String k, Bitmap v) {
          return v.getByteCount();
        }
      };

  Art(Home a) {
    this.a = a;
  }

  void clear() {
    epoch++;
    queue.clear();
    pending.clear();
    cache.evictAll();
    pack = "";
    map.clear();
    packRes = null;
  }

  /** Release decoded bitmaps without discarding the selected icon-pack index. */
  void trim() {
    epoch++;
    queue.clear();
    pending.clear();
    cache.evictAll();
  }

  void sync() {
    String want = a.state.optString("pack");
    if (want.equals(pack)) return;
    clear();
    pack = want;
    if (pack.isEmpty()) return;
    try {
      packRes = a.pm.getResourcesForApplication(pack);
      int id = packRes.getIdentifier("appfilter", "xml", pack);
      if (id != 0) {
        try (XmlResourceParser xml = packRes.getXml(id)) {
          read(xml);
        }
      } else
        try (InputStream input = packRes.getAssets().open("appfilter.xml")) {
          XmlPullParser xml = Xml.newPullParser();
          xml.setInput(input, "UTF-8");
          read(xml);
        }
      if (map.isEmpty()) a.say("No matching icon resources found");
    } catch (Exception ex) {
      a.say("Icon pack unavailable. Using system icons.");
    }
  }

  void read(XmlPullParser xml) throws Exception {
    for (int t = xml.getEventType(); t != XmlPullParser.END_DOCUMENT; t = xml.next()) {
      if (t != XmlPullParser.START_TAG || !"item".equals(xml.getName())) continue;
      String k = xml.getAttributeValue(null, "component"),
          v = xml.getAttributeValue(null, "drawable");
      if (k != null && v != null) map.put(k.replace("ComponentInfo{", "").replace("}", ""), v);
    }
  }

  Drawable icon(String k) {
    if (k.startsWith("!pin:")) return Pins.drawable(a, k);
    String actual = a.state.optJSONObject("icons").optString(k, k);
    if (packRes != null && map.containsKey(actual))
      try {
        int id = packRes.getIdentifier(map.get(actual), "drawable", pack);
        if (id != 0) return packRes.getDrawable(id, null);
      } catch (Exception ignored) {
      }
    try {
      if (a.apps.containsKey(actual)) return a.apps.get(actual).getBadgedIcon(0);
    } catch (Exception ignored) {
    }
    return a.getDrawable(R.drawable.ic_flow);
  }

  Path mask(int shape, float s) {
    Path path = new Path();
    float r = s / 2;
    if (shape == 1) path.addCircle(r, r, r, Path.Direction.CW);
    else if (shape >= 6 && shape <= 9) {
      int sides = shape - 1;
      for (int i = 0; i < sides; i++) {
        double t = i * 2 * Math.PI / sides - Math.PI / 2;
        float x = r + r * (float) Math.cos(t), y = r + r * (float) Math.sin(t);
        if (i == 0) path.moveTo(x, y);
        else path.lineTo(x, y);
      }
      path.close();
    } else if (shape == 4 || shape == 10) {
      for (int i = 0; i < 128; i++) {
        double t = i * Math.PI / 64, c = Math.cos(t), d = Math.sin(t);
        double scale =
            shape == 4
                ? 1 / Math.pow(Math.pow(c, 4) + Math.pow(d, 4), .25)
                : .92 + .08 * Math.cos(8 * t);
        float x = (float) (r + scale * r * c), y = (float) (r + scale * r * d);
        if (i == 0) path.moveTo(x, y);
        else path.lineTo(x, y);
      }
      path.close();
    } else {
      float q = s * .23f;
      float[] radii =
          shape == 5
              ? new float[] {r, r, r, r, 0, 0, r, r}
              : shape == 11
                  ? new float[] {r, r, q, q, r, r, q, q}
                  : shape == 12 ? new float[] {q, q, q, q, r, r, r, r} : null;
      if (radii == null)
        path.addRoundRect(
            new RectF(0, 0, s, s), shape == 3 ? 0 : q, shape == 3 ? 0 : q, Path.Direction.CW);
      else path.addRoundRect(new RectF(0, 0, s, s), radii, Path.Direction.CW);
    }
    return path;
  }

  // Only the main thread touches views, launcher state and queue membership.
  // Workers receive a snapshot of the component and the current icon pack.
  private final java.util.concurrent.ExecutorService icons =
      java.util.concurrent.Executors.newFixedThreadPool(2);
  final ArrayDeque<Request> queue = new ArrayDeque<>();
  final Map<String, Request> pending = new HashMap<>();
  int running, epoch;

  String cacheKey(String key) {
    return key + "=" + a.state.optJSONObject("icons").optString(key) + ":" + a.n("shape");
  }

  final class Request {
    final String id, resource, packName;
    final Resources resources;
    final LauncherActivityInfo app;
    final int generation = epoch, mode = a.n("shape"), size = Math.min(256, a.dp(64));
    final ArrayList<ImageView> waiting = new ArrayList<>();
    boolean warm;

    Request(String key, String cacheId, boolean ahead) {
      id = cacheId;
      warm = ahead;
      String actual = a.state.optJSONObject("icons").optString(key, key);
      app = a.apps.get(actual);
      resource = map.get(actual);
      resources = packRes;
      packName = pack;
    }

    Bitmap load() {
      Drawable d = null;
      if (resource != null && resources != null)
        try {
          int value = resources.getIdentifier(resource, "drawable", packName);
          if (value != 0) d = resources.getDrawable(value, null);
        } catch (RuntimeException ignored) {
        }
      if (d == null && app != null)
        try {
          d = app.getBadgedIcon(0);
        } catch (RuntimeException ignored) {
        }
      try {
        return render(d == null ? a.getDrawable(R.drawable.ic_flow) : d, mode, size);
      } catch (RuntimeException ignored) {
        return null;
      }
    }

    boolean needed() {
      if (warm) return true;
      for (ImageView iv : waiting) if (id.equals(iv.getTag())) return true;
      return false;
    }
  }

  void pump() {
    while (running < 2 && !queue.isEmpty() && !icons.isShutdown()) {
      Request job = queue.removeFirst();
      if (!job.needed()) {
        pending.remove(job.id);
        continue;
      }
      running++;
      icons.execute(
          () -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            Bitmap bitmap = job.load();
            if (bitmap != null) bitmap.prepareToDraw();
            a.main.post(
                () -> {
                  running--;
                  if (job.generation == epoch && a.ready) {
                    pending.remove(job.id);
                    if (bitmap != null) cache.put(job.id, bitmap);
                    for (ImageView iv : job.waiting)
                      if (job.id.equals(iv.getTag())) {
                        if (bitmap == null) iv.setImageResource(R.drawable.ic_flow);
                        else iv.setImageBitmap(bitmap);
                      }
                  }
                  pump();
                });
          });
    }
  }

  void bind(ImageView view, String key) {
    String id = cacheKey(key);
    if (view != null) view.setTag(id);
    Bitmap ready = cache.get(id);
    if (ready != null || key.startsWith("!")) {
      if (view != null) view.setImageBitmap(ready == null ? image(key) : ready);
      return;
    }
    Request job = pending.get(id);
    if (view != null) {
      view.setImageDrawable(a.shape(alpha(a.ink, 8), 14));
      if (job == null) {
        job = new Request(key, id, false);
        pending.put(id, job);
        queue.addFirst(job);
      } else if (job.warm && queue.remove(job)) queue.addFirst(job);
      job.warm = false;
      if (!job.waiting.contains(view)) job.waiting.add(view);
    } else if (job == null) {
      job = new Request(key, id, true);
      pending.put(id, job);
      queue.addLast(job);
    }
    pump();
  }

  void warm() {
    if (!a.ready || icons.isShutdown()) return;
    int side = Math.min(256, a.dp(64));
    int limit = Math.min(100, cache.maxSize() / (5 * side * side));
    for (String key : a.apps.keySet()) {
      if (--limit < 0) break;
      bind(null, key);
    }
  }

  void destroy() {
    clear();
    icons.shutdownNow();
  }

  Bitmap image(String k) {
    String id = cacheKey(k);
    Bitmap img = cache.get(id);
    if (img == null) {
      img = render(icon(k), a.n("shape"), Math.min(256, a.dp(64)));
      cache.put(id, img);
    }
    return img;
  }

  Bitmap render(Drawable d, int mode, int s) {
    Bitmap img = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(img);
    if (mode != 0) c.clipPath(mask(mode, s));
    if (mode != 0 && d instanceof AdaptiveIconDrawable) {
      AdaptiveIconDrawable ad = (AdaptiveIconDrawable) d;
      for (Drawable layer : new Drawable[] {ad.getBackground(), ad.getForeground()})
        if (layer != null) {
          int e = s / 4;
          layer.setBounds(-e, -e, s + e, s + e);
          layer.draw(c);
        }
    } else {
      d.setBounds(0, 0, s, s);
      d.draw(c);
    }
    return img;
  }

  Bitmap preview(int page) {
    int w = a.dp(62), h = a.dp(88);
    Bitmap thumbnail = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(thumbnail);
    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    paint.setColor(alpha(a.ink, 12));
    canvas.drawRoundRect(0, 0, w, h, a.dp(8), a.dp(8), paint);
    JSONObject boxes =
        a.call("op", "rectangles", "width", w - a.dp(8), "height", h - a.dp(8), "page", page);
    canvas.translate(a.dp(4), a.dp(4));
    JSONArray items = a.state.optJSONArray("items");
    paint.setColor(alpha(a.accent, 75));
    for (int j = 0; j < items.length(); j++) {
      JSONObject it = items.optJSONObject(j);
      JSONArray bounds = boxes.optJSONArray(it.optString("id"));
      if (bounds == null) continue;
      RectF r = new RectF(bounds.optInt(0), bounds.optInt(1), bounds.optInt(2), bounds.optInt(3));
      String key = it.optString("key");
      if (it.optInt("w") > 1 || it.optInt("h") > 1 || key.startsWith("!widget:")) {
        r.inset(1, 1);
        canvas.drawRoundRect(r, 4, 4, paint);
      } else {
        float half = Math.min(r.width(), r.height()) * .4f;
        float x = r.centerX(), y = r.centerY();
        Bitmap icon = key.equals("!folder") ? folder(it) : image(key);
        canvas.drawBitmap(icon, null, new RectF(x - half, y - half, x + half, y + half), paint);
      }
    }
    return thumbnail;
  }

  int folderColor(JSONObject it) {
    return new int[] {a.card, 0xff151b35, 0xff143657, 0xff103d39, 0xff472b56, 0xff202126, a.accent}
        [a.folderOpt(it, "folderColor")];
  }

  Bitmap folder(JSONObject item) {
    JSONArray keys = item.optJSONArray("members");
    int s = a.dp(68), shape = a.folderOpt(item, "folderShape");
    Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(b);
    Paint p = new Paint(3);
    Path outline = mask(shape == 4 ? 4 : shape + 1, s);
    if (shape != 3) {
      p.setColor(alpha(folderColor(item), a.folderOpt(item, "folderAlpha")));
      c.drawPath(outline, p);
    }
    c.save();
    if (shape != 3 && a.folderOpt(item, "folderClip") != 0) c.clipPath(outline);
    JSONArray tiles =
        a.call("op", "folderGeometry", "mode", a.folderOpt(item, "preview"), "count", keys.length())
            .optJSONArray("tiles");
    p.setColor(Color.WHITE);
    for (int i = 0; tiles != null && i < tiles.length(); i++) {
      JSONArray d = tiles.optJSONArray(i);
      float x = (float) d.optDouble(1) * s,
          y = (float) d.optDouble(2) * s,
          r = (float) d.optDouble(3) * s / 2;
      c.save();
      c.rotate((float) d.optDouble(4), x, y);
      c.drawBitmap(
          image(keys.optString(d.optInt(0))), null, new RectF(x - r, y - r, x + r, y + r), p);
      c.restore();
    }
    c.restore();
    if (shape != 3 && a.folderOpt(item, "folderOutline") == 1) {
      p.setColor(alpha(Color.WHITE, 72));
      p.setStrokeWidth(a.dp(2.2f));
      p.setStyle(Paint.Style.STROKE);
      c.drawPath(outline, p);
    }
    return b;
  }

  // Rebind a recycled row only if its badge and label structure are compatible.
  View recycle(String k, View old, boolean list) {
    return reuse(k, old, null, list ? "list" : "drawer");
  }

  View reuse(String k, View old, JSONObject parent, String region) {
    if (old instanceof LinearLayout
        && (!a.on("badges") || Badges.counts.getOrDefault(pkg(k), 0) == 0)) {
      LinearLayout tile = (LinearLayout) old;
      if (tile.getChildAt(0) instanceof FrameLayout
          && ((FrameLayout) tile.getChildAt(0)).getChildCount() == 1) {
        FrameLayout block = (FrameLayout) tile.getChildAt(0);
        a.fme.cancel(block);
        block.setScaleX(1);
        block.setScaleY(1);
        a.fme.cancel(tile);
        tile.setAlpha(1);
        tile.setScaleX(1);
        tile.setScaleY(1);
        tile.setPressed(false);
        bind((ImageView) block.getChildAt(0), k);
        String label = a.title(k);
        if (tile.getChildCount() > 1) ((TextView) tile.getChildAt(1)).setText(label);
        tile.setContentDescription(label);
        return tile;
      }
    }
    return tile(k, parent, region);
  }

  View tile(String k, JSONObject it, String region) {
    boolean list = region.equals("list"),
        drawer = list || region.equals("drawer") || region.equals("folder"),
        folder = k.equals("!folder");
    String type = drawer ? "drawer" : region;
    boolean member = region.equals("folder");
    String label = member || it == null ? "" : it.optString("title");
    if (label.isEmpty()) label = a.title(k);
    LinearLayout out = a.line(!list);
    out.setGravity(list ? 16 : 17);
    out.setContentDescription(label);
    int size = a.dp(list ? 40 : member ? a.folderOpt(it, "folderSize") : a.n(type + "Size"));
    if (!drawer) {
      int width =
          (a.width() - 2 * a.dp(a.n("padding"))) / a.n(region.equals("dock") ? "slots" : "cols");
      size = Math.max(1, Math.min(size, width - a.dp(2)));
    }

    FrameLayout block = new FrameLayout(a);
    ImageView iv = new ImageView(a);
    if (drawer && !folder) bind(iv, k);
    else iv.setImageBitmap(folder ? folder(it) : image(k));
    if (a.on("mono")) {
      ColorMatrix cm = new ColorMatrix();
      cm.setSaturation(0);
      iv.setColorFilter(new ColorMatrixColorFilter(cm));
    }
    block.addView(iv, new FrameLayout.LayoutParams(F, F, 17));
    int count = Badges.counts.getOrDefault(pkg(k), 0);
    if (folder)
      for (String app : strings(it.optJSONArray("members")))
        count += Badges.counts.getOrDefault(pkg(app), 0);
    if (folder && a.folderOpt(it, "folderCount") == 1) {
      TextView number = a.ui.center("" + it.optJSONArray("members").length(), 10, Color.WHITE);
      number.setBackground(a.shape(0xff1457b5, 16));
      block.addView(
          number, new FrameLayout.LayoutParams(a.dp(20), a.dp(18), Gravity.END | Gravity.BOTTOM));
    } else if (count > 0 && a.n("badges") > 0) {
      boolean dot = a.n("badges") == 1;
      int d = a.dp(dot ? 9 : a.n("badgeSize"));
      int c = a.n("corner");
      TextView badge = a.text(dot ? "" : (count > 99 ? "99+" : "" + count), 10, Color.WHITE);
      badge.setBackground(
          a.shape(
              new int[] {a.dark ? 0xffbf3919 : a.accent, 0xffe13039, 0xff1d66db, 0xff007958}
                  [a.n("badgeTone")],
              30));
      badge.setGravity(17);
      block.addView(
          badge, new FrameLayout.LayoutParams(d, d, (c % 2 == 0 ? 5 : 3) | (c < 2 ? 48 : 80)));
    }
    boolean show = member ? a.folderOpt(it, "folderLabels") == 1 : list || a.on(type + "Labels");
    if (list) {
      out.setPadding(a.dp(18), 0, a.dp(18), 0);
      out.addView(block, size, size);
    } else {
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
      lp.weight = 0;
      out.addView(block, lp);
    }
    if (show) {
      TextView t = a.text(label, list ? 16 : a.n("textSize"), drawer ? a.ink : a.homeInk);
      t.setGravity(list ? 16 : 17);
      if (region.equals("folder") && a.n("textSize") > 10) {
        t.setAutoSizeTextTypeUniformWithConfiguration(
            10, a.n("textSize"), 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        t.setIncludeFontPadding(false);
      }
      if (region.equals("drawer")) {
        t.setIncludeFontPadding(false);
        t.setMinLines(a.on("wrap") ? 2 : 1);
      }
      if (drawer) {
        t.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_SIMPLE);
        t.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE);
      }
      t.setMaxLines(a.on("wrap") ? 2 : 1);
      t.setEllipsize(TextUtils.TruncateAt.END);
      t.setPadding(
          a.dp(list ? 18 : 2), list ? 0 : a.dp(region.equals("drawer") ? 9 : 3), a.dp(2), 0);
      t.setTypeface(
          Typeface.create(
              new String[] {
                    "sans", "sans-serif-medium", "sans-serif-condensed", "serif", "monospace"
                  }
                  [a.n("font")],
              0));
      if (region.equals("drawer") && a.n("font") == 0)
        t.setTypeface(Typeface.create("sans-serif-condensed", 0));
      if (!drawer && a.on("shadow")) t.setShadowLayer(a.dp(3), 0, 1, 0xee000000);
      out.addView(t, F, W);
    }
    out.setBackground(
        new RippleDrawable(ColorStateList.valueOf(0x33aaaaaa), null, a.shape(Color.WHITE, 16)));
    return out;
  }

  ImageView symbol(String name, int color) {
    ImageView v = new ImageView(a);
    Bitmap b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(b);
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    p.setColor(color);
    p.setStrokeWidth(8);
    p.setStyle(Paint.Style.STROKE);
    p.setStrokeCap(Paint.Cap.ROUND);
    if (name.equals("search")) {
      c.drawCircle(39, 39, 26, p);
      c.drawLine(59, 59, 83, 83, p);
    } else {
      c.drawRoundRect(new RectF(38, 10, 58, 53), 11, 11, p);
      c.drawArc(23, 18, 73, 69, 0, 180, false, p);
      c.drawLine(48, 71, 48, 85, p);
    }
    v.setImageBitmap(b);
    return v;
  }
}
