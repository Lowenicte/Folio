package org.folio.score.reader;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.util.*;
import org.folio.score.FolioApp;
import org.folio.score.data.Score;

/** One native canvas for every imported format. Pen coordinates are stored in page space. */
public final class ScoreCanvas extends View {
  public interface StructureListener {
    void selected(int index, int segment, float x);

    void row(int page, float left, float top, float right, float bottom);
  }

  public StructureListener structureListener;
  private org.folio.score.structure.ScoreStructure structure;
  private int cursor = -1;
  private float cursorFraction;
  private boolean measureHeld;
  private final Runnable holdMeasure = this::holdMeasure;

  private void holdMeasure() {
    if (!structureEditing
        && !drawing
        && !loading
        && !wasMulti
        && structure != null
        && structure.reviewed) measureHeld = selectMeasure(downX, downY);
  }

  private boolean selectMeasure(float px, float py) {
    if (structure == null || structureListener == null) return false;
    int p = pageAt(px, py);
    RectF r = spread && p == upperPage && p != page ? rightRect : pageRect;
    if (!r.contains(px, py)) return false;
    float x = (px - r.left) / r.width(), y = (py - r.top) / r.height();
    for (int i = 0; i < structure.measures.size(); i++) {
      var regions = structure.measures.get(i).regions();
      for (int segment = 0; segment < regions.size(); segment++) {
        var region = regions.get(segment);
        if (region.page == p
            && x >= region.left
            && x <= region.right
            && y >= region.top
            && y <= region.bottom) {
          structureListener.selected(i, segment, x);
          return true;
        }
      }
    }
    return false;
  }

  private boolean structureEditing, depth = true, animations = true;
  private int editorTop, editorBottom;

  public void editingInsets(int top, int bottom) {
    editorTop = top;
    editorBottom = bottom;
    invalidate();
  }

  private Picture previousFrame;
  private long transitionStart;
  private int transitionDirection;
  private final RectF transitionClip = new RectF();

  public void structure(org.folio.score.structure.ScoreStructure value) {
    structure = value;
    invalidate();
  }

  public void structureEditing(boolean value) {
    flush();
    structureEditing = value;
    previousFrame = null;
    invalidate();
  }

  public void cursor(int index, float fraction) {
    if (cursor == index && cursorFraction == fraction) return;
    cursor = index;
    cursorFraction = fraction;
    invalidate();
  }

  public void depth(boolean value) {
    depth = value;
    invalidate();
  }

  public void animations(boolean value) {
    animations = value;
    if (!value) previousFrame = null;
    invalidate();
  }

  public int visiblePage() {
    return page;
  }

  public interface Listener {
    void turn(PageTurnController.Command command);

    void center();

    void saved();

    void error(String message);

    default void penChanged(boolean enabled) {}
  }

  private final FolioApp app;
  private final Score score;
  private final PageWindow window;
  private final Map<Integer, List<Ink.Stroke>> ink = new HashMap<>();
  private final Deque<Ink.Stroke> redo = new ArrayDeque<>();
  private final RectF pageRect = new RectF(), rightRect = new RectF();
  private boolean spread, requestedSpread;

  public boolean drawing() {
    return drawing;
  }

  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
  private Bitmap bitmap, upperBitmap;
  private int upperPage, inkPage;
  private float split;
  private boolean splitGuide;

  public void splitGuide(boolean value) {
    splitGuide = value;
    invalidate();
  }

  private float seam() {
    return pageRect.top + pageRect.height() * split;
  }

  public void split(float value) {
    split = Math.max(.3f, Math.min(.7f, value));
    invalidate();
  }

  private PaperStyle paper = PaperStyle.IVORY;
  private ColorFilter paperFilter = paper.filter();
  private int page, generation, requestedPage, requestedUpper;
  private long loadingSince;
  private boolean lower,
      closed,
      loading = true,
      penMode,
      eraser,
      stylusOnly = true,
      wasMulti,
      drawing;
  private float zoom = 1, panX, panY, downX, downY, lastX, lastY;
  private Ink.Stroke active;
  private int inkColor = Color.rgb(44, 88, 150);
  private float inkWidth = .0025f;
  public Listener listener;
  private final ScaleGestureDetector scale;

