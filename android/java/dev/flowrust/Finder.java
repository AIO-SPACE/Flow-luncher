package dev.flowrust;

import static dev.flowrust.Home.*;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.ArrayList;
import org.json.JSONObject;

/** Local app search overlays its caller so closing it restores the drawer or home. */
final class Finder {
  private final Home a;
  FrameLayout overlay;
  private LinearLayout content, details;
  private EditText input;
  private ListView results;
  private int tab;
  private ArrayList<String> keys = new ArrayList<>();
  private String answer = "";
  private boolean empty;
  private BaseAdapter adapter;

  Finder(Home host) {
    a = host;
  }

  boolean showing() {
    return overlay != null;
  }

  void show() {
    if (showing()) {
      a.keyboard(input, true);
      return;
    }
    a.panels.close();
    a.studio.hide();
    a.drawer.setAccessibility(false);
    if (!a.drawer.open)
      a.desktop.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    tab = 0;
    overlay = new FrameLayout(a);
    overlay.setBackgroundColor(alpha(a.ui.scrim, 38));
    FlowEffects.setBackdropOwner(a, "finder", FlowEffects.blurRequested(a));
    overlay.setOnClickListener(v -> hide());
    content = a.line(true);
    content.setGravity(android.view.Gravity.TOP);
    content.setBackground(a.shape(FlowEffects.surfaceColor(a, a.bg), 21));
    content.setClickable(true);
    content.setElevation(a.dp(7));
    FrameLayout.LayoutParams panel = new FrameLayout.LayoutParams(F, F);
    panel.setMargins(a.dp(12), a.dp(10), a.dp(12), a.dp(12));
    overlay.addView(content, panel);
    LinearLayout header = a.line(false);
    TextView title = a.text("Find", 23, a.ink);
    title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    header.addView(title, a.ui.lp(0, F, 19, 0, 0, 0));
    ((LinearLayout.LayoutParams) title.getLayoutParams()).weight = 1f;
    header.addView(
        a.ui.tool(R.drawable.ic_gm_close_24, "Close search", a.muted, this::hide), a.dp(48), F);
    content.addView(header, F, a.dp(55));
    input = a.ui.search(content, "Find an app", a.card, query -> reload());
    input.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
    input.setOnEditorActionListener(
        (v, action, event) -> {
          if (event != null && event.getAction() != KeyEvent.ACTION_DOWN) return true;
          if (input.length() == 0) return true;
          if (!keys.isEmpty()) a.action(keys.get(0));
          else if (!answer.isEmpty()) copy();
          else web();
          return true;
        });
    details = a.line(true);
    content.addView(details, F, W);
    results = new ListView(a);
    results.setDivider(null);
    results.setPadding(0, 0, 0, a.dp(8));
    a.weight(content, results);
    a.root.addView(overlay, F, F);
    content.setAlpha(0f);
    content.setTranslationY(a.dp(16));
    a.fme.to(content, 1f, content.getTranslationX(), 0f, 1f, 1f);
    reload();
    a.keyboard(input, true);
  }

  void hide() {
    if (!showing()) return;
    a.quick.hide();
    a.keyboard(input, false);
    a.root.removeView(overlay);
    FlowEffects.setBackdropOwner(a, "finder", false);
    overlay = null;
    input = null;
    adapter = null;
    results = null;
    content = null;
    details = null;
    a.drawer.setAccessibility(true);
    if (!a.drawer.open)
      a.desktop.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
  }

  void reload() {
    if (!showing()) return;
    String query = input.getText().toString().trim();
    empty = query.isEmpty();
    JSONObject model = a.call("op", "find", "q", query, "tab", tab);
    keys = strings(model.optJSONArray("keys"));
    answer = model.isNull("answer") ? "" : model.optString("answer");
    details.removeAllViews();

    if (empty) {
      if (a.n("cards") != 0) a.drawer.showCards(details);
      LinearLayout tabs = a.line(false);
      String[] names = {"Frequent", "Recent", "Updated"};
      for (int i = 0; i < names.length; i++) {
        int next = i;
        TextView choice =
            a.button(
                names[i],
                i == tab ? a.accent : a.muted,
                () -> {
                  tab = next;
                  reload();
                  a.keyboard(input, false);
                });
        choice.setSelected(i == tab);
        if (i == tab) choice.setBackground(a.shape(alpha(a.accent, 15), 11));
        tabs.addView(choice, new LinearLayout.LayoutParams(0, a.dp(44), 1f));
      }
      details.addView(tabs, a.ui.lp(F, W, 12, 4, 12, 6));
    } else {
      if (!answer.isEmpty()) {
        TextView calc = a.button(answer + "   ·   Copy", a.accent, this::copy);
        calc.setBackground(a.shape(a.card, 13));
        details.addView(calc, a.ui.lp(F, a.dp(48), 14, 0, 14, 6));
      }
      TextView web = a.button("Search the web", a.accent, this::web);
      details.addView(web, a.ui.lp(F, a.dp(44), 14, 0, 14, 3));
    }

    if (adapter != null) {
      adapter.notifyDataSetChanged();
      results.setSelection(0);
      return;
    }
    adapter =
        new BaseAdapter() {
          public int getCount() {
            return keys.isEmpty() ? 1 : keys.size();
          }

          public Object getItem(int position) {
            return keys.isEmpty() ? null : keys.get(position);
          }

          public long getItemId(int position) {
            return position;
          }

          public boolean isEnabled(int position) {
            return !keys.isEmpty();
          }

          public View getView(int position, View old, ViewGroup parent) {
            if (keys.isEmpty()) {
              TextView status =
                  a.ui.center(empty ? "No app history yet" : "No matching apps", 15, a.muted);
              status.setLayoutParams(new AbsListView.LayoutParams(F, a.dp(52)));
              return status;
            }
            View tile = a.art.recycle(keys.get(position), old, true);
            tile.setLayoutParams(new AbsListView.LayoutParams(F, a.dp(56)));
            return tile;
          }
        };
    results.setAdapter(adapter);
    results.setOnItemClickListener(
        (list, view, position, id) -> {
          if (position >= 0 && position < keys.size()) a.openFrom(keys.get(position), view);
        });
    results.setOnItemLongClickListener(
        (list, view, position, id) -> {
          if (position < 0 || position >= keys.size()) return false;
          a.keyboard(input, false);
          a.panels.app(keys.get(position), view);
          return true;
        });
  }

  private void web() {
    if (input == null) return;
    String query = input.getText().toString().trim();
    if (query.isEmpty()) return;
    String[] providers = {
      "https://www.google.com/search?q=", "https://duckduckgo.com/?q=",
      "https://www.bing.com/search?q=", "https://search.brave.com/search?q="
    };
    if (a.launch(
        new Intent(Intent.ACTION_VIEW, Uri.parse(providers[a.n("engine")] + Uri.encode(query))))) {
      hide();
      if (a.on("close")) a.drawer.hide();
    }
  }

  private void copy() {
    a.getSystemService(ClipboardManager.class)
        .setPrimaryClip(ClipData.newPlainText("Result", answer));
    if (Build.VERSION.SDK_INT < 33) a.say("Result copied");
  }
}
