// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omrlab;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.concurrent.*;
import org.folio.omr.LayoutProbe;

/** Standalone offline research shell; never modifies imported PDFs. */
public class LabActivity extends Activity {
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private Future<?> task;
  private volatile int generation;
  private Uri source;
  private boolean pdf = true;
  private int page = 0, pageCount = 1;
  private TextView status;
  private Button previous, next, export, cancel;
  private Preview preview;
  private LayoutProbe.Result result;
  private String exportText;

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setPadding(dp(18), dp(12), dp(18), dp(10));
    root.setBackgroundColor(0xfff3f2eb);
    root.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          v.setPadding(
              dp(18),
              dp(12) + insets.getSystemWindowInsetTop(),
              dp(18),
              dp(10) + insets.getSystemWindowInsetBottom());
          return insets;
        });
    TextView title = new TextView(this);
    title.setText("Folio · OMR 实验");
    title.setTextSize(23);
    title.setTextColor(0xff214b3e);
    root.addView(title);
    TextView note = new TextView(this);
    note.setText("Audiveris 数值核心移植验证 · 离线单页\n布局连接层仍为实验算法，尚未移植完整 GRID / 符号识别。");
    note.setTextSize(13);
    root.addView(note);
    LinearLayout controls = new LinearLayout(this);
    button(controls, "选择 PDF / 图片", () -> pick());
    button(controls, "开源许可", () -> licenses());
    root.addView(controls);
    status = new TextView(this);
    status.setText("选择钢琴双谱表页面，查看谱线与候选小节。原文件不会被修改。");
    status.setTextSize(14);
    status.setPadding(0, dp(4), 0, dp(4));
    root.addView(status);
    preview = new Preview();
    root.addView(preview, new LinearLayout.LayoutParams(-1, 0, 1));
    LinearLayout navigation = new LinearLayout(this);
    previous = button(navigation, "上一页", () -> load(page - 1));
    next = button(navigation, "下一页", () -> load(page + 1));
    cancel = button(navigation, "取消", () -> cancelAnalysis());
    export = button(navigation, "导出记录", () -> export());
    root.addView(navigation);
    setContentView(root);
    setBusy(false);
    if (state != null && state.containsKey("source")) {
      source = Uri.parse(state.getString("source"));
      pdf = state.getBoolean("pdf");
      pageCount = state.getInt("pages", 1);
      load(state.getInt("page"));
    }
  }

  private int dp(int value) {
    return Math.round(value * getResources().getDisplayMetrics().density);
  }

  private Button button(LinearLayout row, String label, Runnable action) {
    Button b = new Button(this);
    b.setText(label);
    b.setTextSize(12);
    b.setAllCaps(false);
    b.setOnClickListener(v -> action.run());
    row.addView(b, new LinearLayout.LayoutParams(0, dp(48), 1));
    return b;
  }

  private void pick() {
    Intent i =
        new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .setType("*/*")
            .addCategory(Intent.CATEGORY_OPENABLE);
    i.putExtra(
        Intent.EXTRA_MIME_TYPES, new String[] {"application/pdf", "image/png", "image/jpeg"});
    startActivityForResult(i, 1);
  }

  @Override
  protected void onActivityResult(int request, int code, Intent data) {
    super.onActivityResult(request, code, data);
    if (code != RESULT_OK || data == null || data.getData() == null) return;
    if (request == 1) {
      source = data.getData();
      String mime = data.getType();
      if (mime == null) mime = getContentResolver().getType(source);
      pdf =
          "application/pdf".equals(mime)
              || (source.getLastPathSegment() != null
                  && source
                      .getLastPathSegment()
                      .toLowerCase(java.util.Locale.ROOT)
                      .endsWith(".pdf"));
      pageCount = 1;
      try {
        getContentResolver()
            .takePersistableUriPermission(source, Intent.FLAG_GRANT_READ_URI_PERMISSION);
      } catch (SecurityException ignored) {
      }
      load(0);
    } else if (request == 2 && exportText != null) {
      Uri target = data.getData();
      String text = exportText;
      worker.submit(
          () -> {
            try (OutputStream out = getContentResolver().openOutputStream(target, "wt")) {
              if (out == null) throw new IOException("无法写入");
              out.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
              runOnUiThread(() -> status.setText("调试记录已导出"));
            } catch (Exception e) {
              runOnUiThread(() -> status.setText("导出失败：" + e.getMessage()));
            }
          });
    }
  }

  private void load(int requestedPage) {
    if (source == null || requestedPage < 0 || requestedPage >= pageCount) return;
    if (task != null) task.cancel(true);
    int token = ++generation;
    Uri input = source;
    boolean isPdf = pdf;
    page = requestedPage;
    result = null;
    setBusy(true);
    status.setText("正在后台解析第 " + (page + 1) + " 页…");
    task =
        worker.submit(
            () -> {
              Bitmap bitmap = null;
              try {
                int pages = 1;
                if (isPdf) {
                  try (ParcelFileDescriptor fd =
                      getContentResolver().openFileDescriptor(input, "r")) {
                    if (fd == null) throw new IOException("无法打开 PDF");
                    try (PdfRenderer renderer = new PdfRenderer(fd)) {
                      pages = renderer.getPageCount();
                      try (PdfRenderer.Page p = renderer.openPage(requestedPage)) {
                        double factor =
                            Math.min(
                                1600.0 / p.getWidth(),
                                Math.sqrt(3_700_000.0 / (p.getWidth() * (double) p.getHeight())));
                        bitmap =
                            Bitmap.createBitmap(
                                Math.max(1, (int) Math.round(p.getWidth() * factor)),
                                Math.max(1, (int) Math.round(p.getHeight() * factor)),
                                Bitmap.Config.ARGB_8888);
                        bitmap.eraseColor(Color.WHITE);
                        p.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                      }
                    }
                  }
                } else {
                  BitmapFactory.Options options = new BitmapFactory.Options();
                  options.inJustDecodeBounds = true;
                  try (InputStream in = getContentResolver().openInputStream(input)) {
                    BitmapFactory.decodeStream(in, null, options);
                  }
                  if (options.outWidth < 1 || options.outHeight < 1)
                    throw new IOException("无法解码图片");
                  options.inSampleSize = 1;
                  while ((long) (options.outWidth / options.inSampleSize)
                          * (options.outHeight / options.inSampleSize)
                      > 3_700_000) options.inSampleSize *= 2;
                  options.inJustDecodeBounds = false;
                  try (InputStream in = getContentResolver().openInputStream(input)) {
                    bitmap = BitmapFactory.decodeStream(in, null, options);
                  }
                  if (bitmap == null) throw new IOException("无法解码图片");
                  if (bitmap.hasAlpha()) {
                    Bitmap white =
                        Bitmap.createBitmap(
                            bitmap.getWidth(), bitmap.getHeight(), Bitmap.Config.ARGB_8888);
                    white.eraseColor(Color.WHITE);
                    new Canvas(white).drawBitmap(bitmap, 0, 0, null);
                    bitmap.recycle();
                    bitmap = white;
                  }
                }
                var detected = AndroidProbe.analyze(bitmap);
                Bitmap completed = bitmap;
                int total = pages;
                runOnUiThread(
                    () -> {
                      if (token != generation || isDestroyed()) {
                        completed.recycle();
                        return;
                      }
                      pageCount = total;
                      result = detected;
                      preview.replace(completed);
                      status.setText(
                          "第 "
                              + (page + 1)
                              + " / "
                              + pageCount
                              + " 页 · 谱表 "
                              + detected.staves().size()
                              + " · 候选小节 "
                              + detected.measures().size()
                              + "\n间距 "
                              + detected.interline()
                              + " px · 核心计算 "
                              + detected.millis()
                              + " ms（不含 PDF 渲染）");
                      setBusy(false);
                    });
              } catch (Exception | OutOfMemoryError error) {
                if (bitmap != null) bitmap.recycle();
                runOnUiThread(
                    () -> {
                      if (token != generation || isDestroyed()) return;
                      status.setText(
                          "分析未完成：" + error.getClass().getSimpleName() + " · " + error.getMessage());
                      setBusy(false);
                    });
              }
            });
  }

  private void setBusy(boolean busy) {
    previous.setEnabled(!busy && source != null && page > 0);
    next.setEnabled(!busy && source != null && page + 1 < pageCount);
    export.setEnabled(!busy && result != null);
    cancel.setEnabled(busy);
  }

  private void cancelAnalysis() {
    generation++;
    if (task != null) task.cancel(true);
    setBusy(false);
    status.setText("已取消，可重新选择文件或页面");
  }

  private void export() {
    try {
      exportText = AndroidProbe.diagnostics(result, page, pageCount).toString(2);
      startActivityForResult(
          new Intent(Intent.ACTION_CREATE_DOCUMENT)
              .setType("application/json")
              .addCategory(Intent.CATEGORY_OPENABLE)
              .putExtra(Intent.EXTRA_TITLE, "folio-omr-port-page-" + (page + 1) + ".json"),
          2);
    } catch (Exception e) {
      status.setText(e.getMessage());
    }
  }

  private void licenses() {
    try (InputStream in = getAssets().open("OPEN_SOURCE.txt")) {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      byte[] buffer = new byte[8192];
      for (int n; (n = in.read(buffer)) != -1; ) bytes.write(buffer, 0, n);
      TextView text = new TextView(this);
      text.setText(new String(bytes.toByteArray(), java.nio.charset.StandardCharsets.UTF_8));
      text.setPadding(dp(16), dp(12), dp(16), dp(12));
      ScrollView scroll = new ScrollView(this);
      scroll.addView(text);
      new AlertDialog.Builder(this)
          .setTitle("开源与实验范围")
          .setView(scroll)
          .setPositiveButton("关闭", null)
          .show();
    } catch (IOException e) {
      status.setText(e.getMessage());
    }
  }

  @Override
  protected void onSaveInstanceState(Bundle state) {
    super.onSaveInstanceState(state);
    if (source != null) {
      state.putString("source", source.toString());
      state.putBoolean("pdf", pdf);
      state.putInt("page", page);
      state.putInt("pages", pageCount);
    }
  }

  @Override
  protected void onDestroy() {
    generation++;
    if (task != null) task.cancel(true);
    worker.shutdownNow();
    if (preview.bitmap != null) preview.bitmap.recycle();
    super.onDestroy();
  }

  private final class Preview extends View {
    Bitmap bitmap;
    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    Preview() {
      super(LabActivity.this);
      setBackgroundColor(0xffdddcd5);
    }

    void replace(Bitmap next) {
      if (bitmap != null) bitmap.recycle();
      bitmap = next;
      invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
      super.onDraw(canvas);
      if (bitmap == null) return;
      float scale =
          Math.min(
              getWidth() / (float) bitmap.getWidth(), getHeight() / (float) bitmap.getHeight());
      float x = (getWidth() - bitmap.getWidth() * scale) / 2,
          y = (getHeight() - bitmap.getHeight() * scale) / 2;
      canvas.save();
      canvas.translate(x, y);
      canvas.scale(scale, scale);
      paint.setStyle(Paint.Style.FILL);
      paint.setColor(Color.WHITE);
      canvas.drawBitmap(bitmap, 0, 0, paint);
      if (result != null) {
        paint.setColor(0x22359871);
        for (var m : result.measures())
          canvas.drawRect(
              (float) m.left() * bitmap.getWidth(),
              (float) m.top() * bitmap.getHeight(),
              (float) m.right() * bitmap.getWidth(),
              (float) m.bottom() * bitmap.getHeight(),
              paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.5f / scale);
        paint.setColor(0xff25785c);
        for (var m : result.measures())
          canvas.drawRect(
              (float) m.left() * bitmap.getWidth(),
              (float) m.top() * bitmap.getHeight(),
              (float) m.right() * bitmap.getWidth(),
              (float) m.bottom() * bitmap.getHeight(),
              paint);
        paint.setColor(0xffaf623d);
        for (var s : result.staves()) {
          canvas.drawLine(
              (float) s.left(),
              (float) (s.top() + s.slope() * s.left()),
              (float) s.right(),
              (float) (s.top() + s.slope() * s.right()),
              paint);
          canvas.drawLine(
              (float) s.left(),
              (float) (s.bottom() + s.slope() * s.left()),
              (float) s.right(),
              (float) (s.bottom() + s.slope() * s.right()),
              paint);
        }
      }
      canvas.restore();
    }
  }
}