  public ScoreCanvas(Context context, Score score) {
    super(context);
    this.score = score;
    split = score.split;
    app = (FolioApp) context.getApplicationContext();
    window = new PageWindow(app, score);
    setFocusable(true);
    // Keep a focus target in touch mode so Android does not consume the first pedal arrow
    // merely to leave touch mode before Activity.dispatchKeyEvent sees it.
    setFocusableInTouchMode(true);
    requestFocus();
    setContentDescription("乐谱。轻点左侧上一页，右侧下一页，中央隐藏工具栏；支持双指缩放与触控笔批注");
    scale =
        new ScaleGestureDetector(
            context,
            new ScaleGestureDetector.SimpleOnScaleGestureListener() {
              public boolean onScale(ScaleGestureDetector d) {
                zoom = Math.max(1, Math.min(4, zoom * d.getScaleFactor()));
                invalidate();
                return true;
              }
            });
  }

  public void display(PageTurnController state) {
    removeCallbacks(holdMeasure);
    requestedSpread = state.spread();
    requestedPage = state.page();
    requestedUpper = state.upperPage();
    request();
  }

  public void night(boolean value) {
    paper(value ? PaperStyle.NIGHT : PaperStyle.WHITE);
  }

  public void paper(PaperStyle value) {
    paper = value;
    paperFilter = value.filter();
    invalidate();
  }

  public void pen(boolean enabled) {
    penMode = enabled;
    eraser = false;
    if (listener != null) listener.penChanged(enabled);
  }

  public boolean pen() {
    return penMode;
  }

  public boolean fingerDrawing() {
    return penMode && !stylusOnly;
  }

  public void stylusOnly(boolean value) {
    stylusOnly = value;
  }

  public void eraser(boolean enabled) {
    eraser = enabled;
    penMode = true;
    if (listener != null) listener.penChanged(true);
  }

  public void color(int value) {
    inkColor = value;
    eraser = false;
  }

  public void width(float value) {
    inkWidth = value;
  }

  public void resetZoom() {
    zoom = 1;
    panX = panY = 0;
    invalidate();
  }

  public void undo() {
    List<Ink.Stroke> list = ink.get(inkPage);
    if (list != null && !list.isEmpty()) {
      redo.push(list.remove(list.size() - 1));
      save();
      invalidate();
    }
  }

  public void redo() {
    if (!redo.isEmpty()) {
      ink.computeIfAbsent(inkPage, k -> new ArrayList<>()).add(redo.pop());
      save();
      invalidate();
    }
  }

  @Override
  protected void onSizeChanged(int w, int h, int ow, int oh) {
    request();
  }

  private void request() {
    if (closed || getWidth() == 0 || getHeight() == 0) return;
    int token = ++generation;
    int width =
        Math.min(2200, Math.max(768, Math.round(Math.min(getWidth(), getHeight() * .8f) * 1.4f)));
    loading = true;
    loadingSince = android.os.SystemClock.uptimeMillis();
    // Keep the previous complete frame until BOTH target sources are ready.
    window.request(
        requestedPage,
        requestedUpper,
        width,
        new PageWindow.Listener() {
          public void ready(int bottom, int top, PageWindow.Page b, PageWindow.Page t) {
            if (closed || token != generation || !loading) return;
            flush();
            boolean changed = page != bottom || upperPage != top || spread != requestedSpread;
            previousFrame = null;
            if (changed
                && bitmap != null
                && animations
                && !structureEditing
                && spread == requestedSpread
                && zoom == 1
                && android.animation.ValueAnimator.areAnimatorsEnabled()) {
              previousFrame = new Picture();
              Canvas snapshot = previousFrame.beginRecording(getWidth(), getHeight());
              drawSheet(snapshot);
              previousFrame.endRecording();
              transitionClip.set(0, 0, getWidth(), getHeight());
              if (!spread && page == bottom) transitionClip.bottom = seam();
              else if (!spread && upperPage == top) transitionClip.top = seam();
              transitionDirection = (bottom + top >= page + upperPage) ? 1 : -1;
              transitionStart = android.os.SystemClock.uptimeMillis();
            }
            spread = requestedSpread;
            page = bottom;
            upperPage = top;
            lower = !spread && top != bottom;
            inkPage = page;
            if (changed) {
              redo.clear();
              zoom = 1;
              panX = panY = 0;
            }
            bitmap = b.bitmap();
            upperBitmap = t.bitmap();
            try {
              ink.computeIfAbsent(bottom, k -> Ink.decode(b.ink()));
              ink.computeIfAbsent(top, k -> Ink.decode(t.ink()));
            } catch (Exception e) {
              org.folio.score.diagnostics.Diagnostics.failure("ScoreCanvas", e);
              if (listener != null) listener.error("此页批注无法读取，原始数据已保留");
            }
            loading = false;
            invalidate();
          }

          public void failed(Throwable error) {
            if (!closed && token == generation) fail(error);
          }
        });
    if (bitmap == null) invalidate();
    postDelayed(
        () -> {
          if (!closed && token == generation && loading) invalidate();
        },
        180);
  }

