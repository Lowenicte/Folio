package org.folio.score.ui;

import android.content.Context;
import android.view.*;

/** Keeps the primary controls visible on phones, wrapping whole split controls as needed. */
final class FlowControls extends ViewGroup {
  private final int gap;

  FlowControls(Context context) {
    super(context);
    gap = Ui.dp(context, 8);
  }

  @Override
  protected void onMeasure(int widthSpec, int heightSpec) {
    int width = MeasureSpec.getSize(widthSpec), x = 0, y = 0, lineHeight = 0;
    for (int i = 0; i < getChildCount(); i++) {
      View child = getChildAt(i);
      if (child.getVisibility() == GONE) continue;
      child.measure(
          MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
          MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
      if (x > 0 && x + child.getMeasuredWidth() > width) {
        y += lineHeight + gap;
        x = 0;
        lineHeight = 0;
      }
      x += child.getMeasuredWidth() + gap;
      lineHeight = Math.max(lineHeight, child.getMeasuredHeight());
    }
    setMeasuredDimension(width, resolveSize(y + lineHeight, heightSpec));
  }

  @Override
  protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
    int width = right - left, x = 0, y = 0, lineHeight = 0;
    for (int i = 0; i < getChildCount(); i++) {
      View child = getChildAt(i);
      if (child.getVisibility() == GONE) continue;
      int w = child.getMeasuredWidth(), h = child.getMeasuredHeight();
      if (x > 0 && x + w > width) {
        y += lineHeight + gap;
        x = 0;
        lineHeight = 0;
      }
      child.layout(x, y, x + w, y + h);
      x += w + gap;
      lineHeight = Math.max(lineHeight, h);
    }
  }
}
