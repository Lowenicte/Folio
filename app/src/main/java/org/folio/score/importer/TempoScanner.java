package org.folio.score.importer;

import android.graphics.Bitmap;
import android.graphics.pdf.PdfRenderer;
import android.os.*;
import java.io.File;
import org.folio.score.data.Score;
import org.folio.score.reader.PageSource;

/** Prefer PDF text on API 35+, then high-resolution OCR on the first three page headers. */
public final class TempoScanner {
  public static TempoResult scan(android.content.Context context, File directory, Score score) {
    File pdf = new File(directory, "source.pdf");
    if (Build.VERSION.SDK_INT >= 35 && pdf.isFile()) {
      try (PdfRenderer renderer =
          new PdfRenderer(ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY))) {
        for (int n = 0; n < Math.min(3, renderer.getPageCount()); n++) {
          try (PdfRenderer.Page page = renderer.openPage(n)) {
            StringBuilder text = new StringBuilder();
            for (var part : page.getTextContents()) {
              // Android may return a whole-page text stream without geometry.
              boolean header =
                  part.getBounds().isEmpty()
                      || part.getBounds().stream().anyMatch(b -> b.top < page.getHeight() * .55f);
              if (header) text.append(part.getText()).append('\n');
            }
            TempoResult result = TempoResult.text(text.toString(), "PDF 文字层 · 第 " + (n + 1) + " 页");
            if (result.bpm == 0)
              result =
                  TempoResult.text(
                      TempoParser.repairPdfText(text.toString()),
                      "PDF 文字层（字形拼接）· 第 " + (n + 1) + " 页");
            if (result.bpm > 0) return result;
          }
        }
      } catch (Exception ignored) {
        /* Unsupported/encrypted text streams fall back to OCR. */
      }
    }
    if (!TempoDetector.available()) return new TempoResult(0, "此版本未包含 OCR；文字层未检出速度", "");
    TempoResult last = new TempoResult(0, "未找到明确的 BPM 标记", "");
    try (PageSource pages = new PageSource(directory, score)) {
      for (int n = 0; n < Math.min(3, score.pages); n++) {
        Bitmap page = pages.render(n, 2200);
        Bitmap header =
            Bitmap.createBitmap(
                page, 0, 0, page.getWidth(), Math.max(1, (int) (page.getHeight() * .55f)));
        page.recycle();
        try {
          last = TempoDetector.recognize(context, header);
        } finally {
          header.recycle();
        }
        if (last.bpm > 0)
          return new TempoResult(last.bpm, "离线 OCR · 第 " + (n + 1) + " 页", last.evidence);
      }
    } catch (Exception | OutOfMemoryError e) {
      return new TempoResult(0, "谱头读取失败，可稍后重试", "");
    }
    return last;
  }
}