  private void fail(Throwable e) {
    loading = false;
    invalidate();
    org.folio.score.diagnostics.Diagnostics.failure("page_render", e);
    if (listener != null)
      listener.error("页面载入失败：" + (e.getMessage() == null ? "文件无法渲染" : e.getMessage()));
  }

  @Override
  protected void onDraw(Canvas c) {
    if (previousFrame == null) {
      drawSheet(c);
      return;
    }
    float t = Math.min(1, (android.os.SystemClock.uptimeMillis() - transitionStart) / 170f);
    if (t >= 1) {
      previousFrame = null;
      drawSheet(c);
      return;
    }
    float eased = 1 - (1 - t) * (1 - t) * (1 - t);
    drawSheet(c);
    c.save();
    c.clipRect(transitionClip);
    c.drawColor(paper.surround);
    c.save();
    c.translate(-transitionDirection * getWidth() * eased, 0);
    c.drawPicture(previousFrame);
    c.restore();
    c.save();
    c.translate(transitionDirection * getWidth() * (1 - eased), 0);
    drawSheet(c);
    c.restore();
    c.restore();
    postInvalidateOnAnimation();
  }

  private void drawSheet(Canvas c) {
    c.save();
    // drawColor ignores translation unless the translated viewport is explicitly clipped.
    c.clipRect(0, 0, getWidth(), getHeight());
    c.drawColor(bitmap == null ? paper.paper : paper.surround);
    if (bitmap == null || (lower && upperBitmap == null)) {
      paint.setColorFilter(null);
      paint.setColor(paper == PaperStyle.NIGHT ? Color.LTGRAY : Color.DKGRAY);
      paint.setTextSize(16 * getResources().getDisplayMetrics().scaledDensity);
      paint.setTextAlign(Paint.Align.CENTER);
      c.drawText(loading ? "正在展开乐谱…" : "页面暂不可用", getWidth() / 2f, getHeight() / 2f, paint);
      c.restore();
      return;
    }
    float margin = 8 * getResources().getDisplayMetrics().density;
    float viewTop = structureEditing ? editorTop : 0;
    float viewHeight = Math.max(100, getHeight() - viewTop - (structureEditing ? editorBottom : 0));
    if (spread) {
      float aspectL = (float) bitmap.getWidth() / bitmap.getHeight();
      float aspectR =
          upperPage == page ? aspectL : (float) upperBitmap.getWidth() / upperBitmap.getHeight();
      float gap = (depth ? 2 : 8) * getResources().getDisplayMetrics().density * zoom;
      float h =
          Math.min(viewHeight - margin * 2, (getWidth() - margin * 3) / (aspectL + aspectR)) * zoom;
      float w = h * (aspectL + aspectR) + gap;
      panX =
          Math.max(
              -Math.max(0, (w - getWidth()) / 2),
              Math.min(Math.max(0, (w - getWidth()) / 2), panX));
      panY =
          Math.max(
              -Math.max(0, (h - getHeight()) / 2),
              Math.min(Math.max(0, (h - getHeight()) / 2), panY));
      float x = (getWidth() - w) / 2 + panX, y = viewTop + (viewHeight - h) / 2 + panY;
      pageRect.set(x, y, x + h * aspectL, y + h);
      rightRect.set(pageRect.right + gap, y, x + w, y + h);
      paperShadow(c, new RectF(pageRect.left, pageRect.top, rightRect.right, rightRect.bottom));
      drawPage(c, bitmap, page, pageRect);
      if (upperPage != page) drawPage(c, upperBitmap, upperPage, rightRect);
      else {
        paint.setColorFilter(null);
        paint.setColor(paper.paper);
        c.drawRect(rightRect, paint);
      }
      if (depth) bookSpine(c);
    } else {
      float fit =
          Math.min(
              (getWidth() - margin * 2) / bitmap.getWidth(),
              (viewHeight - margin * 2) / bitmap.getHeight());
      float w = bitmap.getWidth() * fit * zoom, h = bitmap.getHeight() * fit * zoom;
      panX =
          Math.max(
              -Math.max(0, (w - getWidth()) / 2),
              Math.min(Math.max(0, (w - getWidth()) / 2), panX));
      panY =
          Math.max(
              -Math.max(0, (h - getHeight()) / 2),
              Math.min(Math.max(0, (h - getHeight()) / 2), panY));
      float x = (getWidth() - w) / 2 + panX, y = viewTop + (viewHeight - h) / 2 + panY;
      pageRect.set(x, y, x + w, y + h);
      paperShadow(c, pageRect);
      if (lower) {
        drawPart(c, upperBitmap, upperPage, true);
        drawPart(c, bitmap, page, false);
        paint.setColorFilter(null);
        paint.setColor(0xAA37634F);
        paint.setStrokeWidth(2);
        c.drawLine(x, seam(), x + w, seam(), paint);
        paint.setColor(paper == PaperStyle.NIGHT ? Color.LTGRAY : 0xFF37634F);
        paint.setTextSize(11 * getResources().getDisplayMetrics().scaledDensity);
        paint.setTextAlign(Paint.Align.RIGHT);
        c.drawText("上 " + (upperPage + 1) + " · 下 " + (page + 1), x + w - 8, seam() - 8, paint);
      } else {
        drawPage(c, bitmap, page);
        if (splitGuide) {
          paint.setColor(0xAA37634F);
          paint.setStrokeWidth(2);
          c.drawLine(pageRect.left, seam(), pageRect.right, seam(), paint);
        }
      }
    }
    // A small delayed indicator, never a full-screen loading replacement during a turn.
    if (loading && android.os.SystemClock.uptimeMillis() - loadingSince >= 180) {
      paint.setColorFilter(null);
      float density = getResources().getDisplayMetrics().density;
      RectF badge =
          new RectF(
              getWidth() / 2f - 86 * density,
              getHeight() - 52 * density,
              getWidth() / 2f + 86 * density,
              getHeight() - 16 * density);
      paint.setColor(paper.paper);
      c.drawRoundRect(badge, 12 * density, 12 * density, paint);
      paint.setColor(paper == PaperStyle.NIGHT ? Color.LTGRAY : 0xFF37634F);
      paint.setTextSize(12 * getResources().getDisplayMetrics().scaledDensity);
      paint.setTextAlign(Paint.Align.CENTER);
      c.drawText("正在准备下一谱面…", badge.centerX(), badge.centerY() + 4 * density, paint);
    }
    c.restore();
  }

