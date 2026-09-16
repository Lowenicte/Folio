package org.folio.score.ui;

import android.graphics.Color;
import android.graphics.Rect;
import android.view.*;
import android.widget.*;

/** Shared anchored picker placement, including narrow screens and on-screen keyboards. */
final class PickerPopup {
  private final View anchor, body;
  private final PopupWindow window;
  private int placedX = -1, placedY = -1, placedHeight = -1;

  PickerPopup(View anchor, View body) {
    this.anchor = anchor;
    this.body = body;
    var context = anchor.getContext();
    var shape = Ui.bg(0xFFFDFDF8, Ui.dp(context, 22));
    shape.setStroke(Ui.dp(context, 1), Ui.LINE);
    body.setBackground(shape);
    window =
        new PopupWindow(
            body,
            Math.min(
                Ui.dp(context, 400),
                context.getResources().getDisplayMetrics().widthPixels - Ui.dp(context, 24)),
            -2,
            true);
    window.setBackgroundDrawable(Ui.bg(Color.TRANSPARENT, 0));
    window.setOutsideTouchable(true);
    // placement() uses screen coordinates, including when the anchor belongs to a dialog.
    if (android.os.Build.VERSION.SDK_INT >= 29) window.setIsLaidOutInScreen(true);
    window.setElevation(Ui.dp(context, 20));
    window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    window.setEnterTransition(new android.transition.Fade().setDuration(140));
    body.setFocusableInTouchMode(true);
    body.requestFocus();
    body.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          body.post(this::place);
          return insets;
        });
    body.getViewTreeObserver().addOnGlobalLayoutListener(this::place);
  }

  void dismiss() {
    window.dismiss();
  }

  private int[] placement() {
    var context = anchor.getContext();
    Rect frame = new Rect();
    anchor.getWindowVisibleDisplayFrame(frame);
    int screenHeight = context.getResources().getDisplayMetrics().heightPixels;
    int bottom = frame.bottom;
    // Edge-to-edge activities are not resized by the IME. Respect explicit IME insets too.
    for (View view : new View[] {anchor, body}) {
      var insets = androidx.core.view.ViewCompat.getRootWindowInsets(view);
      if (insets != null) {
        int ime = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime()).bottom;
        if (ime > 0) bottom = Math.min(bottom, screenHeight - ime);
      }
    }
    int margin = Ui.dp(context, 12);
    int available = Math.max(1, bottom - frame.top - margin * 2);
    int height =
        Math.min(
            available,
            Math.min(
                Ui.dp(context, 780), Math.max(Ui.dp(context, 320), Math.round(available * .82f))));
    int[] location = new int[2];
    anchor.getLocationOnScreen(location);
    int right = Math.min(frame.right, context.getResources().getDisplayMetrics().widthPixels);
    int x =
        Math.max(
            margin,
            Math.min(
                right - margin - window.getWidth(),
                location[0] + anchor.getWidth() - window.getWidth()));
    int y =
        Math.max(
            frame.top + margin,
            Math.min(
                location[1] + anchor.getHeight() + Ui.dp(context, 8), bottom - height - margin));
    return new int[] {x, y, height};
  }

  private void place() {
    if (!window.isShowing()) return;
    int[] p = placement();
    if (placedX == p[0] && placedY == p[1] && placedHeight == p[2]) return;
    placedX = p[0];
    placedY = p[1];
    placedHeight = p[2];
    window.update(p[0], p[1], window.getWidth(), p[2]);
  }

  public void show() {
    int[] p = placement();
    placedX = p[0];
    placedY = p[1];
    placedHeight = p[2];
    window.setHeight(p[2]);
    window.showAtLocation(anchor, Gravity.TOP | Gravity.LEFT, p[0], p[1]);
    body.post(this::place);
  }
}
