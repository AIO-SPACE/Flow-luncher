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

// A foreground on the actual target grid. All measurements share the Rust snap rules.
final class Guide extends Drawable {
  final Home.Cells grid;
  final Home a;
  final JSONObject item;
  final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  int x = -1, y = -1;
  String kind = "";
  float px, py;

  Guide(Home host, Home.Cells g, JSONObject it) {
    a = host;
    grid = g;
    item = it;
  }

  void update(float cx, float cy) {
    px = cx;
    py = cy;
    float col = (cx - grid.getPaddingLeft()) / grid.cellW(grid.getWidth()),
        row = cy * grid.r / Math.max(1, grid.getHeight());
    JSONObject cell =
        a.call(
            "op",
            "snap",
            "page",
            grid.which,
            "col",
            col,
            "row",
            row,
            "w",
            item.optInt("w"),
            "h",
            item.optInt("h"));
    if (x == cell.optInt("x") && y == cell.optInt("y")) {
      invalidateSelf();
      return;
    }
    JSONObject p =
        a.call(
            "op",
            "preview",
            "page",
            grid.which,
            "col",
            col,
            "row",
            row,
            "w",
            item.optInt("w"),
            "h",
            item.optInt("h"),
            "key",
            item.optString("key"),
            "id",
            item.optInt("id"));
    x = p.optInt("x");
    y = p.optInt("y");
    kind = p.optString("kind");
    invalidateSelf();
  }

  public void draw(Canvas c) {
    if (x < 0) return;
    float dx = grid.cellW(grid.getWidth()), dy = grid.getHeight() / (float) grid.r;
    if (a.on("hints")) {
      paint.setStyle(Paint.Style.FILL);
      Path star = new Path();
      for (int i = 0; i <= grid.c; i++)
        for (int j = 0; j <= grid.r; j++) {
          float xx = grid.getPaddingLeft() + dx * i, yy = dy * j;
          float t = Math.max(0, 1 - (float) Math.hypot((xx - px) / dx, (yy - py) / dy) / 2.3f);
          if (t <= 0) continue;
          float r = a.dp(3) + a.dp(10) * t;
          paint.setColor(alpha(Color.WHITE, (int) (t * 95)));
          star.reset();
          star.moveTo(xx - r, yy);
          star.quadTo(xx, yy, xx, yy - r);
          star.quadTo(xx, yy, xx + r, yy);
          star.quadTo(xx, yy, xx, yy + r);
          star.quadTo(xx, yy, xx - r, yy);
          c.drawPath(star, paint);
        }
    }
    if (!a.on("guides")) return;
    float left = grid.getPaddingLeft() + dx * x / 2, top = dy * y / 2;
    RectF box = new RectF(left, top, left + dx * item.optInt("w"), top + dy * item.optInt("h"));
    box.inset(a.dp(1.5f), a.dp(1.5f));
    int tint =
        kind.equals("blocked") ? 0xffff6859 : kind.equals("folder") ? 0xff65e6c0 : 0xff3387ff;
    float radius = kind.equals("folder") ? Math.min(dx, dy) / 2 : a.dp(11);
    paint.setStyle(Paint.Style.FILL);
    paint.setColor(alpha(tint, 15));
    c.drawRoundRect(box, radius, radius, paint);
    paint.setStyle(Paint.Style.STROKE);
    paint.setColor(alpha(tint, 88));
    paint.setStrokeWidth(a.dp(2));
    c.drawRoundRect(box, radius, radius, paint);
  }

  public void setAlpha(int v) {}

  public void setColorFilter(ColorFilter f) {}

  public int getOpacity() {
    return PixelFormat.TRANSLUCENT;
  }
}