  private void drawPart(Canvas c, Bitmap b, int p, boolean upper) {
    c.save();
    c.clipRect(
        pageRect.left,
        upper ? pageRect.top : seam(),
        pageRect.right,
        upper ? seam() : pageRect.bottom);
    drawPage(c, b, p);
    c.restore();
  }

  private void drawPage(Canvas c, Bitmap b, int p) {
    drawPage(c, b, p, pageRect);
  }

  private void drawPage(Canvas c, Bitmap b, int p, RectF rect) {
    paint.setColorFilter(paperFilter);
    c.drawBitmap(b, null, rect, paint);
    paint.setColorFilter(null);
    c.save();
    c.clipRect(rect);
    drawStructure(c, p, rect);
    Ink.draw(c, ink.getOrDefault(p, List.of()), rect);
    if (active != null && inkPage == p) Ink.draw(c, List.of(active), rect);
    c.restore();
  }

  private void paperShadow(Canvas c, RectF r) {
    if (!depth) return;
    paint.setColorFilter(null);
    paint.setShader(null);
    float dp = getResources().getDisplayMetrics().density;
    for (int i = 7; i >= 1; i--) {
      paint.setColor((3 + (7 - i)) << 24);
      c.drawRoundRect(
          r.left - i * dp,
          r.top - i * dp * .5f,
          r.right + i * dp,
          r.bottom + i * dp,
          2 * dp,
          2 * dp,
          paint);
    }
    paint.setColor(paper.paper);
    c.drawRect(r, paint);
  }

