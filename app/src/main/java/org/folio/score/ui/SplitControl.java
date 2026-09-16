package org.folio.score.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.RippleDrawable;
import android.view.*;
import android.widget.*;

/** One attached control: primary action on the left, settings on the right. */
final class SplitControl extends LinearLayout {
  private final TextView action, settings;
  private final View divider;

  SplitControl(Context context, TextView action, String description, Runnable details) {
    this(context, action, description, details, false);
  }

  // Native ComponentActivity theme; this glyph view does not require AppCompat text styling.
  @android.annotation.SuppressLint("AppCompatCustomView")
  SplitControl(
      Context context, TextView action, String description, Runnable details, boolean compact) {
    super(context);
    this.action = action;
    setOrientation(HORIZONTAL);
    setGravity(Gravity.CENTER_VERTICAL);
    setBaselineAligned(false);
    setClipToOutline(true);
    action.setSingleLine(true);
    action.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33769481), null, null));
    addView(action, new LayoutParams(-2, Ui.dp(context, compact ? 36 : 48)));
    divider = new View(context);
    addView(divider, new LayoutParams(Ui.dp(context, 1), Ui.dp(context, 24)));
    settings =
        new TextView(context) {
          private final android.graphics.Paint paint = new android.graphics.Paint(3);
          private final android.graphics.Path path = new android.graphics.Path();

          @Override
          protected void onDraw(android.graphics.Canvas canvas) {
            super.onDraw(canvas);
            paint.setColor(getCurrentTextColor());
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(Ui.dp(context, 1.5f));
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            paint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
            float x = getWidth() / 2f, y = getHeight() / 2f, d = Ui.dp(context, 4);
            path.reset();
            path.moveTo(x - d, y - d / 2);
            path.lineTo(x, y + d / 2);
            path.lineTo(x + d, y - d / 2);
            canvas.drawPath(path, paint);
          }
        };
    settings.setGravity(Gravity.CENTER);
    settings.setFocusable(true);
    settings.setOnClickListener(v -> details.run());
    Ui.tapOnly(settings);
    settings.setMinHeight(Ui.dp(context, compact ? 36 : 48));
    Ui.pad(settings, 0, 0, 0, 0);
    settings.setContentDescription(description);
    settings.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33769481), null, null));
    addView(
        settings,
        new LayoutParams(Ui.dp(context, compact ? 34 : 44), Ui.dp(context, compact ? 36 : 48)));
    active(false);
  }

  void active(boolean active) {
    setBackground(Ui.bg(active ? Ui.GREEN : Ui.PALE, Ui.dp(getContext(), 14)));
    action.setSelected(active);
    action.setTextColor(active ? Color.WHITE : Ui.GREEN);
    settings.setTextColor(active ? Color.WHITE : Ui.GREEN);
    divider.setBackgroundColor(active ? 0x55FFFFFF : 0x4437634F);
    androidx.core.view.ViewCompat.setStateDescription(action, active ? "已开启" : "未开启");
  }
}
