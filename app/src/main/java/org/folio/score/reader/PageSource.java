package org.folio.score.reader;

import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import androidx.exifinterface.media.ExifInterface;
import java.io.*;
import org.folio.score.data.Score;

/** Confined to one render worker. Only the visible page and its neighbours are rasterized. */
public final class PageSource implements Closeable {
  private final File directory;
  private PdfRenderer pdf;
  private final int count;

  public PageSource(File directory, Score score) throws IOException {
    this.directory = directory;
    count = score.pages;
    File file = new File(directory, "source.pdf");
    if (file.exists())
      pdf = new PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY));
  }

  public int count() {
    return pdf == null ? count : pdf.getPageCount();
  }

  public Bitmap render(int page, int width) throws IOException {
    return render(page, width, 8_000_000);
  }

  public Bitmap render(int page, int width, int maxPixels) throws IOException {
    width = Math.max(128, Math.min(2400, width));
    if (pdf != null) {
      try (PdfRenderer.Page p = pdf.openPage(page)) {
        int height = Math.max(1, Math.round(width * (float) p.getHeight() / p.getWidth()));
        if ((long) width * height > maxPixels) {
          width = (int) Math.sqrt((double) maxPixels * p.getWidth() / p.getHeight());
          height = Math.round(width * (float) p.getHeight() / p.getWidth());
        }
        RasterSize size = RasterSize.limit(width, height, maxPixels);
        Bitmap b = Bitmap.createBitmap(size.width(), size.height(), Bitmap.Config.ARGB_8888);
        b.eraseColor(Color.WHITE);
        p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
        return b;
      }
    }
    return image(
        new File(directory, String.format(java.util.Locale.ROOT, "page-%04d.jpg", page)),
        width,
        maxPixels);
  }

  /**
   * Analysis may normalize small scans to the engine's expected staff scale. Reading never
   * upscales.
   */
  public Bitmap renderForAnalysis(int page, int width, int maxPixels) throws IOException {
    if (pdf != null) return render(page, width, maxPixels);
    return image(
        new File(directory, String.format(java.util.Locale.ROOT, "page-%04d.jpg", page)),
        width,
        maxPixels,
        true);
  }

  public static Bitmap image(File f, int width) throws IOException {
    return image(f, width, 8_000_000);
  }

  private static Bitmap image(File f, int width, int maxPixels) throws IOException {
    return image(f, width, maxPixels, false);
  }

  private static Bitmap image(File f, int width, int maxPixels, boolean upscale)
      throws IOException {
    BitmapFactory.Options opts = new BitmapFactory.Options();
    opts.inJustDecodeBounds = true;
    BitmapFactory.decodeFile(f.getPath(), opts);
    if (opts.outWidth <= 0 || opts.outHeight <= 0) throw new IOException("无法解码图片：" + f.getName());
    int orientation =
        new ExifInterface(f)
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
    opts.inSampleSize = 1;
    while (Math.max(opts.outWidth, opts.outHeight) / opts.inSampleSize > Math.max(width * 2, 1600)
        || (long) (opts.outWidth / opts.inSampleSize) * (opts.outHeight / opts.inSampleSize)
            > maxPixels) opts.inSampleSize *= 2;
    opts.inJustDecodeBounds = false;
    opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
    Bitmap b = BitmapFactory.decodeFile(f.getPath(), opts);
    if (b == null) throw new IOException("图片已损坏");
    Matrix m = new Matrix();
    switch (orientation) {
      case ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.setScale(-1, 1);
      case ExifInterface.ORIENTATION_ROTATE_180 -> m.setRotate(180);
      case ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.setScale(1, -1);
      case ExifInterface.ORIENTATION_TRANSPOSE -> {
        m.setRotate(90);
        m.postScale(-1, 1);
      }
      case ExifInterface.ORIENTATION_ROTATE_90 -> m.setRotate(90);
      case ExifInterface.ORIENTATION_TRANSVERSE -> {
        m.setRotate(-90);
        m.postScale(-1, 1);
      }
      case ExifInterface.ORIENTATION_ROTATE_270 -> m.setRotate(-90);
    }
    if (!m.isIdentity()) {
      Bitmap rotated = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
      if (rotated != b) b.recycle();
      b = rotated;
    }
    float ratio =
        Math.min(
            upscale ? Float.MAX_VALUE : 1f,
            Math.min(
                width / (float) b.getWidth(),
                (float) Math.sqrt(maxPixels / ((double) b.getWidth() * b.getHeight()))));
    if (ratio != 1) {
      RasterSize size =
          RasterSize.limit(
              Math.max(1, Math.round(b.getWidth() * ratio)),
              Math.max(1, Math.round(b.getHeight() * ratio)),
              maxPixels);
      Bitmap resized = Bitmap.createScaledBitmap(b, size.width(), size.height(), true);
      if (resized != b) b.recycle();
      b = resized;
    }
    return b;
  }

  @Override
  public void close() {
    if (pdf != null) {
      pdf.close();
      pdf = null;
    }
  }
}