  private void bookSpine(Canvas c) {
    float d = Math.min(pageRect.width() * .04f, 16 * getResources().getDisplayMetrics().density);
    paint.setColor(Color.WHITE);
    paint.setShader(
        new LinearGradient(
            pageRect.right - d,
            0,
            rightRect.left + d,
            0,
            new int[] {0x00000000, 0x24000000, 0x10000000, 0x00000000},
            new float[] {0, .48f, .52f, 1},
            Shader.TileMode.CLAMP));
    c.drawRect(pageRect.right - d, pageRect.top, rightRect.left + d, pageRect.bottom, paint);
    paint.setShader(null);
  }

  private void drawStructure(Canvas c, int p, RectF r) {
    if (structure == null) return;
    float dp = getResources().getDisplayMetrics().density;
    for (int i = 0; i < structure.measures.size(); i++) {
      var m = structure.measures.get(i);
      var active = m.regionAt(cursorFraction);
      int color =
          paper == PaperStyle.NIGHT
              ? 0xFF9EDABD
              : paper == PaperStyle.PARCHMENT
                  ? 0xFF866128
                  : paper == PaperStyle.SAGE ? 0xFF42624C : 0xFF376D79;
      for (var region : m.regions()) {
        if (region.page != p) continue;
        RectF box =
            new RectF(
                r.left + region.left * r.width(),
                r.top + region.top * r.height(),
                r.left + region.right * r.width(),
                r.top + region.bottom * r.height());
        if (structureEditing) {
          paint.setStyle(Paint.Style.FILL);
          paint.setColor((color & 0xFFFFFF) | 0x18000000);
          c.drawRect(box, paint);
          paint.setStyle(Paint.Style.STROKE);
          paint.setStrokeWidth(dp);
          paint.setColor((color & 0xFFFFFF) | 0xBB000000);
          c.drawRect(box, paint);
          paint.setStyle(Paint.Style.FILL);
          paint.setTextSize(11 * dp);
          paint.setTextAlign(Paint.Align.LEFT);
          String label =
              "" + (i + 1) + (region != m ? " · 续" : "") + (m.bpm > 0 ? " ♩" + m.bpm : "");
          float labelY = Math.max(r.top + 12 * dp, box.top - 3 * dp);
          float labelWidth = paint.measureText(label);
          float labelLeft = box.centerX() - (labelWidth + 6 * dp) / 2;
          paint.setColor(paper.paper);
          c.drawRoundRect(
              labelLeft,
              labelY - 11 * dp,
              labelLeft + labelWidth + 6 * dp,
              labelY + 2 * dp,
              3 * dp,
              3 * dp,
              paint);
          paint.setColor(color);
          c.drawText(label, labelLeft + 3 * dp, labelY, paint);
        }
        if (i == cursor && structure.enabled && !structureEditing && region == active) {
          float x = box.left + box.width() * (float) m.fractionIn(region, cursorFraction);
          paint.setColor(color);
          paint.setStrokeWidth(1.275f * dp);
          float y1 = box.top - box.height() * .15f, y2 = box.bottom + box.height() * .15f;
          c.drawLine(x, y1, x, y2, paint);
          c.drawLine(x - 4 * dp, y1, x + 4 * dp, y1, paint);
          c.drawLine(x - 4 * dp, y2, x + 4 * dp, y2, paint);
        }
      }
    }
    paint.setStyle(Paint.Style.FILL);
    paint.setColor(Color.WHITE);
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    if (bitmap == null) return true;
    if (e.getActionMasked() == MotionEvent.ACTION_DOWN) previousFrame = null;
    if (e.getPointerCount() > 1
        || e.getActionMasked() == MotionEvent.ACTION_UP
        || e.getActionMasked() == MotionEvent.ACTION_CANCEL
        || e.getActionMasked() == MotionEvent.ACTION_MOVE
            && Math.hypot(e.getX() - downX, e.getY() - downY)
                > ViewConfiguration.get(getContext()).getScaledTouchSlop())
      removeCallbacks(holdMeasure);
    if (measureHeld && e.getActionMasked() != MotionEvent.ACTION_DOWN) return true;
    if (structureEditing && !loading && structureListener != null) {
      if (e.getPointerCount() > 1 || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
        wasMulti = true;
        return true;
      }
      if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
        downX = e.getX();
        downY = e.getY();
        wasMulti = false;
        return true;
      }
      if (e.getActionMasked() == MotionEvent.ACTION_UP && !wasMulti) {
        int p = pageAt(downX, downY);
        RectF r = spread && p == upperPage && p != page ? rightRect : pageRect;
        if (!r.contains(downX, downY)
            || !r.contains(e.getX(), e.getY())
            || pageAt(e.getX(), e.getY()) != p) return true;
        float x = (e.getX() - r.left) / r.width(), y = (e.getY() - r.top) / r.height();
        if (Math.hypot(e.getX() - downX, e.getY() - downY)
            > 24 * getResources().getDisplayMetrics().density) {
          float x0 = (downX - r.left) / r.width(), y0 = (downY - r.top) / r.height();
          if (Math.abs(x - x0) > .08 && Math.abs(y - y0) > .025)
            structureListener.row(
                p, Math.min(x, x0), Math.min(y, y0), Math.max(x, x0), Math.max(y, y0));
        } else if (structure != null) {
          for (int i = 0; i < structure.measures.size(); i++) {
            var m = structure.measures.get(i);
            int segment = 0;
            boolean found = false;
            for (var region : m.regions()) {
              if (region.page == p
                  && x >= region.left
                  && x <= region.right
                  && y >= region.top
                  && y <= region.bottom) {
                structureListener.selected(i, segment, x);
                found = true;
                break;
              }
              segment++;
            }
            if (found) break;
          }
        }
        performClick();
      }
      return true;
    }
    boolean stylus =
        e.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS
            || e.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER;
    if ((loading || requestedPage != page || requestedUpper != upperPage)
        && (stylus || fingerDrawing())) return true;
    if (e.getPointerCount() > 1 && drawing && stylus) {
      if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
        add(e, true);
        invalidate();
      }
      if (e.getActionMasked() == MotionEvent.ACTION_POINTER_UP && e.getActionIndex() == 0) {
        finishStroke();
        drawing = false;
      }
      return true;
    }
    if (!drawing) scale.onTouchEvent(e);
    if (e.getPointerCount() > 1) {
      wasMulti = true;
      if (drawing) {
        active = null;
        drawing = false;
      }
      return true;
    }
    switch (e.getActionMasked()) {
      case MotionEvent.ACTION_DOWN -> {
        measureHeld = false;
        downX = lastX = e.getX();
        downY = lastY = e.getY();
        wasMulti = false;
        int destination = pageAt(e.getX(), e.getY());
        RectF targetRect =
            spread && destination == upperPage && upperPage != page ? rightRect : pageRect;
        drawing =
            !loading
                && requestedPage == page
                && requestedUpper == upperPage
                && ink.containsKey(destination)
                && (stylus || (penMode && !stylusOnly))
                && targetRect.contains(e.getX(), e.getY());
        if (!drawing && !stylus) postDelayed(holdMeasure, ViewConfiguration.getLongPressTimeout());
        if (drawing) {
          if (stylus && !penMode) pen(true);
          int selected = destination;
          if (selected != inkPage) redo.clear();
          inkPage = selected;
          getParent().requestDisallowInterceptTouchEvent(true);
          active = new Ink.Stroke(inkColor, inkWidth);
          add(e, stylus);
        }
        return true;
      }
      case MotionEvent.ACTION_MOVE -> {
        if (drawing) {
          add(e, stylus);
          invalidate();
        } else if (zoom > 1 && !scale.isInProgress()) {
          panX += e.getX() - lastX;
          panY += e.getY() - lastY;
          invalidate();
        }
        lastX = e.getX();
        lastY = e.getY();
        return true;
      }
      case MotionEvent.ACTION_UP -> {
        if (drawing) {
          add(e, stylus);
          finishStroke();
        } else if (!wasMulti
            && !scale.isInProgress()
            && Math.hypot(e.getX() - downX, e.getY() - downY)
                < 18 * getResources().getDisplayMetrics().density
            && listener != null) {
          if (e.getX() < getWidth() * .30f) listener.turn(PageTurnController.Command.PREVIOUS);
          else if (e.getX() > getWidth() * .70f) listener.turn(PageTurnController.Command.NEXT);
          else listener.center();
          performClick();
        }
        drawing = false;
        return true;
      }
      case MotionEvent.ACTION_CANCEL -> {
        active = null;
        drawing = false;
        invalidate();
        return true;
      }
    }
    return true;
  }

  private void add(MotionEvent e, boolean stylus) {
    if (active == null) return;
    for (int i = 0; i < e.getHistorySize(); i++)
      point(
          e.getHistoricalX(i),
          e.getHistoricalY(i),
          stylus ? e.getHistoricalPressure(i) : 1,
          e.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER);
    point(
        e.getX(),
        e.getY(),
        stylus ? e.getPressure() : 1,
        e.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER);
  }

  private int pageAt(float x, float y) {
    if (spread) return upperPage != page && rightRect.contains(x, y) ? upperPage : page;
    return lower && y < seam() ? upperPage : page;
  }

  private void point(float px, float py, float pressure, boolean toolEraser) {
    RectF rect = spread && inkPage == upperPage && upperPage != page ? rightRect : pageRect;
    if (spread && !rect.contains(px, py)) return;
    float x = Math.max(0, Math.min(1, (px - rect.left) / rect.width())),
        y = Math.max(0, Math.min(1, (py - rect.top) / rect.height()));
    // A stroke belongs to the half where it began; never leak it onto another source page.
    if (lower && ((inkPage == upperPage && y > split) || (inkPage == page && y < split))) return;
    if (eraser || toolEraser) {
      List<Ink.Stroke> list = ink.get(inkPage);
      if (list != null)
        list.removeIf(
            s ->
                s.points.stream()
                    .anyMatch(
                        p ->
                            Math.hypot(p.x() - x, (p.y() - y) * rect.height() / rect.width())
                                < .02));
    } else active.points.add(new Ink.Point(x, y, Math.max(.1f, Math.min(1, pressure))));
  }

  private void finishStroke() {
    if (active != null && !active.points.isEmpty()) {
      ink.computeIfAbsent(inkPage, k -> new ArrayList<>()).add(active);
      redo.clear();
    }
    active = null;
    save();
    invalidate();
  }

  public void flush() {
    if (drawing) {
      finishStroke();
      drawing = false;
    }
  }

  private void save() {
    int p = inkPage;
    String json = Ink.encode(ink.getOrDefault(p, List.of()));
    app.io.execute(
        () -> {
          try {
            app.store.saveInk(score.id, p, json);
            post(
                () -> {
                  if (listener != null && !closed) listener.saved();
                });
          } catch (Exception e) {
            org.folio.score.diagnostics.Diagnostics.failure("ScoreCanvas", e);
            post(
                () -> {
                  if (listener != null) listener.error("批注保存失败，请保留当前页面并重试");
                });
          }
        });
  }

  public void close() {
    flush();
    closed = true;
    generation++;
    previousFrame = null;
    window.close();
  }

  @Override
  public boolean performClick() {
    super.performClick();
    return true;
  }
}
