package org.folio.score.ui;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;

public final class Ui {
  public static final int BG = Color.rgb(246, 245, 240),
      PAPER = Color.WHITE,
      INK = Color.rgb(33, 46, 39),
      MUTED = Color.rgb(98, 111, 100),
      GREEN = Color.rgb(55, 99, 79),
      PALE = Color.rgb(231, 236, 221),
      LINE = Color.rgb(226, 229, 218);

  public static int dp(Context c, float n) {
    return Math.round(n * c.getResources().getDisplayMetrics().density);
  }

  public static GradientDrawable bg(int color, int radius) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(radius);
    return d;
  }

  public static TextView text(Context c, String text, int sp, int color) {
    TextView v = new TextView(c);
    v.setText(text);
    v.setTextSize(sp);
    v.setTextColor(color);
    v.setFontFeatureSettings("kern");
    return v;
  }

  public static TextView title(Context c, String text, int sp) {
    TextView v = text(c, text, sp, INK);
    v.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    return v;
  }

  public static LinearLayout column(Context c) {
    LinearLayout l = new LinearLayout(c);
    l.setOrientation(LinearLayout.VERTICAL);
    return l;
  }

  public static LinearLayout row(Context c) {
    LinearLayout l = new LinearLayout(c);
    l.setOrientation(LinearLayout.HORIZONTAL);
    l.setGravity(Gravity.CENTER_VERTICAL);
    return l;
  }

  public static void pad(View v, int l, int t, int r, int b) {
    v.setPadding(
        dp(v.getContext(), l), dp(v.getContext(), t), dp(v.getContext(), r), dp(v.getContext(), b));
  }

  public static TextView button(Context c, String text, boolean primary, Runnable action) {
    TextView v = title(c, text, 14);
    v.setGravity(Gravity.CENTER);
    v.setTextColor(primary ? Color.WHITE : GREEN);
    v.setMinHeight(dp(c, 48));
    pad(v, 16, 10, 16, 10);
    GradientDrawable shape = bg(primary ? GREEN : PALE, dp(c, 14));
    v.setBackground(
        new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x22669955), shape, null));
    v.setFocusable(true);
    v.setContentDescription(text);
    v.setOnClickListener(w -> action.run());
    return v;
  }

  public static TextView small(Context c, String text, Runnable action) {
    TextView v = button(c, text, false, action);
    v.setTextSize(13);
    pad(v, 12, 8, 12, 8);
    return v;
  }

  public static void active(TextView view, boolean active) {
    view.setSelected(active);
    view.setTextColor(active ? Color.WHITE : GREEN);
    view.setBackground(
        new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x336E927A),
            bg(active ? GREEN : PALE, dp(view.getContext(), 14)),
            null));
    androidx.core.view.ViewCompat.setStateDescription(view, active ? "已开启" : "未开启");
  }

  public static void gap(LinearLayout parent, int size) {
    View v = new View(parent.getContext());
    parent.addView(
        v,
        parent.getOrientation() == LinearLayout.VERTICAL
            ? new LinearLayout.LayoutParams(1, dp(parent.getContext(), size))
            : new LinearLayout.LayoutParams(dp(parent.getContext(), size), 1));
  }

  public static LinearLayout.LayoutParams weight() {
    return new LinearLayout.LayoutParams(0, -2, 1);
  }

  public static void insets(Activity a, View root) {
    root.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          if (android.os.Build.VERSION.SDK_INT >= 30) {
            android.graphics.Insets i =
                insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(i.left, i.top, i.right, i.bottom);
          } else
            v.setPadding(
                insets.getSystemWindowInsetLeft(),
                insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(),
                insets.getSystemWindowInsetBottom());
          return insets;
        });
    a.getWindow()
        .getDecorView()
        .setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
  }

  public static void toast(Context c, String text) {
    Toast.makeText(c, text, Toast.LENGTH_LONG).show();
  }

  public static ScrollView scroll(Context context, View content) {
    ScrollView scroll = new ScrollView(context);
    scroll.addView(content);
    return scroll;
  }

  public static GradientDrawable fieldBackground(Context c) {
    GradientDrawable shape = bg(Color.WHITE, dp(c, 12));
    shape.setStroke(dp(c, 1), 0xFFB6C4B7);
    return shape;
  }

  public static void divider(LinearLayout parent) {
    View line = new View(parent.getContext());
    line.setBackgroundColor(LINE);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(parent.getContext(), 1));
    lp.topMargin = dp(parent.getContext(), 5);
    lp.bottomMargin = dp(parent.getContext(), 5);
    parent.addView(line, lp);
  }

  public static TextView select(Context c, String value, Runnable action) {
    TextView v = small(c, value + "  ▾", action);
    v.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    v.setBackground(fieldBackground(c));
    v.setMinHeight(dp(c, 48));
    tapOnly(v);
    return v;
  }

  /** Open menus only on a completed tap, never on a drag (including a drag back inside). */
  public static void tapOnly(View view) {
    int slop = ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
    view.setOnTouchListener(
        new View.OnTouchListener() {
          private float downX, downY;
          private boolean tracking, cancelled;

          @Override
          public boolean onTouch(View v, MotionEvent event) {
            if (!v.isEnabled()) return false;
            switch (event.getActionMasked()) {
              case MotionEvent.ACTION_DOWN -> {
                downX = event.getX();
                downY = event.getY();
                tracking = true;
                cancelled = false;
                v.setPressed(true);
              }
              case MotionEvent.ACTION_MOVE -> {
                if (Math.hypot(event.getX() - downX, event.getY() - downY) > slop
                    || event.getX() < 0
                    || event.getX() >= v.getWidth()
                    || event.getY() < 0
                    || event.getY() >= v.getHeight()) cancelled = true;
                if (cancelled) v.setPressed(false);
              }
              case MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                cancelled = true;
                v.setPressed(false);
              }
              case MotionEvent.ACTION_UP -> {
                boolean tap =
                    tracking
                        && !cancelled
                        && Math.hypot(event.getX() - downX, event.getY() - downY) <= slop
                        && event.getX() >= 0
                        && event.getX() < v.getWidth()
                        && event.getY() >= 0
                        && event.getY() < v.getHeight();
                tracking = false;
                v.setPressed(false);
                if (tap) v.performClick();
              }
            }
            return true;
          }
        });
  }

  // The app uses native ComponentActivity themes, not AppCompat widgets.
  @android.annotation.SuppressLint("AppCompatCustomView")
  public static Spinner spinner(Context c) {
    Spinner v =
        new Spinner(c, Spinner.MODE_DROPDOWN) {
          @Override
          protected void onDraw(android.graphics.Canvas canvas) {
            super.onDraw(canvas);
            android.graphics.Paint p = new android.graphics.Paint(3);
            p.setColor(GREEN);
            float x = getWidth() - dp(c, 18), y = getHeight() / 2f;
            android.graphics.Path arrow = new android.graphics.Path();
            arrow.moveTo(x - dp(c, 4), y - dp(c, 2));
            arrow.lineTo(x + dp(c, 4), y - dp(c, 2));
            arrow.lineTo(x, y + dp(c, 3));
            arrow.close();
            canvas.drawPath(arrow, p);
          }
        };
    v.setBackground(fieldBackground(c));
    v.setMinimumHeight(dp(c, 48));
    pad(v, 8, 2, 34, 2);
    v.setPopupBackgroundDrawable(fieldBackground(c));
    tapOnly(v);
    return v;
  }

  public static EditText input(Context c, String hint, String value) {
    EditText e = new EditText(c);
    e.setTextSize(16);
    e.setSingleLine(true);
    e.setBackground(fieldBackground(c));
    e.setTextColor(INK);
    e.setHintTextColor(MUTED);
    e.setMinHeight(dp(c, 46));
    e.setHint(hint);
    e.setText(value);
    pad(e, 12, 8, 12, 8);
    return e;
  }

  public static HorizontalScrollView horizontal(Context c, LinearLayout row) {
    HorizontalScrollView s = new HorizontalScrollView(c);
    s.setHorizontalScrollBarEnabled(false);
    s.addView(row);
    return s;
  }
}
