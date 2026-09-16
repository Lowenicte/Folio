package org.folio.score.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.transition.*;
import android.view.*;
import android.widget.*;

/** An anchored, scrollable menu with a non-interactive heading and generous action rows. */
public final class PanelMenu {
  private final Context context;
  private final LinearLayout body;
  private final PopupWindow window;

  public PanelMenu(View anchor, String title, String subtitle) {
    context = anchor.getContext();
    body = Ui.column(context);
    Ui.pad(body, 10, 8, 10, 10);
    GradientDrawable shape = Ui.bg(0xFFFDFDF8, Ui.dp(context, 22));
    shape.setStroke(Ui.dp(context, 1), Ui.LINE);
    body.setBackground(shape);
    LinearLayout heading = Ui.column(context);
    Ui.pad(heading, 14, 12, 14, 14);
    TextView label = Ui.text(context, "FOLIO  /  " + title, 11, Ui.MUTED);
    label.setLetterSpacing(.08f);
    heading.addView(label);
    if (!subtitle.isEmpty()) {
      Ui.gap(heading, 7);
      heading.addView(Ui.title(context, subtitle, 17));
    }
    heading.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
    androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
    body.addView(heading);
    divider();
    ScrollView scroll = Ui.scroll(context, body);
    scroll.setFillViewport(false);
    int width =
        Math.min(
            Ui.dp(context, 356),
            context.getResources().getDisplayMetrics().widthPixels - Ui.dp(context, 24));
    window = new PopupWindow(scroll, width, ViewGroup.LayoutParams.WRAP_CONTENT, true);
    window.setBackgroundDrawable(Ui.bg(Color.TRANSPARENT, 0));
    window.setOutsideTouchable(true);
    window.setElevation(Ui.dp(context, 20));
    window.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
    window.setEnterTransition(
        new TransitionSet()
            .addTransition(new Slide(Gravity.TOP))
            .addTransition(new Fade())
            .setDuration(200));
    window.setExitTransition(new Fade().setDuration(120));
  }

  public PanelMenu item(
      String icon, String title, String subtitle, boolean selected, Runnable action) {
    LinearLayout row = Ui.row(context);
    Ui.pad(row, 12, 12, 12, 12);
    row.setBackground(
        new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x2237634F),
            Ui.bg(selected ? Ui.PALE : Color.TRANSPARENT, Ui.dp(context, 14)),
            null));
    TextView glyph = Ui.title(context, icon, 20);
    glyph.setTextColor(Ui.GREEN);
    glyph.setGravity(Gravity.CENTER);
    row.addView(glyph, new LinearLayout.LayoutParams(Ui.dp(context, 32), Ui.dp(context, 40)));
    Ui.gap(row, 12);
    LinearLayout words = Ui.column(context);
    words.addView(Ui.title(context, title, 14));
    if (!subtitle.isEmpty()) {
      Ui.gap(words, 4);
      words.addView(Ui.text(context, subtitle, 11, Ui.MUTED));
    }
    row.addView(words, Ui.weight());
    Ui.gap(row, 8);
    row.addView(Ui.text(context, selected ? "✓" : "›", 18, Ui.GREEN));
    row.setFocusable(true);
    row.setOnClickListener(
        v -> {
          window.dismiss();
          action.run();
        });
    body.addView(row);
    return this;
  }

  public PanelMenu content(View view) {
    body.addView(view);
    return this;
  }

  public PanelMenu onDismiss(Runnable action) {
    window.setOnDismissListener(action::run);
    return this;
  }

  public PanelMenu divider() {
    View line = new View(context);
    line.setBackgroundColor(Ui.LINE);
    body.addView(line, new LinearLayout.LayoutParams(-1, Ui.dp(context, 1)));
    Ui.gap(body, 4);
    return this;
  }

  public void show(View anchor) {
    int maxHeight = (int) (context.getResources().getDisplayMetrics().heightPixels * .76f);
    body.measure(
        View.MeasureSpec.makeMeasureSpec(window.getWidth(), View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
    window.setHeight(Math.min(body.getMeasuredHeight(), maxHeight));
    int[] location = new int[2];
    anchor.getLocationOnScreen(location);
    int naturalLeft = location[0] + anchor.getWidth() - window.getWidth();
    int margin = Ui.dp(context, 12);
    int left =
        Math.max(
            margin,
            Math.min(
                naturalLeft,
                context.getResources().getDisplayMetrics().widthPixels
                    - margin
                    - window.getWidth()));
    window.showAsDropDown(anchor, left - naturalLeft, Ui.dp(context, 8), Gravity.END);
  }
}
